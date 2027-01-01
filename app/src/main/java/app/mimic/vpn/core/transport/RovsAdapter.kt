package app.mimic.vpn.core.transport

import android.content.Context
import android.content.Intent
import android.os.ParcelFileDescriptor
import app.mimic.vpn.core.log.LogLevel
import app.mimic.vpn.core.log.LogRedactor
import app.mimic.vpn.core.log.LogRepository
import app.mimic.vpn.core.model.Protocol
import app.mimic.vpn.core.model.RovsConfig
import app.mimic.vpn.core.model.RovsProvider
import app.mimic.vpn.core.model.RovsVkHashMode
import app.mimic.vpn.core.rovs.RovsErrorMessages
import app.mimic.vpn.core.rovs.RovsEvent
import app.mimic.vpn.core.rovs.RovsEventParser
import app.mimic.vpn.core.rovs.RovsLaunchSpec
import app.mimic.vpn.core.rovs.TunConf
import app.mimic.vpn.core.rovs.TunConfParser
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
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * Транспорт RoVS: запускает `librovs.so` из `nativeLibraryDir`, разбирает
 * события `__ROVS_EVENT__|...`, после `CONFIG/TUNCONF` создаёт TUN через
 * [TunProvider] и передаёт дескриптор ядру push-handoff'ом ([TunHandoff]).
 * Пароль передаётся только через env `ROVS_PASSWORD` и не попадает в argv/логи.
 */
class RovsAdapter(
    private val context: Context,
    private val config: RovsConfig,
    private val logs: LogRepository,
    private val tunProvider: TunProvider,
    private val binaryName: String = BINARY_NAME,
    private val startTimeoutMs: Long = START_TIMEOUT_MS,
    private val stopGraceMs: Long = STOP_GRACE_MS,
    private val stopKillWaitMs: Long = STOP_KILL_WAIT_MS,
    private val tunLossRebuildWindowMs: Long = TUN_LOSS_REBUILD_WINDOW_MS,
) : Transport {

    override val protocol: Protocol = Protocol.ROVS

    private val state = AtomicReference(TransportStatus.STOPPED)
    private val stopping = AtomicBoolean(false)
    private val runtimeFatalSent = AtomicBoolean(false)
    private val readyLatch = CountDownLatch(1)
    private val failure = AtomicReference<String?>(null)
    private val lastFatalMessage = AtomicReference<String?>(null)
    private val lastTunLossAt = AtomicLong(0L)
    private val redactor = LogRedactor(
        listOf(config.password) + config.hashes + listOfNotNull(config.vkAccessToken),
    )

    private val tunLock = Any()
    private var process: Process? = null
    @Volatile
    private var stdin: OutputStream? = null
    @Volatile
    private var readerThread: Thread? = null
    @Volatile
    private var socketName: String = ""
    @Volatile
    private var tunConf: TunConf? = null
    @Volatile
    private var tunFd: ParcelFileDescriptor? = null

    override fun status(): TransportStatus = state.get()

    override fun start() {
        if (!state.compareAndSet(TransportStatus.STOPPED, TransportStatus.STARTING)) {
            throw IOException("Транспорт RoVS уже запущен")
        }
        try {
            val binary = resolveBinary()
            config.validationError()?.let { throw IOException(it) }
            val launchSocketName = TunHandoff.generateSocketName(TunHandoff.PREFIX_ROVS)
            socketName = launchSocketName
            val nativeLibraryDir = context.applicationInfo.nativeLibraryDir
            val spec = RovsLaunchSpec.build(
                config = config,
                handoffName = launchSocketName,
                binaryPath = binary.absolutePath,
                nativeLibraryDir = nativeLibraryDir,
            )
            val builder = ProcessBuilder(spec.argv)
                .directory(context.filesDir)
                .redirectErrorStream(true)
            builder.environment().putAll(spec.env)
            val startedProcess = builder.start()
            process = startedProcess
            stdin = startedProcess.outputStream
            sendVkJsBootstrapIfNeeded(startedProcess)
            logs.log(TAG, "Ядро RoVS запущено (${config.provider.wire}, ${config.peerAddress()})")
            logs.log(TAG, "Ожидание конфигурации сервера…")
            val thread = Thread({ readLoop(startedProcess) }, "mimic-rovs-reader").apply {
                isDaemon = true
                start()
            }
            readerThread = thread
            val ready = readyLatch.await(startTimeoutMs, TimeUnit.MILLISECONDS)
            if (!ready) {
                failure.compareAndSet(null, RovsErrorMessages.CORE_TIMEOUT)
                throw IOException(RovsErrorMessages.CORE_TIMEOUT)
            }
            failure.get()?.let { throw IOException(it) }
            state.set(TransportStatus.RUNNING)
        } catch (e: Throwable) {
            stopping.set(true)
            terminateProcess()
            state.set(TransportStatus.FAILED)
            if (e is IOException) throw e
            throw IOException(e.message ?: RovsErrorMessages.CORE_START_FAILED, e)
        }
    }

    override fun stop() {
        if (state.get() == TransportStatus.STOPPED) return
        stopping.set(true)
        terminateProcess()
        synchronized(tunLock) { }
        state.set(TransportStatus.STOPPED)
    }

    private fun sendVkJsBootstrapIfNeeded(proc: Process) {
        if (config.provider != RovsProvider.VK_CALLS) return
        if (config.vkHashMode != RovsVkHashMode.AUTO_JS) return
        val token = config.vkAccessToken?.trim().orEmpty()
        if (token.isEmpty()) return
        val line = RovsLaunchSpec.vkJsBootstrapLine(token) + "\n"
        try {
            proc.outputStream.write(line.toByteArray(Charsets.UTF_8))
            proc.outputStream.flush()
        } catch (e: IOException) {
            throw IOException(RovsErrorMessages.CORE_START_FAILED, e)
        }
    }

    private fun resolveBinary(): File {
        val nativeDir = File(context.applicationInfo.nativeLibraryDir)
        val binary = File(nativeDir, binaryName)
        if (!binary.isFile || !binary.canExecute()) {
            throw IOException(RovsErrorMessages.CORE_NOT_INSTALLED)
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
                    val event = RovsEventParser.parse(trimmed)
                    if (event != null) {
                        handleEvent(event)
                    } else {
                        handlePlainLine(trimmed)
                    }
                }
            }
        } catch (e: IOException) {
            if (!stopping.get()) {
                logs.log(TAG, "Чтение вывода ядра RoVS прервано: ${e.message}", LogLevel.WARN)
            }
        }
        val exitCode = runCatching {
            if (proc.waitFor(EXIT_WAIT_MS, TimeUnit.MILLISECONDS)) proc.exitValue() else -1
        }.getOrDefault(-1)
        handleProcessExit(exitCode)
    }

    private fun handleEvent(event: RovsEvent) {
        when (event) {
            is RovsEvent.Started -> logInfo(
                "Ядро RoVS запущено" + event.message.takeIf { it.isNotBlank() }?.let { ": $it" }.orEmpty(),
            )

            is RovsEvent.Stopped -> logInfo("Ядро RoVS остановлено")
            is RovsEvent.Process -> logDebug("PID ядра RoVS: ${event.pid}")
            is RovsEvent.Ready -> logDebug("Воркер ${event.worker} готов")
            is RovsEvent.Dtls -> logDebug(
                "DTLS: воркер ${event.worker}" +
                    event.message.takeIf { it.isNotBlank() }?.let { " — $it" }.orEmpty(),
            )

            is RovsEvent.ActiveZero -> logWarn(
                "Нет активных воркеров" +
                    event.message.takeIf { it.isNotBlank() }?.let { ": $it" }.orEmpty(),
            )

            is RovsEvent.CallUnavailable -> logWarn(
                RovsErrorMessages.callUnavailable(event.hash, event.code),
            )

            RovsEvent.NetworkSuspect -> logWarn("Подозрение на проблемы с сетью")
            is RovsEvent.ServerRestart -> logWarn(
                "Сервер перезапускается" +
                    event.source.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty(),
            )

            is RovsEvent.Config -> handleConfig(event.config)
            is RovsEvent.Routing -> logDebug("Маршрутизация обновлена")
            is RovsEvent.Workers -> logInfo("Сервер назначил воркеров: ${event.workers}")
            is RovsEvent.Stats -> handleStats(event)
            RovsEvent.TunLost -> handleTunLost()
            is RovsEvent.CaptchaRequest -> {
                if (!isReady()) {
                    failStart(RovsErrorMessages.CAPTCHA_REQUIRED)
                } else {
                    runtimeFatal(RovsErrorMessages.CAPTCHA_REQUIRED)
                }
            }

            is RovsEvent.CaptchaDone -> logInfo(
                if (event.success) "Капча пройдена" else "Капча не пройдена",
            )

            is RovsEvent.Progress -> logDebug("Получение учётных данных…")
            is RovsEvent.Error -> handleError(event)
        }
    }

    private fun handlePlainLine(line: String) {
        val redacted = redactor.redact(line)
        logs.log(TAG, redacted, LogLevel.INFO)
        if (isReady() || failure.get() != null) return
        when {
            redacted.contains("FATAL_AUTH", ignoreCase = true) ||
                redacted.contains("AUTH_RETRY", ignoreCase = true) ||
                redacted.contains("неверный пароль", ignoreCase = true) ->
                failStart(RovsErrorMessages.fatalError("", redacted))

            redacted.contains("FATAL_PROTOCOL", ignoreCase = true) ->
                failStart(RovsErrorMessages.PROTOCOL_MISMATCH)
        }
    }

    private fun handleError(event: RovsEvent.Error) {
        val message = RovsErrorMessages.fatalError(event.code, redactor.redact(event.message))
        if (!event.fatal) {
            logWarn("Ошибка ядра: $message")
            return
        }
        lastFatalMessage.set(message)
        if (!isReady()) {
            failStart(message)
        } else {
            runtimeFatal(message)
        }
    }

    private fun handleConfig(configValue: String) {
        if (failure.get() != null || stopping.get()) return
        if (isReady()) {
            logDebug("Повторное событие CONFIG проигнорировано")
            return
        }
        val trimmed = configValue.trim()
        val parsed = if (trimmed.isEmpty()) null else TunConfParser.parse(trimmed)
        if (parsed == null) {
            failStart(RovsErrorMessages.NO_TUN_CONF)
            return
        }
        synchronized(tunLock) {
            if (stopping.get() || failure.get() != null || isReady()) return
            tunConf = parsed
            val fd = try {
                tunProvider.establish(TunConfig.rovs(parsed))
            } catch (e: Throwable) {
                failStart(e.message?.takeIf { it.isNotBlank() } ?: RovsErrorMessages.TUN_NOT_ACCEPTED)
                return
            }
            tunFd = fd
            try {
                TunHandoff.pushFd(
                    socketName = socketName,
                    tunFd = fd,
                    isCancelled = { stopping.get() },
                )
            } catch (e: IOException) {
                failStart(e.message?.takeIf { it.isNotBlank() } ?: RovsErrorMessages.TUN_NOT_ACCEPTED)
                return
            }
            logInfo("TUN-интерфейс передан ядру (${parsed.ip}, DNS ${parsed.dns})")
            readyLatch.countDown()
        }
    }

    private fun handleStats(event: RovsEvent.Stats) {
        VpnStatusStore.updateTraffic(Protocol.ROVS, event.active, event.bytesUp, event.bytesDown)
    }

    private fun handleTunLost() {
        if (!isReady() || stopping.get()) return
        val conf = tunConf ?: return
        val now = System.currentTimeMillis()
        val previous = lastTunLossAt.getAndSet(now)
        val rebuild = previous != 0L && now - previous < tunLossRebuildWindowMs
        Thread({
            synchronized(tunLock) {
                if (stopping.get()) return@Thread
                val current = tunFd
                if (!rebuild && current != null) {
                    try {
                        TunHandoff.pushFd(
                            socketName = socketName,
                            tunFd = current,
                            isCancelled = { stopping.get() },
                        )
                        logInfo("[TUN] Повторная выдача действующего TUN FD")
                        return@Thread
                    } catch (e: IOException) {
                        logWarn("[TUN] Не удалось переотправить TUN FD: ${e.message}")
                    }
                }
                if (stopping.get()) return@Thread
                try {
                    val replacement = tunProvider.establish(TunConfig.rovs(conf))
                    TunHandoff.pushFd(
                        socketName = socketName,
                        tunFd = replacement,
                        isCancelled = { stopping.get() },
                    )
                    tunFd = replacement
                    if (current != null && current !== replacement) {
                        runCatching { current.close() }
                    }
                    logWarn("[TUN] TUN-интерфейс пересоздан и передан ядру")
                } catch (e: IOException) {
                    if (!stopping.get()) {
                        val message = e.message?.takeIf { it.isNotBlank() }
                            ?: RovsErrorMessages.TUN_NOT_ACCEPTED
                        logError("[TUN] Не удалось восстановить TUN: $message")
                        runtimeFatal(message)
                    }
                }
            }
        }, "mimic-rovs-tun-recovery").apply {
            isDaemon = true
            start()
        }
    }

    private fun handleProcessExit(exitCode: Int) {
        if (stopping.get()) return
        if (failure.get() != null) return
        if (!isReady()) {
            failStart(lastFatalMessage.get() ?: RovsErrorMessages.processExited(exitCode))
            return
        }
        if (lastFatalMessage.get() != null) return
        val suffix = if (exitCode >= 0) " (код $exitCode)" else ""
        runtimeFatal(RovsErrorMessages.CONNECTION_LOST + suffix)
    }

    private fun runtimeFatal(message: String) {
        if (stopping.get()) return
        if (!runtimeFatalSent.compareAndSet(false, true)) return
        state.set(TransportStatus.FAILED)
        logError(message)
        VpnStatusStore.setError(message, Protocol.ROVS)
        runCatching {
            context.stopService(Intent(context, MimicVpnService::class.java))
        }.onFailure {
            logs.log(TAG, "Не удалось остановить VPN-сервис: ${it.message}", LogLevel.WARN)
        }
    }

    private fun terminateProcess() {
        val proc = process
        val out = stdin
        if (proc != null) {
            if (proc.isAlive && out != null) {
                runCatching {
                    out.write("STOP\n".toByteArray(Charsets.UTF_8))
                    out.flush()
                }
            }
            runCatching { out?.close() }
            stdin = null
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
    private fun logDebug(message: String) = logs.log(TAG, message, LogLevel.DEBUG)
    private fun logWarn(message: String) = logs.log(TAG, message, LogLevel.WARN)
    private fun logError(message: String) = logs.log(TAG, message, LogLevel.ERROR)

    companion object {
        const val BINARY_NAME = "librovs.so"
        const val START_TIMEOUT_MS = 60_000L
        const val STOP_GRACE_MS = 1_500L
        const val STOP_KILL_WAIT_MS = 1_000L
        const val TUN_LOSS_REBUILD_WINDOW_MS = 30_000L
        private const val FORCE_KILL_WAIT_MS = 500L
        private const val EXIT_WAIT_MS = 500L
        private const val READER_JOIN_MS = 1_000L
        private const val TAG = "RoVS"
    }
}
