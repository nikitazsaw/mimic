package app.mimic.vpn.core.transport

import android.content.Context
import android.content.Intent
import android.os.ParcelFileDescriptor
import app.mimic.vpn.core.jorey.JoreyConfig
import app.mimic.vpn.core.jorey.JoreyErrorMessages
import app.mimic.vpn.core.jorey.JoreyFdServer
import app.mimic.vpn.core.jorey.JoreyLaunchSpec
import app.mimic.vpn.core.log.LogLevel
import app.mimic.vpn.core.log.LogRedactor
import app.mimic.vpn.core.log.LogRepository
import app.mimic.vpn.core.model.Protocol
import app.mimic.vpn.core.vpn.MimicVpnService
import app.mimic.vpn.core.vpn.VpnStatusStore
import java.io.BufferedReader
import java.io.File
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Транспорт Jorey: запускает обёртку `libmimic-jorey.so` из `nativeLibraryDir`,
 * пишет ссылку `jorey://` в stdin и передаёт уже созданный сервисом TUN
 * ([tunFd], параметры [TunConfig.jorey]) через pull-handoff [JoreyFdServer]:
 * обёртка сама подключается к нашему абстрактному сокету после своего
 * health-check и получает fd по SCM_RIGHTS.
 *
 * Готовность — строка `JOREY_TUN_READY android` в stdout (ожидание до 25 с
 * после передачи fd); строка `Error:` или выход процесса — ошибка. Закрытие
 * stdin — штатная остановка обёртки. Секреты ссылки (psk, seed, caPem)
 * передаются только в stdin и скрываются в логах.
 */
class JoreyAdapter(
    private val context: Context,
    private val config: JoreyConfig,
    private val logs: LogRepository,
    private val tunFd: ParcelFileDescriptor,
    private val binaryName: String = BINARY_NAME,
    private val startTimeoutMs: Long = START_TIMEOUT_MS,
    private val handoffTimeoutMs: Long = HANDOFF_TIMEOUT_MS,
    private val readyAfterHandoffMs: Long = READY_AFTER_HANDOFF_MS,
    private val stopGraceMs: Long = STOP_GRACE_MS,
    private val stopKillWaitMs: Long = STOP_KILL_WAIT_MS,
) : Transport {

    override val protocol: Protocol = Protocol.JOREY

    private val state = AtomicReference(TransportStatus.STOPPED)
    private val stopping = AtomicBoolean(false)
    private val runtimeFatalSent = AtomicBoolean(false)
    private val readyLatch = CountDownLatch(1)
    private val failure = AtomicReference<String?>(null)
    private val lastErrorLine = AtomicReference<String?>(null)
    private val redactor = LogRedactor(listOf(config.seed, config.psk, config.caPem))

    private var process: Process? = null
    @Volatile
    private var stdin: OutputStream? = null
    @Volatile
    private var readerThread: Thread? = null
    @Volatile
    private var fdServer: JoreyFdServer? = null

    override fun status(): TransportStatus = state.get()

    override fun start() {
        if (!state.compareAndSet(TransportStatus.STOPPED, TransportStatus.STARTING)) {
            throw IOException("Транспорт Jorey уже запущен")
        }
        try {
            val binary = resolveBinary()
            val server = JoreyFdServer.open()
            fdServer = server
            val spec = JoreyLaunchSpec.build(
                config = config,
                handoffName = server.socketName,
                binaryPath = binary.absolutePath,
                nativeLibraryDir = context.applicationInfo.nativeLibraryDir,
            )
            val builder = ProcessBuilder(spec.argv)
                .directory(context.filesDir)
                .redirectErrorStream(true)
            builder.environment().putAll(spec.env)
            val started = builder.start()
            process = started
            stdin = started.outputStream
            logs.log(TAG, "Ядро Jorey запущено (${config.wss})")
            val reader = Thread({ readLoop(started) }, "mimic-jorey-reader").apply {
                isDaemon = true
                start()
            }
            readerThread = reader
            try {
                started.outputStream.write(spec.stdinLine.toByteArray(Charsets.UTF_8))
                started.outputStream.flush()
            } catch (e: IOException) {
                throw IOException(JoreyErrorMessages.CORE_START_FAILED, e)
            }
            val handoff = Thread({
                try {
                    server.acceptAndSend(
                        tunFd = tunFd,
                        timeoutMs = handoffTimeoutMs,
                        isCancelled = { stopping.get() || failure.get() != null },
                    )
                    if (!readyLatch.await(readyAfterHandoffMs, TimeUnit.MILLISECONDS) &&
                        !stopping.get() &&
                        failure.get() == null
                    ) {
                        failStart(JoreyErrorMessages.CORE_TIMEOUT)
                    }
                } catch (e: IOException) {
                    if (!stopping.get() && failure.get() == null) {
                        failStart(e.message?.takeIf { it.isNotBlank() } ?: JoreyErrorMessages.TUN_TIMEOUT)
                    }
                }
            }, "mimic-jorey-handoff").apply {
                isDaemon = true
                start()
            }
            val ready = readyLatch.await(startTimeoutMs, TimeUnit.MILLISECONDS)
            if (!ready) {
                failure.get()?.let { throw IOException(it) }
                throw IOException(JoreyErrorMessages.CORE_TIMEOUT)
            }
            failure.get()?.let { throw IOException(it) }
            if (handoff.isAlive) handoff.join(HANDOFF_JOIN_MS)
            logInfo("TUN-интерфейс передан ядру Jorey (MTU ${TunConfig.JOREY_MTU})")
            state.set(TransportStatus.RUNNING)
        } catch (e: Throwable) {
            stopping.set(true)
            terminateProcess()
            state.set(TransportStatus.FAILED)
            if (e is IOException) throw e
            throw IOException(e.message ?: JoreyErrorMessages.CORE_START_FAILED, e)
        }
    }

    override fun stop() {
        if (state.get() == TransportStatus.STOPPED) return
        stopping.set(true)
        terminateProcess()
        state.set(TransportStatus.STOPPED)
    }

    private fun resolveBinary(): File {
        val nativeDir = File(context.applicationInfo.nativeLibraryDir)
        val binary = File(nativeDir, binaryName)
        if (!binary.isFile || !binary.canExecute()) {
            throw IOException(JoreyErrorMessages.CORE_NOT_INSTALLED)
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
                    val trimmed = line.trim()
                    if (trimmed.isEmpty()) continue
                    handleLine(trimmed)
                }
            }
        } catch (e: IOException) {
            if (!stopping.get()) {
                logs.log(TAG, "Чтение вывода ядра Jorey прервано: ${e.message}", LogLevel.WARN)
            }
        }
        val exitCode = runCatching {
            if (proc.waitFor(EXIT_WAIT_MS, TimeUnit.MILLISECONDS)) proc.exitValue() else -1
        }.getOrDefault(-1)
        handleProcessExit(exitCode)
    }

    private fun handleLine(line: String) {
        if (line.contains(READY_MARKER)) {
            if (!stopping.get() && failure.get() == null) {
                logs.log(TAG, "Ядро Jorey готово: туннель поднят", LogLevel.INFO)
                readyLatch.countDown()
            }
            return
        }
        val redacted = redactor.redact(line)
        if (line.startsWith("Error:")) {
            lastErrorLine.set(redacted)
            if (!stopping.get()) {
                logError("Ошибка ядра Jorey: $redacted")
                if (!isReady()) failStart(redacted)
            }
            return
        }
        logs.log(TAG, redacted, LogLevel.INFO)
    }

    private fun handleProcessExit(exitCode: Int) {
        if (stopping.get()) return
        if (failure.get() != null) return
        if (!isReady()) {
            failStart(lastErrorLine.get() ?: JoreyErrorMessages.processExited(exitCode))
            return
        }
        val suffix = if (exitCode >= 0) " (код $exitCode)" else ""
        runtimeFatal(JoreyErrorMessages.CONNECTION_LOST + suffix)
    }

    private fun runtimeFatal(message: String) {
        if (stopping.get()) return
        if (!runtimeFatalSent.compareAndSet(false, true)) return
        state.set(TransportStatus.FAILED)
        logError(message)
        VpnStatusStore.setError(message, Protocol.JOREY)
        runCatching {
            context.stopService(Intent(context, MimicVpnService::class.java))
        }.onFailure {
            logs.log(TAG, "Не удалось остановить VPN-сервис: ${it.message}", LogLevel.WARN)
        }
    }

    /**
     * Закрывает stdin (для обёртки Jorey это команда остановки), затем
     * завершает процесс: ожидание 2 с, `destroy()`, 1 с, `destroyForcibly()`.
     * TUN-дескриптор остаётся во владении сервиса и здесь не закрывается.
     */
    private fun terminateProcess() {
        runCatching { fdServer?.close() }
        fdServer = null
        val proc = process
        val out = stdin
        runCatching { out?.close() }
        stdin = null
        if (proc != null) {
            if (proc.isAlive) {
                runCatching { proc.waitFor(stopGraceMs, TimeUnit.MILLISECONDS) }
            }
            if (proc.isAlive) {
                runCatching { proc.destroy() }
                runCatching { proc.waitFor(stopKillWaitMs, TimeUnit.MILLISECONDS) }
            }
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
    }

    private fun logInfo(message: String) = logs.log(TAG, message, LogLevel.INFO)
    private fun logError(message: String) = logs.log(TAG, message, LogLevel.ERROR)

    companion object {
        const val BINARY_NAME = "libmimic-jorey.so"
        const val START_TIMEOUT_MS = 60_000L
        const val HANDOFF_TIMEOUT_MS = 25_000L
        const val READY_AFTER_HANDOFF_MS = 25_000L
        const val STOP_GRACE_MS = 2_000L
        const val STOP_KILL_WAIT_MS = 1_000L
        private const val FORCE_KILL_WAIT_MS = 500L
        private const val EXIT_WAIT_MS = 500L
        private const val READER_JOIN_MS = 1_000L
        private const val HANDOFF_JOIN_MS = 1_000L
        private const val READY_MARKER = "JOREY_TUN_READY"
        private const val TAG = "Jorey"
    }
}
