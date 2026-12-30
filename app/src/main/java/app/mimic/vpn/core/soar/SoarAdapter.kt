package app.mimic.vpn.core.soar

import android.content.Context
import android.content.Intent
import android.os.ParcelFileDescriptor
import app.mimic.vpn.core.log.LogRepository
import app.mimic.vpn.core.log.LogRedactor
import app.mimic.vpn.core.log.LogLevel
import app.mimic.vpn.core.model.Protocol
import app.mimic.vpn.core.transport.SocksTunBridge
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
 * Транспорт Soar: `libsoar.so --rawline-config <файл>`. Ядро читает приватный
 * конфиг ([SoarCoreConfig]) и поднимает SOCKS5 на 127.0.0.1:<порт>; TUN
 * обслуживает [SocksTunBridge]. Контракт подтверждён на ядре эмулятора
 * («Soar: listener must be IPv4 loopback» — слушатель берётся из поля socks).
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
    private val redactor = LogRedactor(listOf(config.publicKey))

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
            val configDir = File(context.cacheDir, "soar/session-${UUID.randomUUID()}")
            check(configDir.mkdirs() || configDir.isDirectory) { SoarErrorMessages.CORE_START_FAILED }
            sessionDir = configDir
            val configFile = File(configDir, "config.json")
            val coreConfig = SoarCoreConfig.build(config, socksPort, socksUser, socksPassword)
            configFile.writeText(coreConfig.toString(), Charsets.UTF_8)

            val builder = ProcessBuilder(SoarLaunchSpec.build(binary.absolutePath, configFile.absolutePath))
                .directory(configDir)
                .redirectErrorStream(true)
            builder.environment()["XDG_CACHE_HOME"] = configDir.absolutePath
            val started = builder.start()
            process = started
            stdin = started.outputStream
            logs.log(TAG, "Ядро Soar запущено (${config.domain})")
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
            terminateProcess()
            state.set(TransportStatus.FAILED)
            if (e is IOException) throw e
            throw IOException(e.message ?: SoarErrorMessages.CORE_START_FAILED, e)
        }
    }

    override fun stop() {
        if (state.get() == TransportStatus.STOPPED) return
        stopping.set(true)
        runCatching {
            stdin?.write("STOP\n".toByteArray())
            stdin?.flush()
        }
        bridge?.let { b -> runCatching { b.close() } }
        bridge = null
        tunFd?.let { fd -> runCatching { fd.close() } }
        tunFd = null
        terminateProcess()
        state.set(TransportStatus.STOPPED)
    }

    private fun waitSocksReady(socksPort: Int) {
        val deadline = System.currentTimeMillis() + START_TIMEOUT_MS
        var lastError: IOException? = null
        while (System.currentTimeMillis() < deadline && !stopping.get()) {
            if (process?.isAlive == false) {
                throw IOException(failure.get() ?: lastErrorLine.get() ?: SoarErrorMessages.processExited(-1))
            }
            try {
                Socket().use { socket ->
                    socket.connect(InetSocketAddress("127.0.0.1", socksPort), SOCKS_PROBE_TIMEOUT_MS)
                }
                return
            } catch (e: IOException) {
                lastError = e
                runCatching { Thread.sleep(SOCKS_PROBE_INTERVAL_MS) }
            }
        }
        throw IOException(failure.get() ?: lastError?.message?.takeIf { it.isNotBlank() } ?: SoarErrorMessages.CORE_TIMEOUT)
    }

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
        val cleaned = redactor.redact(line) ?: return
        val lower = cleaned.lowercase()
        if (lower.contains("fatal") || lower.contains("error")) {
            lastErrorLine.compareAndSet(null, cleaned)
        }
        if (lower.contains("no resolvers and discovery is off")) {
            failure.compareAndSet(null, SoarErrorMessages.SERVER_REQUIRED)
        }
        logs.log(TAG, cleaned)
    }

    private fun handleProcessExit(exitCode: Int) {
        if (stopping.get() || failure.get() != null) return
        val message = lastErrorLine.get() ?: SoarErrorMessages.processExited(exitCode)
        if (state.get() != TransportStatus.RUNNING) {
            if (failure.compareAndSet(null, message)) {
                logs.log(TAG, message, LogLevel.ERROR)
            }
            return
        }
        runtimeFatal(SoarErrorMessages.CONNECTION_LOST + if (exitCode >= 0) " (код $exitCode)" else "")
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
        const val SOCKS_PROBE_TIMEOUT_MS = 1_500
        const val SOCKS_PROBE_INTERVAL_MS = 300L
        private const val TAG = "SOAR"
    }
}
