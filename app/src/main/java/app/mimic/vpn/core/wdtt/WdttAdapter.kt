package app.mimic.vpn.core.wdtt

import android.content.Context
import android.content.Intent
import android.os.ParcelFileDescriptor
import app.mimic.vpn.MimicApplication
import app.mimic.vpn.core.captcha.CaptchaBridge
import app.mimic.vpn.core.captcha.CaptchaClient
import app.mimic.vpn.core.captcha.CaptchaFailure
import app.mimic.vpn.core.captcha.UnavailableCaptchaPresenter
import app.mimic.vpn.core.log.LogLevel
import app.mimic.vpn.core.log.LogRedactor
import app.mimic.vpn.core.log.LogRepository
import app.mimic.vpn.core.model.Protocol
import app.mimic.vpn.core.transport.SOCKS_START_TIMEOUT_MESSAGE
import app.mimic.vpn.core.transport.SocksTunBridge
import app.mimic.vpn.core.transport.isCoreProblemLine
import app.mimic.vpn.core.transport.socksStartupError
import app.mimic.vpn.core.transport.TunConfig
import app.mimic.vpn.core.transport.TunProvider
import app.mimic.vpn.core.transport.Transport
import app.mimic.vpn.core.transport.TransportStatus
import app.mimic.vpn.core.vpn.MimicVpnService
import app.mimic.vpn.core.vpn.VpnStatusStore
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
import org.json.JSONObject

/**
 * Транспорт WDTT Plus: `libwdttplus.so` получает флаги в argv и секреты
 * (START_CONFIG) на stdin, туннель поднимает как SOCKS5, который занимает
 * [TunFdSocket] и обслуживает TUN приложения.
 */
class WdttAdapter(
    private val context: Context,
    private val launchConfig: WdttLaunchConfig,
    private val socksUser: String,
    private val socksPassword: String,
    private val logs: LogRepository,
    private val tunProvider: TunProvider,
    private val tunConfig: TunConfig,
) : Transport {

    override val protocol: Protocol = Protocol.WDTT

    private val state = AtomicReference(TransportStatus.STOPPED)
    private val stopping = AtomicBoolean(false)
    private val runtimeFatalSent = AtomicBoolean(false)
    private val ready = CountDownLatch(1)
    private val failure = AtomicReference<String?>(null)
    private val lastErrorLine = AtomicReference<String?>(null)
    private lateinit var redactor: LogRedactor
    private val captcha = CaptchaBridge(
        client = CaptchaClient.WDTTPLUS,
        writeLine = { line -> sendCommand(line) },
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
    private var lifecycle: WdttLifecycle? = null

    override fun status(): TransportStatus = state.get()

    @Volatile
    private var tunFd: android.os.ParcelFileDescriptor? = null
    @Volatile
    private var bridge: SocksTunBridge? = null

    override fun start() {
        if (!state.compareAndSet(TransportStatus.STOPPED, TransportStatus.STARTING)) {
            throw IOException(WdttErrorMessages.CORE_START_FAILED)
        }
        try {
            val binary = resolveBinary()
            val session = File(context.cacheDir, "wdtt/session-${UUID.randomUUID()}")
            check(session.mkdirs() || session.isDirectory) { "Не удалось создать сессию WDTT" }
            sessionDir = session

            val start = JSONObject(launchConfig.start.toString())
            if ("-vk-teams=true" in launchConfig.args) {
                val teamsDir = File(context.noBackupFilesDir, "wdttplus/teams")
                check(teamsDir.isDirectory || teamsDir.mkdirs()) { WdttErrorMessages.CORE_START_FAILED }
                WdttLaunchExtras.applyTeams(start, launchConfig.args, teamsDir)
            }
            var commandArgs = launchConfig.args
            if ("-rt-masque=true" in commandArgs) {
                val state = File(context.noBackupFilesDir, "wdttplus")
                check(state.isDirectory || state.mkdirs()) { WdttErrorMessages.CORE_START_FAILED }
                commandArgs = WdttLaunchExtras.masqueArgs(commandArgs, File(state, "rt-masque-v1.json"))
            }
            redactor = LogRedactor(
                launchConfig.hashes +
                    launchConfig.start.optString("connection_password") +
                    start.optString("teams_key"),
            )
            val argv = commandArgs.map { redactor.redact(it) ?: it }
            val builder = ProcessBuilder(argv)
                .directory(session)
                .redirectErrorStream(true)
            builder.environment()["LD_LIBRARY_PATH"] = context.applicationInfo.nativeLibraryDir
            builder.environment()["XDG_CACHE_HOME"] = (session.parentFile ?: session).absolutePath
            val started = builder.start()
            process = started
            stdin = started.outputStream

            // Секреты уходят на stdin: START_CONFIG|<base64 url-safe>
            sendCommand(
                WdttErrorMessages.START_CONFIG_PREFIX +
                    WdttStartConfig.encode(start.toString()),
            )
            lifecycle = WdttLifecycle(context) { command -> sendCommand(command) }

            readerThread = Thread({ readLoop(started) }, "mimic-wdtt-reader").apply {
                isDaemon = true
                start()
            }

            val startedAt = System.currentTimeMillis()
            var pausedMs = 0L
            var lastTick = startedAt
            var isReady = false
            while (!stopping.get()) {
                val now = System.currentTimeMillis()
                if (captcha.waiting) pausedMs += now - lastTick
                lastTick = now
                if (now - startedAt - pausedMs >= START_TIMEOUT_MS) break
                if (ready.await(100, TimeUnit.MILLISECONDS)) {
                    isReady = true
                    break
                }
            }
            if (!isReady) {
                throw IOException(
                    socksStartupError(
                        failure = failure.get(),
                        lastCoreErrorLine = lastErrorLine.get(),
                        processExit = null,
                        processExitedMessage = { "Ядро WDTT завершилось (код $it)" },
                        timeoutMessage = SOCKS_START_TIMEOUT_MESSAGE,
                    ),
                )
            }
            failure.get()?.let { throw IOException(it) }
            val fd = tunProvider.establish(tunConfig)
            tunFd = fd
            val newBridge = SocksTunBridge(
                context = context,
                tunFd = fd,
                mtu = tunConfig.mtu,
                ipv4 = tunConfig.address,
                socksPort = launchConfig.socksPort,
                socksUser = socksUser,
                socksPassword = socksPassword,
                logs = logs,
                tag = TAG,
                protocol = Protocol.WDTT,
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
            throw e
        }
    }

    override fun stop() {
        if (state.get() == TransportStatus.STOPPED) return
        stopping.set(true)
        bridge?.let { b -> runCatching { b.close() } }
        bridge = null
        tunFd?.let { fd -> runCatching { fd.close() } }
        tunFd = null
        terminateProcess()
        state.set(TransportStatus.STOPPED)
    }

    private fun resolveBinary(): File {
        val binary = File(context.applicationInfo.nativeLibraryDir, "libwdttplus.so")
        if (!binary.isFile || !binary.canExecute()) {
            throw IOException(WdttErrorMessages.CORE_NOT_INSTALLED)
        }
        return binary
    }

    private fun readLoop(proc: Process) {
        try {
            BufferedReader(InputStreamReader(proc.inputStream, Charsets.UTF_8)).useLines { lines ->
                for (raw in lines) {
                    val line = raw.trim()
                    if (line.isEmpty()) continue
                    handleLine(line)
                }
            }
        } catch (e: IOException) {
            if (!stopping.get()) logs.log(TAG, "Вывод ядра WDTT прерван: ${e.message}")
        } finally {
            captcha.close()
        }
        val code = runCatching { proc.waitFor() }.getOrDefault(-1)
        handleProcessExit(code)
    }

    private fun handleProcessExit(exitCode: Int) {
        if (stopping.get() || failure.get() != null) return
        if (ready.count != 0L) {
            fail("Ядро WDTT завершилось до готовности (код $exitCode)")
            return
        }
        val suffix = if (exitCode >= 0) " (код $exitCode)" else ""
        runtimeFatal(WdttErrorMessages.CONNECTION_LOST + suffix)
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

    private fun handleLine(line: String) {
        if (captcha.accept(line)) return
        val cleaned = redactor.redact(line)
        if (isCoreProblemLine(cleaned)) {
            lastErrorLine.compareAndSet(null, cleaned)
        }
        if (cleaned.contains("LISTEN") || cleaned.contains("ready")) {
            ready.countDown()
        }
        if (CaptchaFailure.matches(cleaned) && ready.count != 0L) {
            fail(CaptchaFailure.MESSAGE)
            return
        }
        logs.log(TAG, cleaned)
    }

    private fun fail(message: String) {
        if (failure.compareAndSet(null, message)) ready.countDown()
        logs.log(TAG, message)
    }

    private fun sendCommand(command: String) {
        val out = stdin ?: return
        synchronized(this) {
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
            // Команда STOP по stdin даёт ядру штатно закрыть сессию (референс CarrierProcess.close).
            synchronized(this) {
                runCatching {
                    stdin?.write("STOP\n".toByteArray(Charsets.UTF_8))
                    stdin?.flush()
                    stdin?.close()
                }
            }
            stdin = null
            val exited = runCatching { proc.waitFor(STOP_GRACE_MS, TimeUnit.MILLISECONDS) }.getOrDefault(false)
            if (!exited) {
                runCatching { proc.destroy() }
                val terminated = runCatching { proc.waitFor(STOP_GRACE_MS, TimeUnit.MILLISECONDS) }.getOrDefault(false)
                if (!terminated) {
                    runCatching { proc.destroyForcibly() }
                    runCatching { proc.waitFor(STOP_GRACE_MS, TimeUnit.MILLISECONDS) }
                }
            }
        }
        stdin = null
        process = null
        sessionDir?.let { dir -> runCatching { dir.deleteRecursively() } }
        sessionDir = null
    }

    companion object {
        private const val TAG = "WDTT"
        private const val START_TIMEOUT_MS = 30_000L
        private const val STOP_GRACE_MS = 1_000L
        fun resolveBinary(context: Context): File =
            File(context.applicationInfo.nativeLibraryDir, "libwdttplus.so")
    }
}
