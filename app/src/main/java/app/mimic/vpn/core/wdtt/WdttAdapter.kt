package app.mimic.vpn.core.wdtt

import android.content.Context
import android.os.ParcelFileDescriptor
import app.mimic.vpn.core.log.LogRedactor
import app.mimic.vpn.core.log.LogRepository
import app.mimic.vpn.core.model.Protocol
import app.mimic.vpn.core.transport.SocksTunBridge
import app.mimic.vpn.core.transport.TunConfig
import app.mimic.vpn.core.transport.TunProvider
import app.mimic.vpn.core.transport.Transport
import app.mimic.vpn.core.transport.TransportStatus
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
    private val ready = CountDownLatch(1)
    private val failure = AtomicReference<String?>(null)
    private val redactor = LogRedactor(launchConfig.hashes + launchConfig.start.optString("connection_password"))

    private var process: Process? = null
    @Volatile
    private var stdin: OutputStream? = null
    @Volatile
    private var readerThread: Thread? = null
    @Volatile
    private var sessionDir: File? = null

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

            val argv = launchConfig.args.map { redactor.redact(it) ?: it }
            val builder = ProcessBuilder(argv)
                .directory(session)
                .redirectErrorStream(true)
            val started = builder.start()
            process = started
            stdin = started.outputStream

            // Секреты уходят на stdin: START_CONFIG|<base64 url-safe>\n
            val startLine = WdttErrorMessages.START_CONFIG_PREFIX +
                WdttStartConfig.encode(launchConfig.start.toString()) + "\n"
            stdin!!.write(startLine.toByteArray(Charsets.UTF_8))
            stdin!!.flush()

            readerThread = Thread({ readLoop(started) }, "mimic-wdtt-reader").apply {
                isDaemon = true
                start()
            }

            val ready = ready.await(START_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            if (!ready) {
                throw IOException(failure.get() ?: WdttErrorMessages.CORE_TIMEOUT)
            }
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
        }
        val code = runCatching { proc.waitFor() }.getOrDefault(-1)
        if (!stopping.get() && ready.count != 0L) {
            fail("Ядро WDTT завершилось до готовности (код $code)")
        }
    }

    private fun handleLine(line: String) {
        val cleaned = redactor.redact(line) ?: return
        if (cleaned.contains("LISTEN") || cleaned.contains("ready")) {
            ready.countDown()
        }
        logs.log(TAG, cleaned)
    }

    private fun fail(message: String) {
        if (failure.compareAndSet(null, message)) ready.countDown()
        logs.log(TAG, message)
    }

    private fun terminateProcess() {
        val proc = process
        if (proc != null && proc.isAlive) {
            runCatching { proc.destroy() }
            runCatching { proc.waitFor(STOP_GRACE_MS, TimeUnit.MILLISECONDS) }
            if (proc.isAlive) runCatching { proc.destroyForcibly() }
        }
        process = null
        sessionDir?.let { dir -> runCatching { dir.deleteRecursively() } }
        sessionDir = null
    }

    companion object {
        private const val TAG = "WDTT"
        private const val START_TIMEOUT_MS = 30_000L
        private const val STOP_GRACE_MS = 3_000L
        fun resolveBinary(context: Context): File =
            File(context.applicationInfo.nativeLibraryDir, "libwdttplus.so")
    }
}
