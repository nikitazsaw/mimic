package app.mimic.vpn.core.rovs

import app.mimic.vpn.core.model.RovsProvider
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

@RunWith(Parameterized::class)
class RovsLinkParserTest(
    private val name: String,
    private val vector: JSONObject,
) {
    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun data(): List<Array<Any>> = loadLinkVectors("rovs")
            .map { arrayOf<Any>(it.getString("name"), it) }

        fun loadLinkVectors(group: String): List<JSONObject> {
            val stream = RovsLinkParserTest::class.java.classLoader!!
                .getResourceAsStream("link-test-vectors.json")
                ?: error("Ресурс link-test-vectors.json не найден")
            val root = JSONObject(stream.bufferedReader(Charsets.UTF_8).use { it.readText() })
            val array = root.getJSONArray(group)
            return (0 until array.length()).map { array.getJSONObject(it) }
        }
    }

    @Test
    fun vectorMatchesExpectation() {
        val link = vector.getString("link")
        val expectedValid = vector.getBoolean("valid")
        val result = RovsLinkParser.parse(link)
        if (!expectedValid) {
            assertTrue("$name: ожидалась ошибка разбора", result.isFailure)
            val message = result.exceptionOrNull()?.message
            assertFalse("$name: сообщение об ошибке должно быть на русском", message.isNullOrBlank())
            return
        }
        val parsed = result.getOrElse { throw AssertionError("$name: неожиданная ошибка: ${it.message}") }
        val expect = vector.getJSONObject("expect")
        assertEquals("$name: host", expect.getString("host"), parsed.host)
        assertEquals("$name: peerPort", expect.getInt("peerPort"), parsed.peerPort)
        assertEquals("$name: password", expect.getString("password"), parsed.password)
        val expectedProvider = if (expect.isNull("provider")) null else expect.getString("provider")
        assertEquals("$name: provider", expectedProvider, parsed.provider?.wire)
        val expectedHashes = expect.getJSONArray("hashes").let { array ->
            (0 until array.length()).map { array.getString(it) }
        }
        assertEquals("$name: hashes", expectedHashes, parsed.hashes)
        assertEquals("$name: vkAccessToken", expect.optString("vkAccessToken", ""), parsed.vkAccessToken)
        val expectedPower = if (expect.isNull("power")) null else expect.getInt("power")
        assertEquals("$name: power", expectedPower, parsed.power)
    }

    @Test
    fun linkConvertsToConfig() {
        val link = vector.getString("link")
        if (!vector.getBoolean("valid")) return
        val parsed = RovsLinkParser.parse(link).getOrThrow()
        val config = parsed.toConfig()
        assertEquals(parsed.host, config.host)
        assertEquals(parsed.peerPort, config.peerPort)
        assertEquals(parsed.password, config.password)
        val expectedProvider = parsed.provider ?: RovsProvider.VK_CALLS
        assertEquals(expectedProvider, config.provider)
        if (expectedProvider == RovsProvider.VK_WORKSPACE) {
            assertTrue(config.hashes.isEmpty())
            assertNotNull(config.password.takeIf { it.isNotBlank() })
        } else {
            assertEquals(parsed.hashes, config.hashes)
        }
        assertEquals(parsed.power ?: 10, config.workers)
    }
}
