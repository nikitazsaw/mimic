package app.mimic.vpn.core.qwdtt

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
import app.mimic.vpn.core.transport.TunHandoff
import app.mimic.vpn.core.transport.TunProvider
import app.mimic.vpn.core.vpn.MimicVpnService
import app.mimic.vpn.core.vpn.VpnStatusStore
import app.mimic.vpn.core.wdtt.WdttLifecycle
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Транспорт qWDTT: ядро `libqwdtt.so -config <файл>` всегда поднимает локальный
 * SOCKS5 (`socks`/`socks_user`/`socks_pass`), поле `mode` выбирает только
 * транспорт до сервера (raw или wg). TUN обслуживает [SocksTunBridge]
 * (hev-socks5-tunnel) — как в референсе (Rawline: sing-box tun → SOCKS ядра).
 */
class QwdttAdapter(
    private val context: Context,
    private val coreConfig: JSONObject,
    private val logs: LogRepository,
    private val tunProvider: TunProvider,
    private val tunConfig: TunConfig,
) : Transport {

    override val protocol: Protocol = Protocol.QWDTT

    private val state = AtomicReference(TransportStatus.STOPPED)
    private val stopping = AtomicBoolean(false)
    private val runtimeFatalSent = AtomicBoolean(false)
    private val readyLatch = CountDownLatch(1)
    private val failure = AtomicReference<String?>(null)
    private val lastErrorLine = AtomicReference<String?>(null)
    private val redactor = LogRedactor(listOf(coreConfig.optString("password")))
    private val stdinLock = Any()
    private val captcha = CaptchaBridge(
        client = CaptchaClient.QWDTT,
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
    private var lifecycle: WdttLifecycle? = null

    override fun status(): TransportStatus = state.get()

    override fun start() {
        if (!state.compareAndSet(TransportStatus.STOPPED, TransportStatus.STARTING)) {
            throw IOException("Ядро qWDTT уже запущено")
        }
        try {
            // Как в референсе: ядро всегда отдаёт локальный SOCKS5 (поле mode выбирает
            // только транспорт до сервера — raw или wg), TUN обслуживает SocksTunBridge.
            startSocksBridge()
            state.set(TransportStatus.RUNNING)
        } catch (e: Throwable) {
            stopping.set(true)
            captcha.close()
            terminateProcess()
            state.set(TransportStatus.FAILED)
            if (e is IOException) throw e
            throw IOException(e.message ?: QwdttErrorMessages.CORE_START_FAILED, e)
        }
    }

    override fun stop() {
        if (state.get() == TransportStatus.STOPPED) return
        stopping.set(true)
        captcha.close()
        sendStdin("STOP")
        bridge?.let { b -> runCatching { b.close() } }
        bridge = null
        terminateProcess()
        state.set(TransportStatus.STOPPED)
    }

    /** Режим wg/legacy: ядро поднимает SOCKS5, TUN обслуживает SocksTunBridge. */
    private fun startSocksBridge() {
        val binary = resolveBinary()
        val configDir = newSessionDir()
        val configFile = writeConfig(configDir)

        val socksPort = coreConfig.optInt("socks_port", coreConfig.optString("socks").substringAfterLast(':').toIntOrNull() ?: 0)
        if (socksPort !in 1..65535) throw IOException(QwdttErrorMessages.CORE_START_FAILED)

        val builder = ProcessBuilder(listOf(binary.absolutePath, QwdttLaunchSpec.CONFIG_FLAG, configFile.absolutePath))
            .directory(configDir)
            .redirectErrorStream(true)
        builder.environment().putAll(QwdttLaunchSpec.build(binary.absolutePath, configFile.absolutePath).env)
        builder.environment()["XDG_CACHE_HOME"] = configDir.absolutePath
        val started = builder.start()
        process = started
        stdin = started.outputStream
        // Rawline CarrierProcess для qWDTT шлёт по stdin только SCREEN_OFF/SCREEN_ON.
        lifecycle = WdttLifecycle(context) { event ->
            when (event) {
                "DEVICE_SLEEP" -> sendCommand("SCREEN_OFF")
                "DEVICE_WAKE" -> sendCommand("SCREEN_ON")
            }
        }
        logs.log(
            TAG,
            "Ядро qWDTT запущено мостом (${coreConfig.optString("server")}:${coreConfig.optInt("server_port")}, " +
                "воркеров ${coreConfig.optInt("workers")})",
        )
        startReader(started)

        waitSocksReady(socksPort)
        logs.log(TAG, "Ядро qWDTT открыло SOCKS-порт 127.0.0.1:$socksPort")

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
            protocol = Protocol.QWDTT,
        )
        newBridge.start()
        bridge = newBridge
        readyLatch.countDown()
    }

    private fun newSessionDir(): File {
        val dir = File(context.cacheDir, "qwdtt/session-${UUID.randomUUID()}")
        check(dir.mkdirs() || dir.isDirectory) { QwdttErrorMessages.CORE_START_FAILED }
        sessionDir = dir
        return dir
    }

    private fun writeConfig(configDir: File): File {
        val configFile = File(configDir, "config.json")
        configFile.writeText(coreConfig.toString(), Charsets.UTF_8)
        configFile.setReadable(false, false)
        configFile.setWritable(false, false)
        configFile.setReadable(true, true)
        configFile.setWritable(true, true)
        return configFile
    }

    private fun startReader(started: Process) {
        readerThread = Thread({ readLoop(started) }, "mimic-qwdtt-reader").apply {
            isDaemon = true
            start()
        }
    }

    /** Ретраит TCP-подключение к SOCKS5 ядра до готовности; ожидание капчи не тратит таймаут. */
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
        processExitedMessage = QwdttErrorMessages::processExited,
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
        val binary = File(nativeDir, QwdttLaunchSpec.BINARY_NAME)
        if (!binary.isFile || !binary.canExecute()) {
            throw IOException(QwdttErrorMessages.CORE_NOT_INSTALLED)
        }
        return binary
    }

    private fun failStart(message: String) {
        if (failure.compareAndSet(null, message)) {
            readyLatch.countDown()
        }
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
                logs.log(TAG, "Чтение вывода ядра qWDTT прервано: ${e.message}", LogLevel.WARN)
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

            lower.contains("recvtunfd") && lower.contains("fail") -> cleaned

            lower.contains("cannot read private") || lower.contains("cannot start bundled") -> cleaned

            else -> null
        }
        if (isCoreProblemLine(cleaned)) {
            lastErrorLine.compareAndSet(null, cleaned)
        }
        if (fatal != null && readyLatch.count != 0L) failStart(fatal)
        logs.log(TAG, cleaned)
    }

    private fun handleProcessExit(exitCode: Int) {
        if (stopping.get() || failure.get() != null) return
        if (readyLatch.count != 0L) {
            failStart(lastErrorLine.get() ?: QwdttErrorMessages.processExited(exitCode))
            return
        }
        val suffix = if (exitCode >= 0) " (код $exitCode)" else ""
        runtimeFatal(QwdttErrorMessages.CONNECTION_LOST + suffix)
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

    private fun sendCommand(command: String) {
        val out = stdin ?: return
        synchronized(stdinLock) {
            runCatching {
                out.write((command + "\n").toByteArray(Charsets.UTF_8))
                out.flush()
            }
        }
    }

    private fun terminateProcess() {
        captcha.close()
        lifecycle?.close()
        lifecycle = null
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
        const val START_TIMEOUT_MS = 30_000L
        const val STOP_GRACE_MS = 3_000L
        const val EXIT_WAIT_MS = 2_000L
        const val FORCE_KILL_WAIT_MS = 1_000L
        const val READER_JOIN_MS = 2_000L
        const val SOCKS_PROBE_TIMEOUT_MS = 300
        const val SOCKS_PROBE_INTERVAL_MS = 75L
        private const val TAG = "QWDTT"
    }
}
