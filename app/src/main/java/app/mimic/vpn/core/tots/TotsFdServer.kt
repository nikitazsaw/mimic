package app.mimic.vpn.core.tots

import android.net.LocalServerSocket
import android.net.LocalSocket
import android.os.ParcelFileDescriptor
import android.os.Process
import app.mimic.vpn.core.transport.TunHandoff
import java.io.Closeable
import java.io.IOException
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * Передача TUN-дескриптора ядру ToTS по абстрактному unix-сокету.
 *
 * В отличие от RoVS (push: ядро слушает `--tun-uds`), ToTS работает в режиме
 * pull: Mimic создаёт [LocalServerSocket] с именем `mimic-tots-<hex>`,
 * передаёт его в `--tun-fd-socket`, дочерний процесс подключается сам, а
 * Mimic отвечает одним байтом `0x01` + `SCM_RIGHTS` с fd TUN.
 */
class TotsFdServer private constructor(
    private val server: LocalServerSocket,
    val socketName: String,
) : Closeable {

    @Volatile
    private var closed = false

    /**
     * Ждёт подключения ядра ([timeoutMs]) и отправляет ему [tunFd].
     * Проверяет UID пира, если платформа его отдаёт.
     */
    @Throws(IOException::class)
    fun acceptAndSend(
        tunFd: ParcelFileDescriptor,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
        isCancelled: () -> Boolean = { false },
    ) {
        if (closed) throw IOException(TotsErrorMessages.TUN_TIMEOUT)
        val executor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "mimic-tots-accept").apply { isDaemon = true }
        }
        var client: LocalSocket? = null
        try {
            val future = executor.submit<LocalSocket> { server.accept() }
            client = try {
                future.get(timeoutMs, TimeUnit.MILLISECONDS)
            } catch (_: TimeoutException) {
                future.cancel(true)
                if (isCancelled()) throw IOException(TotsErrorMessages.TUN_CONNECT_TIMEOUT)
                throw IOException(TotsErrorMessages.TUN_CONNECT_TIMEOUT)
            } catch (_: ExecutionException) {
                throw IOException(TotsErrorMessages.TUN_TIMEOUT)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                throw IOException(TotsErrorMessages.TUN_TIMEOUT)
            }
            val peerUid = runCatching { client.peerCredentials.uid }.getOrNull()
            if (peerUid != null && peerUid != Process.myUid()) {
                throw IOException("Неожиданный UID ядра ToTS: $peerUid")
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

    companion object {
        const val DEFAULT_TIMEOUT_MS = 15_000L
        private const val HANDSHAKE_BYTE = 1

        @Throws(IOException::class)
        fun open(): TotsFdServer {
            val name = TunHandoff.generateSocketName(TunHandoff.PREFIX_TOTS)
            return TotsFdServer(LocalServerSocket(name), name)
        }
    }
}
