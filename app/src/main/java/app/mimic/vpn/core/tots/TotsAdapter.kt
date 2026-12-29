package app.mimic.vpn.core.tots

import android.content.Context
import android.content.Intent
import android.os.ParcelFileDescriptor
import android.system.Os
import android.system.OsConstants
import app.mimic.vpn.core.log.LogLevel
import app.mimic.vpn.core.log.LogRedactor
import app.mimic.vpn.core.log.LogRepository
import app.mimic.vpn.core.model.Protocol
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
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Транспорт ToTS: запускает `libtots.so` из `nativeLibraryDir`, создаёт TUN
 * с параметрами из ссылки (виртуальный IPv4 устройства и MTU) и передаёт
 * дескриптор ядру через абстрактный unix-сокет ([TotsFdServer]).
 *
 * Ядро печатает телеметрию в stdout: строки `ToTS status` обновляют счётчики
 * трафика и число воркеров, строка `ToTS Android TUN connected` — сигнал
 * готовности. `tots://`-ссылка с паролем передаётся только в argv процесса и
 * никогда не логируется.
 */
class TotsAdapter(
    private val context: Context,
    private val config: TotsEffectiveConfig,
    private val workers: Int,
    private val logs: LogRepository,
    private val tunProvider: TunProvider,
    private val tunConfig: TunConfig,
    private val wbSessionFile: File? = null,
    private val maxTurnFile: File? = null,
    private val binaryName: String = TotsRelease.BINARY_NAME,
    private val startTimeoutMs: Long = START_TIMEOUT_MS,
    private val handoffTimeoutMs: Long = TotsFdServer.DEFAULT_TIMEOUT_MS,
    private val stopGraceMs: Long = STOP_GRACE_MS,
) : Transport {

    override val protocol: Protocol = when (config.variant) {
        TotsVariant.WB_CHAT -> Protocol.TOTS_VB_CHAT
        TotsVariant.VK_WORKSPACE_MAX -> Protocol.TOTS_VK_WORKSPACE_MAX
    }

    private val state = AtomicReference(TransportStatus.STOPPED)
    private val stopping = AtomicBoolean(false)
    private val runtimeFatalSent = AtomicBoolean(false)
    private val readyLatch = CountDownLatch(1)
    private val failure = AtomicReference<String?>(null)
    private val lastErrorLine = AtomicReference<String?>(null)
    private val redactor = LogRedactor(listOf(config.link.password))

    private val tunLock = Any()
    @Volatile
    private var process: Process? = null
    @Volatile
    private var readerThread: Thread? = null
    @Volatile
    private var server: TotsFdServer? = null
    @Volatile
    private var tunFd: ParcelFileDescriptor? = null

    override fun status(): TransportStatus = state.get()

    override fun start() {
        if (!state.compareAndSet(TransportStatus.STOPPED, TransportStatus.STARTING)) {
            throw IOException("Транспорт ToTS уже запущен")
        }
        try {
            val binary = resolveBinary()
            warnOnLargePageSize()
            val fdServer = TotsFdServer.open()
            server = fdServer
            val spec = TotsLaunchSpecBuilder.build(
                binaryPath = binary.absolutePath,
                socketName = fdServer.socketName,
                config = config,
                workers = workers,
                wbSessionFile = wbSessionFile,
                maxTurnFile = maxTurnFile,
            )
            logs.log(
                TAG,
                "Ядро ToTS запущено: ${config.variant.id}, провайдеры " +
                    "${config.providers.joinToString()} (${config.weights.entries.joinToString { "${it.key} ${it.value}%" }}), n=$workers",
            )
            logs.log(TAG, "Аргументы: ${spec.redactedArgs().drop(1).joinToString(" ")}", LogLevel.DEBUG)

            val builder = ProcessBuilder(spec.argv)
                .directory(context.filesDir)
                .redirectErrorStream(true)
            builder.environment().putAll(spec.env)
            val started = builder.start()
            process = started

            val fd = tunProvider.establish(tunConfig)
            tunFd = fd

            val reader = Thread({ readLoop(started) }, "mimic-tots-reader").apply {
                isDaemon = true
                start()
            }
            readerThread = reader

            val handoff = Thread({
                try {
                    fdServer.acceptAndSend(fd, handoffTimeoutMs) { stopping.get() || failure.get() != null }
                } catch (e: IOException) {
                    if (!stopping.get() && failure.get() == null) {
                        failStart(e.message?.takeIf { it.isNotBlank() } ?: TotsErrorMessages.TUN_TIMEOUT)
                    }
                }
            }, "mimic-tots-handoff").apply {
                isDaemon = true
                start()
            }

            val ready = readyLatch.await(startTimeoutMs, TimeUnit.MILLISECONDS)
            if (!ready) {
                failure.get()?.let { throw IOException(it) }
                throw IOException(TotsErrorMessages.CORE_TIMEOUT)
            }
            failure.get()?.let { throw IOException(it) }
            if (handoff.isAlive) handoff.join(HANDOFF_JOIN_MS)
            state.set(TransportStatus.RUNNING)
        } catch (e: Throwable) {
            stopping.set(true)
            terminateProcess()
            state.set(TransportStatus.FAILED)
            if (e is IOException) throw e
            throw IOException(e.message ?: TotsErrorMessages.CORE_START_FAILED, e)
        }
    }

    override fun stop() {
        if (state.get() == TransportStatus.STOPPED) return
        stopping.set(true)
        terminateProcess()
        synchronized(tunLock) { }
        state.set(TransportStatus.STOPPED)
    }

    private fun resolveBinary(): File {
        val nativeDir = File(context.applicationInfo.nativeLibraryDir)
        val binary = File(nativeDir, binaryName)
        if (!binary.isFile || !binary.canExecute()) {
            throw IOException(TotsErrorMessages.CORE_NOT_INSTALLED)
        }
        return binary
    }

    private fun warnOnLargePageSize() {
        val pageSize = runCatching { Os.sysconf(OsConstants._SC_PAGESIZE) }.getOrDefault(0L)
        if (pageSize == 16384L) {
            logs.log(
                TAG,
                "Страница памяти устройства 16 КБ: libtots.so собран с выравниванием 4 КБ и может не запуститься",
                LogLevel.WARN,
            )
        }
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
                    val cleaned = TotsLogParser.clean(line)
                    if (cleaned.isEmpty()) continue
                    handleLine(cleaned)
                }
            }
        } catch (e: IOException) {
            if (!stopping.get()) {
                logs.log(TAG, "Чтение вывода ядра ToTS прервано: ${e.message}", LogLevel.WARN)
            }
        }
        val exitCode = runCatching {
            if (proc.waitFor(EXIT_WAIT_MS, TimeUnit.MILLISECONDS)) proc.exitValue() else -1
        }.getOrDefault(-1)
        handleProcessExit(exitCode)
    }

    private fun handleLine(line: String) {
        if (TotsLogParser.isTunConnected(line)) {
            if (!stopping.get()) {
                logs.log(TAG, "TUN подключён: ${config.virtualIpv4}, MTU ${config.mtu}", LogLevel.INFO)
                readyLatch.countDown()
            }
            return
        }
        val status = TotsLogParser.parseStatus(line)
        if (status != null) {
            handleStatus(status)
            return
        }
        val error = TotsLogParser.errorText(line)
        if (error != null) {
            val cleaned = redactor.redact(error)
            lastErrorLine.set(cleaned)
            if (!stopping.get()) {
                logs.log(TAG, "Ошибка ядра ToTS: $cleaned", LogLevel.ERROR)
                if (!isReady()) {
                    failStart(cleaned)
                }
            }
            return
        }
        if (TotsLogParser.isTunClosed(line)) {
            if (!stopping.get()) {
                logs.log(TAG, "Ядро ToTS сообщило о закрытии TUN", LogLevel.ERROR)
                if (isReady()) runtimeFatal(TotsErrorMessages.TUN_CLOSED)
            }
            return
        }
        val redacted = redactor.redact(line)
        if (TotsLogParser.isMediaLane(line)) {
            logs.log(TAG, redacted, LogLevel.INFO)
            return
        }
        logs.log(TAG, redacted, TotsLogParser.level(redacted))
    }

    private fun handleStatus(status: TotsStatus) {
        VpnStatusStore.updateTraffic(protocol, status.totalWorkers, status.tunTxBytes, status.tunRxBytes)
        val providers = status.providerWorkers.entries
            .filter { it.value > 0 || (status.providerTargets[it.key] ?: 0) > 0 }
            .joinToString { "${it.key}: ${it.value}/${status.providerTargets[it.key] ?: 0}" }
        val proportions = if (providers.isNotEmpty()) " ($providers)" else ""
        logs.log(
            TAG,
            "ToTS: воркеры ${status.workers}/${status.workersTarget}$proportions" +
                " · ↑ ${formatMb(status.tunTxBytes)} ↓ ${formatMb(status.tunRxBytes)}",
            LogLevel.INFO,
        )
    }

    private fun handleProcessExit(exitCode: Int) {
        if (stopping.get()) return
        if (failure.get() != null) return
        if (!isReady()) {
            failStart(lastErrorLine.get() ?: TotsErrorMessages.processExited(exitCode))
            return
        }
        val suffix = if (exitCode >= 0) " (код $exitCode)" else ""
        runtimeFatal(TotsErrorMessages.CONNECTION_LOST + suffix)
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
        runCatching { server?.close() }
        server = null
        val proc = process
        if (proc != null) {
            if (proc.isAlive) {
                runCatching { proc.destroy() }
                runCatching { proc.waitFor(stopGraceMs, TimeUnit.MILLISECONDS) }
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

    private fun formatMb(bytes: Long): String = when {
        bytes < 1024L -> "$bytes Б"
        bytes < 1024L * 1024L -> String.format(Locale.ROOT, "%.1f КБ", bytes / 1024.0)
        bytes < 1024L * 1024L * 1024L -> String.format(Locale.ROOT, "%.2f МБ", bytes / (1024.0 * 1024.0))
        else -> String.format(Locale.ROOT, "%.2f ГБ", bytes / (1024.0 * 1024.0 * 1024.0))
    }

    companion object {
        const val START_TIMEOUT_MS = 20_000L
        const val STOP_GRACE_MS = 3_000L
        const val EXIT_WAIT_MS = 2_000L
        const val FORCE_KILL_WAIT_MS = 1_000L
        const val READER_JOIN_MS = 2_000L
        const val HANDOFF_JOIN_MS = 1_000L
        private const val TAG = "ToTS"
    }
}
