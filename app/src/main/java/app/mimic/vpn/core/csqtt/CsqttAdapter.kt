package app.mimic.vpn.core.csqtt

import android.content.Context
import android.content.Intent
import android.os.ParcelFileDescriptor
import app.mimic.vpn.MimicApplication
import app.mimic.vpn.core.captcha.CaptchaBridge
import app.mimic.vpn.core.captcha.CaptchaClient
import app.mimic.vpn.core.captcha.CaptchaFailure
import app.mimic.vpn.core.captcha.UnavailableCaptchaPresenter
import app.mimic.vpn.core.log.LogRepository
import app.mimic.vpn.core.log.LogRedactor
import app.mimic.vpn.core.log.LogLevel
import app.mimic.vpn.core.model.Protocol
import app.mimic.vpn.core.transport.SOCKS_START_TIMEOUT_MESSAGE
import app.mimic.vpn.core.transport.SocksTunBridge
import app.mimic.vpn.core.transport.isCoreProblemLine
import app.mimic.vpn.core.transport.socksStartupError
import app.mimic.vpn.core.transport.Transport
import app.mimic.vpn.core.transport.TransportStatus
import app.mimic.vpn.core.transport.TunConfig
import app.mimic.vpn.core.transport.TunProvider
import app.mimic.vpn.core.vpn.MimicVpnService
import app.mimic.vpn.core.vpn.VpnStatusStore
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Транспорт CSQTT: `libqwdtt.so -csqtt-config config.json` (мост). Ядро
 * запускает Rust-бэкенд по protocol_variant (`libcsqtt_transport.so` /
 * `libcsqttr.so` / `libcsqtt26.so` / `libcsqtt_compat.so`), поднимает локальный
 * SOCKS5; TUN обслуживает [SocksTunBridge]. Контракт подтверждён на ядре
 * эмулятора (spawn бэкенда с `--tun-uds`, env `CSQTT_CONFIG_FILE`).
 */
class CsqttAdapter(
    private val context: Context,
    private val coreConfig: JSONObject,
    private val logs: LogRepository,
    private val tunProvider: TunProvider,
    private val tunConfig: TunConfig,
) : Transport {

    override val protocol: Protocol = Protocol.CSQTT

    private val state = AtomicReference(TransportStatus.STOPPED)
    private val stopping = AtomicBoolean(false)
    private val runtimeFatalSent = AtomicBoolean(false)
    private val failure = AtomicReference<String?>(null)
    private val lastErrorLine = AtomicReference<String?>(null)
    private val redactor = LogRedactor(
        listOf(coreConfig.optString("password")) + coreConfig.optString("vk_access_token"),
    )
    private val stdinLock = Any()
    private val captcha = CaptchaBridge(
        client = CaptchaClient.CSQTT,
        writeLine = ::sendStdin,
        presenter = (context.applicationContext as? MimicApplication)?.container?.captchaUi
            ?: UnavailableCaptchaPresenter,
        log = { message, warn -> logs.log(TAG, message, if (warn) LogLevel.WARN else LogLevel.INFO) },
    )

    private var process: Process? = null
    @Volatile
    private var stdin: OutputStream? = null
    @Volatile
    private var readerThread: Thread? = null
    @Volatile
    private var sessionDir: File? = null
    @Volatile
    private var tunFd: ParcelFileDescriptor? = null
    @Volatile
    private var bridge: SocksTunBridge? = null

    override fun status(): TransportStatus = state.get()

    override fun start() {
        if (!state.compareAndSet(TransportStatus.STOPPED, TransportStatus.STARTING)) {
            throw IOException("Ядро CSQTT уже запущено")
        }
        try {
            val binary = resolveBinary()
            val configDir = File(context.cacheDir, "csqtt/session-${UUID.randomUUID()}")
            check(configDir.mkdirs() || configDir.isDirectory) { CsqttErrorMessages.CORE_START_FAILED }
            sessionDir = configDir
            val configFile = File(configDir, "config.json")
            configFile.writeText(coreConfig.toString(), Charsets.UTF_8)
            configFile.setReadable(false, false)
            configFile.setWritable(false, false)
            configFile.setReadable(true, true)
            configFile.setWritable(true, true)

            val socksPort = coreConfig.optString("socks").substringAfterLast(':').toIntOrNull() ?: 0
            if (socksPort !in 1..65535) throw IOException(CsqttErrorMessages.SOCKS_NOT_READY)

            val builder = ProcessBuilder(
                listOf(binary.absolutePath, CsqttLaunchSpec.CONFIG_FLAG, configFile.absolutePath),
            )
                .directory(context.applicationInfo.nativeLibraryDir?.let { File(it) } ?: configDir)
                .redirectErrorStream(true)
            builder.environment()["XDG_CACHE_HOME"] = configDir.absolutePath
            builder.environment()["RAYON_NUM_THREADS"] = "2"
            builder.environment()["CSQTT_DIAGNOSTICS"] = "1"
            val started = builder.start()
            process = started
            stdin = started.outputStream
            logs.log(
                TAG,
                "Ядро CSQTT запущено (${coreConfig.optString("server")}:${coreConfig.optInt("server_port")}, " +
                    "вариант ${coreConfig.optString("protocol_variant")})",
            )
            readerThread = Thread({ readLoop(started) }, "mimic-csqtt-reader").apply {
                isDaemon = true
                start()
            }

            waitSocksReady(socksPort)
            logs.log(TAG, "Ядро CSQTT открыло SOCKS-порт 127.0.0.1:$socksPort")

            val fd = tunProvider.establish(tunConfig)
            tunFd = fd
            val newBridge = SocksTunBridge(
                context = context,
                tunFd = fd,
                mtu = tunConfig.mtu,
                ipv4 = tunConfig.address,
                socksPort = socksPort,
                socksUser = coreConfig.optString("socks_user"),
                socksPassword = coreConfig.optString("socks_pass"),
                logs = logs,
                tag = TAG,
                protocol = Protocol.CSQTT,
            )
            newBridge.start()
            bridge = newBridge
            state.set(TransportStatus.RUNNING)
        } catch (e: Throwable) {
            stopping.set(true)
            captcha.close()
            runCatching { bridge?.close() }
            bridge = null
            terminateProcess()
            state.set(TransportStatus.FAILED)
            if (e is IOException) throw e
            throw IOException(e.message ?: CsqttErrorMessages.CORE_START_FAILED, e)
        }
    }

    override fun stop() {
        if (state.get() == TransportStatus.STOPPED) return
        stopping.set(true)
        captcha.close()
        sendStdin("STOP")
        bridge?.let { b -> runCatching { b.close() } }
        bridge = null
        tunFd?.let { fd -> runCatching { fd.close() } }
        tunFd = null
        terminateProcess()
        state.set(TransportStatus.STOPPED)
    }

    private fun waitSocksReady(socksPort: Int) {
        val startedAt = System.currentTimeMillis()
        var pausedMs = 0L
        var lastTick = startedAt
        while (!stopping.get()) {
            val now = System.currentTimeMillis()
            if (captcha.waiting) pausedMs += now - lastTick
            lastTick = now
            if (now - startedAt - pausedMs >= START_TIMEOUT_MS) break
            if (process?.isAlive == false) {
                throw IOException(startupError(processExit = -1))
            }
            try {
                Socket().use { socket ->
                    socket.connect(InetSocketAddress("127.0.0.1", socksPort), SOCKS_PROBE_TIMEOUT_MS)
                }
                return
            } catch (e: IOException) {
                runCatching { Thread.sleep(SOCKS_PROBE_INTERVAL_MS) }
            }
        }
        throw IOException(startupError(processExit = null))
    }

    /** Понятная пользователю причина, по которой ядро не открыло SOCKS-порт. */
    private fun startupError(processExit: Int?): String = socksStartupError(
        failure = failure.get(),
        lastCoreErrorLine = lastErrorLine.get(),
        processExit = processExit,
        processExitedMessage = CsqttErrorMessages::processExited,
        timeoutMessage = SOCKS_START_TIMEOUT_MESSAGE,
    )

    private fun sendStdin(line: String) {
        val out = stdin ?: return
        synchronized(stdinLock) {
            runCatching {
                out.write((line + "\n").toByteArray(Charsets.UTF_8))
                out.flush()
            }
        }
    }

    private fun resolveBinary(): File {
        val nativeDir = File(context.applicationInfo.nativeLibraryDir)
        val binary = File(nativeDir, CsqttLaunchSpec.BINARY_NAME)
        if (!binary.isFile || !binary.canExecute()) {
            throw IOException(CsqttErrorMessages.CORE_NOT_INSTALLED)
        }
        return binary
    }

    private fun readLoop(proc: Process) {
        try {
            BufferedReader(InputStreamReader(proc.inputStream, Charsets.UTF_8)).use { reader ->
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line.isBlank()) continue
                    handleLine(line.trim())
                }
            }
        } catch (e: IOException) {
            if (!stopping.get()) {
                logs.log(TAG, "Чтение вывода ядра CSQTT прервано: ${e.message}", LogLevel.WARN)
            }
        } finally {
            captcha.close()
        }
        val exitCode = runCatching {
            if (proc.waitFor(EXIT_WAIT_MS, TimeUnit.MILLISECONDS)) proc.exitValue() else -1
        }.getOrDefault(-1)
        handleProcessExit(exitCode)
    }

    private fun handleLine(line: String) {
        if (captcha.accept(line)) return
        val cleaned = redactor.redact(line)
        val lower = cleaned.lowercase()
        val fatal = when {
            lower.contains("wrong password") || lower.contains("неверный пароль") ->
                "Неверный пароль подключения"

            CaptchaFailure.matches(cleaned) -> CaptchaFailure.MESSAGE

            lower.contains("cannot start bundled") || lower.contains("cannot read private") -> cleaned

            else -> null
        }
        if (isCoreProblemLine(cleaned)) {
            lastErrorLine.compareAndSet(null, cleaned)
        }
        if (fatal != null && state.get() == TransportStatus.STARTING) fail(fatal)
        logs.log(TAG, cleaned)
    }

    private fun handleProcessExit(exitCode: Int) {
        if (stopping.get() || failure.get() != null) return
        val message = lastErrorLine.get() ?: CsqttErrorMessages.processExited(exitCode)
        if (state.get() != TransportStatus.RUNNING) {
            fail(message)
            return
        }
        runtimeFatal(CsqttErrorMessages.CONNECTION_LOST + if (exitCode >= 0) " (код $exitCode)" else "")
    }

    private fun fail(message: String) {
        if (failure.compareAndSet(null, message)) {
            logs.log(TAG, message, LogLevel.ERROR)
        }
    }

    private fun runtimeFatal(message: String) {
        if (stopping.get()) return
        if (!runtimeFatalSent.compareAndSet(false, true)) return
        state.set(TransportStatus.FAILED)
        logs.log(TAG, message, LogLevel.ERROR)
        VpnStatusStore.setError(message, protocol)
        runCatching {
            context.stopService(Intent(context, MimicVpnService::class.java))
        }.onFailure {
            logs.log(TAG, "Не удалось остановить VPN-сервис: ${it.message}", LogLevel.WARN)
        }
    }

    private fun terminateProcess() {
        captcha.close()
        val proc = process
        if (proc != null && proc.isAlive) {
            runCatching { proc.destroy() }
            runCatching { proc.waitFor(STOP_GRACE_MS, TimeUnit.MILLISECONDS) }
            if (proc.isAlive) {
                runCatching { proc.destroyForcibly() }
                runCatching { proc.waitFor(FORCE_KILL_WAIT_MS, TimeUnit.MILLISECONDS) }
            }
        }
        val reader = readerThread
        if (reader != null && reader !== Thread.currentThread()) {
            runCatching { reader.join(READER_JOIN_MS) }
        }
        process = null
        readerThread = null
        stdin = null
        sessionDir?.let { dir -> runCatching { dir.deleteRecursively() } }
        sessionDir = null
    }

    companion object {
        const val START_TIMEOUT_MS = 40_000L
        const val STOP_GRACE_MS = 3_000L
        const val EXIT_WAIT_MS = 2_000L
        const val FORCE_KILL_WAIT_MS = 1_000L
        const val READER_JOIN_MS = 2_000L
        const val SOCKS_PROBE_TIMEOUT_MS = 300
        const val SOCKS_PROBE_INTERVAL_MS = 75L
        private const val TAG = "CSQTT"
    }
}
