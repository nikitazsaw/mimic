package app.mimic.vpn.core.tots

import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.UUID

/**
 * Виртуальный IPv4 TUN-адрес ToTS: SHA-256 от 16 сырых байт UUID device_id
 * (big-endian), затем `10.77.(1 + digest[0] % 253).(1 + digest[1] % 253)`.
 * Совпадает с `ConnectionConfig::virtual_ipv4()` в tots-core.
 */
object TotsVirtualIp {
    private const val FIRST_OCTET = 10
    private const val SECOND_OCTET = 77

    @Throws(TotsLinkException::class)
    fun fromDeviceId(deviceId: String): String {
        val uuid = try {
            UUID.fromString(deviceId.trim())
        } catch (_: IllegalArgumentException) {
            throw TotsLinkException(TotsErrorMessages.LINK_DEVICE_ID)
        }
        val raw = ByteBuffer.allocate(16)
            .putLong(uuid.mostSignificantBits)
            .putLong(uuid.leastSignificantBits)
            .array()
        val digest = MessageDigest.getInstance("SHA-256").digest(raw)
        val a = 1 + ((digest[0].toInt() and 0xFF) % 253)
        val b = 1 + ((digest[1].toInt() and 0xFF) % 253)
        return "$FIRST_OCTET.$SECOND_OCTET.$a.$b"
    }
}
