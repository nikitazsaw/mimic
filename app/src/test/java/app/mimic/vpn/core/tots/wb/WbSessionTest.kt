package app.mimic.vpn.core.tots.wb

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WbSessionTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun parsesValidSession() {
        val json = JSONObject()
            .put("version", 1)
            .put("user_id", "wb-client-0001")
            .put("access_token", "example.jwt.token")
            .put("validation_key", "optional-validation-key")
            .toString()
        val session = WbSession.parse(json)
        assertEquals("wb-client-0001", session.userId)
        assertEquals("example.jwt.token", session.accessToken)
        assertEquals("optional-validation-key", session.validationKey)
        // Round-trip keeps fields.
        val again = WbSession.parse(session.toJson())
        assertEquals(session, again)
    }

    @Test
    fun validationKeyIsOptional() {
        val session = WbSession.parse("""{"version":1,"user_id":"u-1","access_token":"tok"}""")
        assertNull(session.validationKey)
    }

    @Test
    fun rejectsInvalidSessions() {
        val cases = listOf(
            """{"version":2,"user_id":"u","access_token":"tok"}""",
            """{"version":1,"user_id":"","access_token":"tok"}""",
            """{"version":1,"user_id":"..","access_token":"tok"}""",
            """{"version":1,"user_id":"u","access_token":""}""",
            """{"version":1,"user_id":"u","access_token":"has space"}""",
            """{"version":1,"user_id":"u","access_token":"tok","validation_key":""}""",
            "not json",
        )
        for (raw in cases) {
            try {
                WbSession.parse(raw)
                fail("Ожидалась ошибка для: $raw")
            } catch (_: WbSessionException) {
            }
        }
        val big = "x".repeat(WbSession.MAX_BYTES + 1)
        try {
            WbSession.parse(big)
            fail("Ожидалась ошибка размера")
        } catch (_: WbSessionException) {
        }
    }

    @Test
    fun storeValidatesAccountAndWritesAtomically() {
        val file = temp.newFolder("tots").resolve("wb-session.json")
        val store = WbSessionStore(file)
        assertNull(store.loadOrNull())
        try {
            store.requireFor("client-1")
            fail("Ожидалась ошибка отсутствия сессии")
        } catch (_: WbSessionException) {
        }

        store.save(WbSession("client-1", "tok", "key"))
        assertTrue(file.isFile)
        val loaded = store.requireFor("client-1")
        assertEquals("tok", loaded.accessToken)
        try {
            store.requireFor("other-account")
            fail("Ожидалась ошибка чужого аккаунта")
        } catch (e: WbSessionException) {
            assertTrue(e.message!!.contains("другого аккаунта"))
        }
        store.clear()
        assertNull(store.loadOrNull())
    }
}
