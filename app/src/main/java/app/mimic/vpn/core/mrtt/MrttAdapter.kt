package app.mimic.vpn.core.mrtt

import android.content.Context
import android.content.Intent
import android.os.ParcelFileDescriptor
import app.mimic.vpn.core.log.LogLevel
import app.mimic.vpn.core.log.LogRedactor
import app.mimic.vpn.core.log.LogRepository
import app.mimic.vpn.core.model.Protocol
import app.mimic.vpn.core.transport.Transport
import app.mimic.vpn.core.transport.TransportStatus
import app.mimic.vpn.core.transport.TunConfig
import app.mimic.vpn.core.transport.TunHandoff
import app.mimic.vpn.core.transport.TunProvider
import app.mimic.vpn.core.vpn.MimicVpnService
import app.mimic.vpn.core.vpn.VpnStatusStore
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStream
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Транспорт MRTT: запускает `libmrtt.so` в режиме `-mode rawtun`, ядро слушает
 * `-tun-fd-sock`, приложение передаёт TUN fd push-handoff'ом ([TunHandoff]).
 */
class MrttAdapter(
    private val context: Context,
    private val coreConfig: JSONObject,
    private val logs: LogRepository,
    private val tunProvider: TunProvider,
    private val tunConfig: TunConfig,
) : Transport {

    override val protocol: Protocol = Protocol.MRTT

    private val state = AtomicReference(TransportStatus.STOPPED)
    private val stopping = AtomicBoolean(false)
    private val runtimeFatalSent = AtomicBoolean(false)
    private val readyLatch = CountDownLatch(1)
    private val failure = AtomicReference<String?>(null)
    private val lastErrorLine = AtomicReference<String?>(null)
    private val redactor = LogRedactor(listOf(coreConfig.optString("password")))

    private var process: Process? = null
    @Volatile
    private var stdin: OutputStream? = null
    @Volatile
    private var readerThread: Thread? = null
    @Volatile
    private var sessionDir: File? = null
    @Volatile
    private var tunFd: ParcelFileDescriptor? = null

    override fun status(): TransportStatus = state.get()

    override fun start() {
        if (!state.compareAndSet(TransportStatus.STOPPED, TransportStatus.STARTING)) {
            throw IOException("Ядро MRTT уже запущено")
        }
        try {
            val binary = resolveBinary()
            val configDir = File(context.cacheDir, "mrtt/session-${UUID.randomUUID()}")
            check(configDir.mkdirs() || configDir.isDirectory) { MrttErrorMessages.CORE_START_FAILED }
            sessionDir = configDir
            val configFile = File(configDir, "config.json")
            configFile.writeText(coreConfig.toString(), Charsets.UTF_8)
            // Доступ только для владельца, как у референса (CarrierProcess).
            configFile.setReadable(false, false)
            configFile.setWritable(false, false)
            configFile.setReadable(true, true)
            configFile.setWritable(true, true)

            val socketName = TunHandoff.generateSocketName(TunHandoff.PREFIX_MRTT)
            val spec = MrttLaunchSpec.build(
                binaryPath = binary.absolutePath,
                configPath = configFile.absolutePath,
                tunFdSocketName = socketName,
                sessionDirectory = configDir.absolutePath,
            )
            val builder = ProcessBuilder(spec.argv)
                .directory(configDir)
                .redirectErrorStream(true)
            builder.environment().putAll(spec.env)
            val started = builder.start()
            process = started
            stdin = started.outputStream
            logs.log(
                TAG,
                "Ядро MRTT запущено (${coreConfig.optString("peer")}, воркеров ${coreConfig.optInt("workers")})",
            )
            readerThread = Thread({ readLoop(started) }, "mimic-mrtt-reader").apply {
                isDaemon = true
                start()
            }

            val fd = tunProvider.establish(tunConfig)
            tunFd = fd
            Thread({
                try {
                    TunHandoff.pushFd(socketName = socketName, tunFd = fd, isCancelled = { stopping.get() })
                    if (!stopping.get() && failure.get() == null) {
                        logs.log(TAG, "TUN-интерфейс передан ядру MRTT")
                        readyLatch.countDown()
                    }
                } catch (e: IOException) {
                    if (!stopping.get() && failure.get() == null) {
                        failStart(e.message?.takeIf { it.isNotBlank() } ?: MrttErrorMessages.TUN_NOT_ACCEPTED)
                    }
                }
            }, "mimic-mrtt-handoff").apply {
                isDaemon = true
                start()
            }

            val ready = readyLatch.await(START_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            if (!ready) {
                throw IOException(failure.get() ?: MrttErrorMessages.CORE_TIMEOUT)
            }
            state.set(TransportStatus.RUNNING)
        } catch (e: Throwable) {
            stopping.set(true)
            terminateProcess()
            state.set(TransportStatus.FAILED)
            if (e is IOException) throw e
            throw IOException(e.message ?: MrttErrorMessages.CORE_START_FAILED, e)
        }
    }

    override fun stop() {
        if (state.get() == TransportStatus.STOPPED) return
        stopping.set(true)
        // Ядро MRTT понимает команду STOP по stdin (протокол референса).
        runCatching {
            stdin?.write("STOP\n".toByteArray())
            stdin?.flush()
        }
        terminateProcess()
        state.set(TransportStatus.STOPPED)
    }

    private fun resolveBinary(): File {
        val nativeDir = File(context.applicationInfo.nativeLibraryDir)
        val binary = File(nativeDir, BINARY_NAME)
        if (!binary.isFile || !binary.canExecute()) {
            throw IOException(MrttErrorMessages.CORE_NOT_INSTALLED)
        }
        return binary
    }

    private fun isReady(): Boolean = readyLatch.count == 0L && failure.get() == null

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
                logs.log(TAG, "Чтение вывода ядра MRTT прервано: ${e.message}", LogLevel.WARN)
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
        val fatal = when {
            lower.contains("fatal_auth") || lower.contains("wrong password") ||
                lower.contains("неверный пароль") -> MrttErrorMessages.PASSWORD_INVALID

            lower.contains("vk_auth_required") || lower.contains("captcha") -> CAPTCHA_REQUIRED

            lower.contains("recvtunfd: ctx") || (lower.contains("tun-fd-sock") && lower.contains("fail")) ->
                cleaned

            else -> null
        }
        if (lower.contains("fatal") || lower.contains("error")) {
            lastErrorLine.compareAndSet(null, cleaned)
        }
        if (fatal != null && !isReady()) failStart(fatal)
        logs.log(TAG, cleaned)
    }

    private fun handleProcessExit(exitCode: Int) {
        if (stopping.get() || failure.get() != null) return
        if (!isReady()) {
            failStart(lastErrorLine.get() ?: MrttErrorMessages.processExited(exitCode))
            return
        }
        val suffix = if (exitCode >= 0) " (код $exitCode)" else ""
        runtimeFatal(MrttErrorMessages.CONNECTION_LOST + suffix)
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
        const val BINARY_NAME = "libmrtt.so"
        const val START_TIMEOUT_MS = 30_000L
        const val STOP_GRACE_MS = 3_000L
        const val EXIT_WAIT_MS = 2_000L
        const val FORCE_KILL_WAIT_MS = 1_000L
        const val READER_JOIN_MS = 2_000L
        const val CAPTCHA_REQUIRED = "Требуется подтверждение VK (капча)"
        private const val TAG = "MRTT"
    }
}
