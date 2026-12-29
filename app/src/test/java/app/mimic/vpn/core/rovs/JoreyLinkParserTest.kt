package app.mimic.vpn.core.rovs

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

@RunWith(Parameterized::class)
class JoreyLinkParserTest(
    private val name: String,
    private val vector: JSONObject,
) {
    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun data(): List<Array<Any>> = RovsLinkParserTest.loadLinkVectors("jorey")
            .map { arrayOf<Any>(it.getString("name"), it) }
    }

    @Test
    fun vectorMatchesExpectation() {
        val link = vector.getString("link")
        val expectedValid = vector.getBoolean("valid")
        val result = JoreyLinkParser.parse(link)
        if (!expectedValid) {
            assertTrue("$name: ожидалась ошибка разбора", result.isFailure)
            assertFalse(result.exceptionOrNull()?.message.isNullOrBlank())
            return
        }
        val parsed = result.getOrElse { throw AssertionError("$name: неожиданная ошибка: ${it.message}") }
        val expect = vector.getJSONObject("expect")
        assertEquals("$name: version", expect.getInt("version"), parsed.version)
        assertEquals("$name: wss", expect.getString("wss"), parsed.wss)
        assertEquals("$name: https", expect.getString("https"), parsed.https)
        assertEquals("$name: tlsName", expect.getString("tlsName"), parsed.tlsName)
        assertEquals("$name: seed", expect.getString("seed"), parsed.seed)
        val expectedClientId = if (expect.isNull("clientId")) null else expect.getString("clientId")
        assertEquals("$name: clientId", expectedClientId, parsed.clientId)
        assertEquals("$name: psk", expect.getString("psk"), parsed.psk)
    }
}
