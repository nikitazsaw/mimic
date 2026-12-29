package app.mimic.vpn.core.transport

import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.os.ParcelFileDescriptor
import app.mimic.vpn.core.rovs.RovsErrorMessages
import java.io.IOException
import java.security.SecureRandom

/**
 * Передача TUN-дескриптора дочернему ядру по абстрактному unix-сокету.
 *
 * Режим push (RoVS): ядро слушает `--tun-uds <name>`, приложение подключается
 * через [LocalSocket] в namespace ABSTRACT, отправляет 1 байт + fd (`SCM_RIGHTS`)
 * и ждёт подтверждение — байт `1`. Повторная отправка fd на тот же сокет
 * безопасна: ядро RoVS принимает замену дескриптора без перезапуска.
 */
object TunHandoff {
    const val PREFIX_ROVS = "mimic-rvs-"
    const val PREFIX_JOREY = "mimic-jry-"
    const val PREFIX_TOTS = "mimic-tots-"
    const val PREFIX_MRTT = "mimic-mrtt-"
    const val PREFIX_QWDTT = "mimic-qwdt-"
    const val CONNECT_TIMEOUT_MS = 15_000L
    const val RETRY_INTERVAL_MS = 500L
    const val ACK_TIMEOUT_MS = 3_000L
    const val MAX_ABSTRACT_NAME_BYTES = 107
    private const val HANDSHAKE_BYTE = 1
    private const val ACK_BYTE = 1
    private val random = SecureRandom()

    /** Генерирует случайное имя сокета: `<prefix><16 hex>` (64 бита энтропии). */
    fun generateSocketName(prefix: String = PREFIX_ROVS): String {
        require(prefix.isNotEmpty()) { "Префикс имени сокета не может быть пустым" }
        val bytes = ByteArray(8)
        random.nextBytes(bytes)
        val hex = buildString(16) {
            bytes.forEach { byte ->
                val value = byte.toInt() and 0xFF
                append(HEX[value ushr 4])
                append(HEX[value and 0x0F])
            }
        }
        val name = prefix + hex
        require(name.toByteArray(Charsets.UTF_8).size <= MAX_ABSTRACT_NAME_BYTES) {
            "Имя абстрактного сокета длиннее $MAX_ABSTRACT_NAME_BYTES байт"
        }
        return name
    }

    /**
     * Подключается к абстрактному сокету [socketName] (ретраи каждые
     * [retryIntervalMs] до [connectTimeoutMs]), отправляет [tunFd] с маркерным
     * байтом и ждёт ack `1` в течение [ackTimeoutMs].
     */
    @Throws(IOException::class)
    fun pushFd(
        socketName: String,
        tunFd: ParcelFileDescriptor,
        connectTimeoutMs: Long = CONNECT_TIMEOUT_MS,
        retryIntervalMs: Long = RETRY_INTERVAL_MS,
        ackTimeoutMs: Long = ACK_TIMEOUT_MS,
        isCancelled: () -> Boolean = { false },
    ) {
        val deadlineNanos = System.nanoTime() + connectTimeoutMs * 1_000_000L
        while (true) {
            if (isCancelled()) throw IOException(RovsErrorMessages.TUN_HANDOFF_CANCELLED)
            val socket = LocalSocket()
            try {
                socket.connect(LocalSocketAddress(socketName, LocalSocketAddress.Namespace.ABSTRACT))
            } catch (e: IOException) {
                runCatching { socket.close() }
                if (System.nanoTime() >= deadlineNanos) {
                    throw IOException(
                        "${RovsErrorMessages.TUN_NOT_ACCEPTED}: сокет $socketName недоступен",
                        e,
                    )
                }
                sleepCancellable(retryIntervalMs, isCancelled)
                continue
            }
            try {
                socket.setFileDescriptorsForSend(arrayOf(tunFd.fileDescriptor))
                socket.outputStream.write(HANDSHAKE_BYTE)
                socket.outputStream.flush()
                socket.soTimeout = ackTimeoutMs.toInt()
                val ack = socket.inputStream.read()
                if (ack != ACK_BYTE) {
                    throw IOException("${RovsErrorMessages.TUN_NOT_ACCEPTED}: неожиданный ответ $ack")
                }
                return
            } catch (e: IOException) {
                throw IOException(
                    "${RovsErrorMessages.TUN_NOT_ACCEPTED}: ${e.message ?: "ошибка передачи"}",
                    e,
                )
            } finally {
                runCatching { socket.close() }
            }
        }
    }

    private fun sleepCancellable(ms: Long, isCancelled: () -> Boolean) {
        val end = System.nanoTime() + ms * 1_000_000L
        while (!isCancelled()) {
            val remaining = end - System.nanoTime()
            if (remaining <= 0) return
            try {
                Thread.sleep((remaining / 1_000_000L).coerceAtLeast(1L))
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return
            }
        }
    }

    private const val HEX = "0123456789abcdef"
}
