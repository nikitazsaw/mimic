package app.mimic.vpn.core.soar

import android.content.Context
import android.content.Intent
import android.os.ParcelFileDescriptor
import app.mimic.vpn.core.log.LogRepository
import app.mimic.vpn.core.log.LogRedactor
import app.mimic.vpn.core.log.LogLevel
import app.mimic.vpn.core.model.Protocol
import app.mimic.vpn.core.transport.SOCKS_START_TIMEOUT_MESSAGE
import app.mimic.vpn.core.transport.SocksTunBridge
import app.mimic.vpn.core.transport.isCoreProblemLine
import app.mimic.vpn.core.transport.socksStartupError
import app.mimic.vpn.core.transport.SystemResolvers
import app.mimic.vpn.core.transport.Transport
import app.mimic.vpn.core.transport.TransportStatus
import app.mimic.vpn.core.transport.TunConfig
import app.mimic.vpn.core.transport.TunProvider
import app.mimic.vpn.core.vpn.MimicVpnService
import app.mimic.vpn.core.vpn.VpnStatusStore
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
 * Транспорт Soar: `libsoar.so --rawline-config <файл>`. Ядро читает приватный
 * конфиг ([SoarCoreConfig]) и поднимает SOCKS5 на 127.0.0.1:<порт>; TUN
 * обслуживает [SocksTunBridge]. Запуск и проверка готовности повторяют
 * CarrierProcess референса: приватный файл только для владельца, готовность —
 * успешный SOCKS5-handshake с логином/паролем моста.
 */
class SoarAdapter(
    private val context: Context,
    private val config: SoarConfig,
    private val socksPort: Int,
    private val socksUser: String,
    private val socksPassword: String,
    private val logs: LogRepository,
    private val tunProvider: TunProvider,
    private val tunConfig: TunConfig,
) : Transport {

    override val protocol: Protocol = Protocol.SOAR

    private val state = AtomicReference(TransportStatus.STOPPED)
    private val stopping = AtomicBoolean(false)
    private val runtimeFatalSent = AtomicBoolean(false)
    private val failure = AtomicReference<String?>(null)
    private val lastErrorLine = AtomicReference<String?>(null)
    private val redactor = LogRedactor(listOf(config.publicKey, socksUser, socksPassword))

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
            throw IOException("Ядро Soar уже запущено")
        }
        try {
            val binary = resolveBinary()
            val cacheDir = File(context.cacheDir, "soar")
            val configDir = File(cacheDir, "session-${UUID.randomUUID()}")
            check(configDir.mkdirs() || configDir.isDirectory) { SoarErrorMessages.CORE_START_FAILED }
            sessionDir = configDir
            val configFile = File(configDir, "config.json")
            val coreConfig = SoarCoreConfig.build(
                config = config,
                socksPort = socksPort,
                socksUser = socksUser,
                socksPassword = socksPassword,
                systemResolvers = SystemResolvers.resolve(context),
            )
            configFile.writeText(coreConfig.toString(), Charsets.UTF_8)
            // Доступ только для владельца, как у референса (CarrierProcess).
            configFile.setReadable(false, false)
            configFile.setWritable(false, false)
            configFile.setReadable(true, true)
            configFile.setWritable(true, true)

            val builder = ProcessBuilder(SoarLaunchSpec.build(binary.absolutePath, configFile.absolutePath))
                .directory(binary.parentFile)
                .redirectErrorStream(true)
            builder.environment()["XDG_CACHE_HOME"] = cacheDir.absolutePath
            val started = builder.start()
            process = started
            stdin = started.outputStream
            logs.log(TAG, "Ядро Soar запущено (${config.normalizedDomain()})")
            readerThread = Thread({ readLoop(started) }, "mimic-soar-reader").apply {
                isDaemon = true
                start()
            }

            waitSocksReady(socksPort)
            logs.log(TAG, "Ядро Soar открыло SOCKS-порт 127.0.0.1:$socksPort")

            val fd = tunProvider.establish(tunConfig)
            tunFd = fd
            val newBridge = SocksTunBridge(
                context = context,
                tunFd = fd,
                mtu = tunConfig.mtu,
                ipv4 = tunConfig.address,
                socksPort = socksPort,
                socksUser = socksUser,
                socksPassword = socksPassword,
                logs = logs,
                tag = TAG,
                protocol = Protocol.SOAR,
            )
            newBridge.start()
            bridge = newBridge
            state.set(TransportStatus.RUNNING)
        } catch (e: Throwable) {
            stopping.set(true)
            runCatching { bridge?.close() }
            bridge = null
            runCatching { tunFd?.close() }
            tunFd = null
            terminateProcess()
            state.set(TransportStatus.FAILED)
            if (e is IOException) throw e
            throw IOException(e.message ?: SoarErrorMessages.CORE_START_FAILED, e)
        }
    }

    override fun stop() {
        if (state.get() == TransportStatus.STOPPED) return
        stopping.set(true)
        bridge?.let { b -> runCatching { b.close() } }
        bridge = null
        runCatching { tunFd?.close() }
        tunFd = null
        terminateProcess()
        state.set(TransportStatus.STOPPED)
    }

    private fun waitSocksReady(socksPort: Int) {
        val deadline = System.currentTimeMillis() + START_TIMEOUT_MS
        while (System.currentTimeMillis() < deadline && !stopping.get()) {
            failure.get()?.let { throw IOException(it) }
            if (process?.isAlive == false) {
                throw IOException(startupError(processExit = -1))
            }
            try {
                if (SoarBridgeProbe.ready(socksPort, socksUser, socksPassword, SOCKS_PROBE_TIMEOUT_MS)) return
            } catch (_: IOException) {
            }
            runCatching { Thread.sleep(SOCKS_PROBE_INTERVAL_MS) }
        }
        throw IOException(startupError(processExit = null))
    }

    /** Понятная пользователю причина, по которой ядро не открыло SOCKS-порт. */
    private fun startupError(processExit: Int?): String = socksStartupError(
        failure = failure.get(),
        lastCoreErrorLine = lastErrorLine.get(),
        processExit = processExit,
        processExitedMessage = SoarErrorMessages::processExited,
        timeoutMessage = SOCKS_START_TIMEOUT_MESSAGE,
    )

    private fun resolveBinary(): File {
        val nativeDir = File(context.applicationInfo.nativeLibraryDir)
        val binary = File(nativeDir, SoarLaunchSpec.BINARY_NAME)
        if (!binary.isFile || !binary.canExecute()) {
            throw IOException(SoarErrorMessages.CORE_NOT_INSTALLED)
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
                logs.log(TAG, "Чтение вывода ядра Soar прервано: ${e.message}", LogLevel.WARN)
            }
        }
        val exitCode = runCatching {
            if (proc.waitFor(EXIT_WAIT_MS, TimeUnit.MILLISECONDS)) proc.exitValue() else -1
        }.getOrDefault(-1)
        handleProcessExit(exitCode)
    }

    private fun handleLine(line: String) {
        val cleaned = redactor.redact(line)
        val lower = cleaned.lowercase()
        if (cleaned.startsWith("Soar:")) {
            val detail = cleaned.removePrefix("Soar:").trim()
            if (detail.isNotEmpty()) failure.compareAndSet(null, SoarErrorMessages.coreError(detail))
        }
        if (isCoreProblemLine(cleaned)) {
            lastErrorLine.compareAndSet(null, cleaned)
        }
        logs.log(TAG, cleaned)
    }

    private fun handleProcessExit(exitCode: Int) {
        if (stopping.get()) return
        if (state.get() != TransportStatus.RUNNING) {
            val message = failure.get() ?: lastErrorLine.get() ?: SoarErrorMessages.processExited(exitCode)
            if (failure.compareAndSet(null, message)) {
                logs.log(TAG, message, LogLevel.ERROR)
            }
            return
        }
        val message = failure.get() ?: (
            SoarErrorMessages.CONNECTION_LOST + if (exitCode >= 0) " (код $exitCode)" else ""
            )
        runtimeFatal(message)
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
        val proc = process
        if (proc != null) {
            runCatching {
                stdin?.write("STOP\n".toByteArray())
                stdin?.flush()
                stdin?.close()
            }
            if (proc.isAlive) {
                val deadline = System.nanoTime() + SHUTDOWN_GRACE_MS * 1_000_000L
                while (System.nanoTime() < deadline) {
                    if (!proc.isAlive) break
                    runCatching { Thread.sleep(20) }
                }
            }
            if (proc.isAlive) {
                runCatching { proc.destroy() }
                runCatching { proc.waitFor(DESTROY_WAIT_MS, TimeUnit.MILLISECONDS) }
                if (proc.isAlive) {
                    runCatching { proc.destroyForcibly() }
                    runCatching { proc.waitFor(KILL_WAIT_MS, TimeUnit.MILLISECONDS) }
                }
            }
            runCatching { proc.inputStream.close() }
            runCatching { proc.errorStream.close() }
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
        const val START_TIMEOUT_MS = 120_000L
        const val SHUTDOWN_GRACE_MS = 1_000L
        const val DESTROY_WAIT_MS = 1_000L
        const val KILL_WAIT_MS = 1_000L
        const val EXIT_WAIT_MS = 2_000L
        const val READER_JOIN_MS = 2_000L
        const val SOCKS_PROBE_TIMEOUT_MS = 200
        const val SOCKS_PROBE_INTERVAL_MS = 100L
        private const val TAG = "SOAR"
    }
}

/**
 * Проверка готовности SOCKS-моста ядра — как `CarrierProcess.socksReady`:
 * слушатель обязан отказать в методе без пароля и принять логин/пароль моста.
 */
internal object SoarBridgeProbe {
    fun ready(port: Int, user: String, password: String, timeoutMs: Int = 200): Boolean {
        Socket().use { socket ->
            socket.connect(InetSocketAddress("127.0.0.1", port), timeoutMs)
            socket.soTimeout = timeoutMs
            socket.getOutputStream().write(byteArrayOf(5, 1, 0))
            val input = socket.getInputStream()
            val version = input.read()
            val method = input.read()
            if (version == 5 && method == 0) return false
        }
        Socket().use { socket ->
            socket.connect(InetSocketAddress("127.0.0.1", port), timeoutMs)
            socket.soTimeout = timeoutMs
            val output = socket.getOutputStream()
            output.write(byteArrayOf(5, 1, 2))
            output.flush()
            val input = socket.getInputStream()
            if (input.read() != 5 || input.read() != 2) return false
            val username = user.toByteArray(Charsets.UTF_8)
            val secret = password.toByteArray(Charsets.UTF_8)
            output.write(
                byteArrayOf(1, username.size.toByte()) + username +
                    byteArrayOf(secret.size.toByte()) + secret,
            )
            output.flush()
            return input.read() == 1 && input.read() == 0
        }
    }
}
