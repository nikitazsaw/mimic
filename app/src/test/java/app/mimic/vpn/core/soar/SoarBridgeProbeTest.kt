package app.mimic.vpn.core.soar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket

class SoarBridgeProbeTest {

    private enum class Mode { AUTH_OK, AUTH_REJECT, NO_AUTH_ACCEPTED }

    private fun withFakeSocks(
        mode: Mode,
        expectedUser: String = "user",
        expectedPass: String = "pass",
        block: (Int) -> Unit,
    ) {
        val server = ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"))
        val thread = Thread {
            try {
                while (!server.isClosed) {
                    val conn = server.accept()
                    try {
                        handle(conn, mode, expectedUser, expectedPass)
                    } catch (_: IOException) {
                    } finally {
                        runCatching { conn.close() }
                    }
                }
            } catch (_: IOException) {
            }
        }.apply {
            isDaemon = true
            start()
        }
        try {
            block(server.localPort)
        } finally {
            runCatching { server.close() }
            runCatching { thread.join(1_000) }
        }
    }

    private fun handle(conn: Socket, mode: Mode, user: String, pass: String) {
        conn.soTimeout = 2_000
        val input = conn.getInputStream()
        val output = conn.getOutputStream()
        val head = ByteArray(2)
        if (!readFully(input, head) || head[0].toInt() != 5) return
        val methods = ByteArray(head[1].toInt() and 0xFF)
        if (!readFully(input, methods)) return
        if (mode == Mode.NO_AUTH_ACCEPTED) {
            output.write(byteArrayOf(5, 0))
            output.flush()
            return
        }
        if (methods.none { (it.toInt() and 0xFF) == 2 }) {
            output.write(byteArrayOf(5, 255.toByte()))
            output.flush()
            return
        }
        output.write(byteArrayOf(5, 2))
        output.flush()
        val authHead = ByteArray(2)
        if (!readFully(input, authHead) || authHead[0].toInt() != 1) return
        val username = ByteArray(authHead[1].toInt() and 0xFF)
        if (!readFully(input, username)) return
        val passLen = input.read()
        if (passLen < 0) return
        val secret = ByteArray(passLen)
        if (!readFully(input, secret)) return
        val ok = mode == Mode.AUTH_OK &&
            String(username, Charsets.UTF_8) == user &&
            String(secret, Charsets.UTF_8) == pass
        output.write(byteArrayOf(1, if (ok) 0 else 1))
        output.flush()
    }

    private fun readFully(input: InputStream, buf: ByteArray): Boolean {
        var offset = 0
        while (offset < buf.size) {
            val read = input.read(buf, offset, buf.size - offset)
            if (read < 0) return false
            offset += read
        }
        return true
    }

    @Test
    fun `authenticated socks listener is ready`() {
        withFakeSocks(Mode.AUTH_OK) { port ->
            assertTrue(SoarBridgeProbe.ready(port, "user", "pass", 500))
        }
    }

    @Test
    fun `wrong credentials are not ready`() {
        withFakeSocks(Mode.AUTH_REJECT) { port ->
            assertFalse(SoarBridgeProbe.ready(port, "user", "pass", 500))
        }
    }

    @Test
    fun `listener without authentication is rejected`() {
        withFakeSocks(Mode.NO_AUTH_ACCEPTED) { port ->
            assertFalse(SoarBridgeProbe.ready(port, "user", "pass", 500))
        }
    }

    @Test(expected = IOException::class)
    fun `closed port throws io exception`() {
        val port = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { it.localPort }
        SoarBridgeProbe.ready(port, "user", "pass", 200)
    }

    @Test
    fun `core error line maps like reference startup failure`() {
        assertEquals("Ошибка Soar: invalid configuration", SoarErrorMessages.coreError("invalid configuration"))
        assertEquals(
            "Ошибка Soar: server public key must be a base64 32-byte Ed25519 key",
            SoarErrorMessages.coreError("server public key must be a base64 32-byte Ed25519 key"),
        )
    }
}
