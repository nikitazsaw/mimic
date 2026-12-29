package app.mimic.vpn.core.transport

import android.content.Context
import android.net.LocalServerSocket
import android.net.LocalSocket
import android.os.ParcelFileDescriptor
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicInteger

/**
 * Передаёт TUN-дескриптор дочернему нативному процессу через абстрактный
 * unix-сокет по механизму SCM_RIGHTS.
 *
 * Сторона приложения — сервер сокета:
 * 1. [open] создаёт [LocalServerSocket] со случайным абстрактным именем
 *    `mimic_tun_<pid>_<n>`.
 * 2. [startChild] запускает исполняемый файл из `applicationInfo.nativeLibraryDir`;
 *    в аргументах плейсхолдер [SOCKET_PLACEHOLDER] заменяется на имя сокета.
 * 3. Дочерний процесс подключается к абстрактному сокету `\0<socketName>`
 *    (`AF_UNIX`, `SOCK_STREAM`).
 * 4. [sendFd] вызывает [LocalSocket.setFileDescriptorsForSend] и пишет один байт
 *    (`0x01`): ядро доставляет байт и дескриптор TUN как ancillary data.
 * 5. Дочерний процесс вызывает `recvmsg()` и получает fd TUN.
 *
 * Используется классический API [LocalSocket], доступный с API 1, поэтому схема
 * работает на всех поддерживаемых версиях Android (26+) без отдельных веток.
 * [tunFd] остаётся во владении вызывающей стороны (сервиса).
 *
 * Пример для интеграции протокола:
 * ```
 * val child = TunFdSocket.startChild(
 *     context = context,
 *     binaryName = "libtots.so",
 *     args = listOf("--config", link, "--tun-fd-socket", TunFdSocket.SOCKET_PLACEHOLDER),
 *     tunFd = tunFd,
 * )
 * // child.process — handle дочернего процесса, child.close() завершает его.
 * ```
 */
class TunFdSocket private constructor(
    private val server: LocalServerSocket,
    val socketName: String,
) : Closeable {

    @Volatile
    private var closed = false

    /**
     * Принимает подключение дочернего процесса и отправляет ему [tunFd].
     *
     * @throws IOException если процесс не подключился за [timeoutMs] или запись не удалась.
     */
    @Throws(IOException::class)
    fun sendFd(tunFd: ParcelFileDescriptor, timeoutMs: Long = DEFAULT_TIMEOUT_MS) {
        if (closed) throw IOException("Сокет $socketName уже закрыт")
        val executor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "mimic-tun-accept").apply { isDaemon = true }
        }
        var client: LocalSocket? = null
        try {
            val future = executor.submit<LocalSocket> { server.accept() }
            client = try {
                future.get(timeoutMs, TimeUnit.MILLISECONDS)
            } catch (e: TimeoutException) {
                future.cancel(true)
                throw IOException("Дочерний процесс не подключился к сокету $socketName за $timeoutMs мс", e)
            } catch (e: ExecutionException) {
                throw IOException("Не удалось принять подключение к сокету $socketName", e.cause ?: e)
            }
            client.setFileDescriptorsForSend(arrayOf(tunFd.fileDescriptor))
            client.outputStream.write(HANDSHAKE_BYTE)
            client.outputStream.flush()
        } finally {
            runCatching { client?.close() }
            runCatching { close() }
            executor.shutdownNow()
        }
    }

    override fun close() {
        if (closed) return
        closed = true
        runCatching { server.close() }
    }

    /**
     * Handle запущенного дочернего процесса, получившего TUN-дескриптор.
     * [close] сначала пытается завершить процесс штатно, затем принудительно.
     */
    class ChildProcess(
        val socketName: String,
        val process: Process,
        val binary: File,
        val logFile: File,
    ) : Closeable {
        override fun close() {
            process.destroy()
            if (process.isAlive) {
                runCatching { process.waitFor(TERMINATE_TIMEOUT_MS, TimeUnit.MILLISECONDS) }
            }
            if (process.isAlive) {
                process.destroyForcibly()
            }
        }
    }

    companion object {
        const val SOCKET_PLACEHOLDER = "{socket}"
        const val DEFAULT_TIMEOUT_MS = 5_000L
        private const val HANDSHAKE_BYTE = 1
        private const val TERMINATE_TIMEOUT_MS = 500L
        private val sequence = AtomicInteger(0)

        /** Создаёт абстрактный серверный сокет со случайным именем. */
        @Throws(IOException::class)
        fun open(): TunFdSocket {
            val name = "mimic_tun_${android.os.Process.myPid()}_${sequence.incrementAndGet()}"
            return TunFdSocket(LocalServerSocket(name), name)
        }

        /**
         * Создаёт сокет, запускает [binaryName] из `nativeLibraryDir` приложения
         * и передаёт процессу [tunFd]. Возвращает handle запущенного процесса.
         *
         * stdout и stderr процесса (объединённые) пишутся в
         * `filesDir/logs/<binaryName>.log`, чтобы процесс не блокировался на
         * заполненном pipe и его диагностика была доступна разработчику.
         *
         * @param args аргументы командной строки; [SOCKET_PLACEHOLDER] заменяется на имя сокета.
         */
        @Throws(IOException::class)
        fun startChild(
            context: Context,
            binaryName: String,
            args: List<String> = emptyList(),
            tunFd: ParcelFileDescriptor,
            timeoutMs: Long = DEFAULT_TIMEOUT_MS,
        ): ChildProcess {
            val binary = resolveBinary(context, binaryName)
            val logFile = prepareLogFile(context, binaryName)
            val socket = open()
            var process: Process? = null
            try {
                val command = buildList {
                    add(binary.absolutePath)
                    args.forEach { add(it.replace(SOCKET_PLACEHOLDER, socket.socketName)) }
                }
                process = ProcessBuilder(command)
                    .directory(context.filesDir)
                    .redirectErrorStream(true)
                    .redirectOutput(logFile)
                    .start()
                socket.sendFd(tunFd, timeoutMs)
                if (!process.isAlive) {
                    val exitCode = runCatching { process.exitValue() }.getOrDefault(-1)
                    throw IOException("Процесс $binaryName завершился до передачи TUN (код $exitCode)")
                }
                return ChildProcess(
                    socketName = socket.socketName,
                    process = process,
                    binary = binary,
                    logFile = logFile,
                )
            } catch (e: Throwable) {
                runCatching { socket.close() }
                process?.let { runCatching { it.destroyForcibly() } }
                if (e is IOException) throw e
                throw IOException("Не удалось запустить $binaryName: ${e.message}", e)
            }
        }

        private fun resolveBinary(context: Context, binaryName: String): File {
            val nativeDir = File(context.applicationInfo.nativeLibraryDir)
            val binary = File(nativeDir, binaryName)
            if (!binary.isFile) {
                throw IOException("Нативный клиент $binaryName не найден в ${nativeDir.absolutePath}")
            }
            if (!binary.canExecute()) {
                throw IOException("Нативный клиент $binaryName не является исполняемым: ${binary.absolutePath}")
            }
            return binary
        }

        private fun prepareLogFile(context: Context, binaryName: String): File {
            val logsDir = File(context.filesDir, "logs").apply { mkdirs() }
            return File(logsDir, "$binaryName.log")
        }
    }
}
