package app.mimic.vpn.core.tots.max

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MaxTurnFileTest {

    @get:Rule
    val temp = TemporaryFolder()

    private fun exampleJson(nowAdjust: Long = 0L): String {
        val expires = 1893456000L + nowAdjust
        val entry = JSONObject()
            .put("conversation_id", "0f8fad5b-d9cb-469f-a165-70867728950e")
            .put("username", "$expires:session")
            .put("password", "example-secret")
            .put("urls", org.json.JSONArray(listOf("turn:turn.example.net:3478?transport=udp")))
            .put("stun", org.json.JSONArray(listOf("stun:stun.example.net:3478")))
            .put("expires_at", expires)
        return JSONObject()
            .put("group_id", "-80425095163241")
            .put("username", "$expires:session")
            .put("password", "example-secret")
            .put("urls", org.json.JSONArray(listOf("turn:turn.example.net:3478?transport=udp")))
            .put("stun", org.json.JSONArray(listOf("stun:stun.example.net:3478")))
            .put("expires_at", expires)
            .put("assignments", org.json.JSONArray(listOf(entry)))
            .toString()
    }

    @Test
    fun parsesFreshAssignments() {
        val now = 1700000000L
        val list = MaxTurnFileCodec.parseAssignments(exampleJson(), "-80425095163241", now)
        assertEquals(1, list.size)
        val item = list.first()
        assertEquals("1893456000:session", item.username)
        assertEquals("example-secret", item.password)
        assertEquals(listOf("turn:turn.example.net:3478?transport=udp"), item.urls)
        assertEquals(listOf("stun:stun.example.net:3478"), item.stun)
        assertEquals(1893456000L, item.expiresAt)
        assertEquals("0f8fad5b-d9cb-469f-a165-70867728950e", item.conversationId)
    }

    @Test
    fun rejectsGroupMismatchAndExpired() {
        val now = 1700000000L
        assertTrue(MaxTurnFileCodec.parseAssignments(exampleJson(), "-1", now).isEmpty())
        // expires_at = now + 61 → passed (must be > now + 60)
        val boundary = MaxTurnFileCodec.parseAssignments(exampleJson(nowAdjust = 0L), "-80425095163241", 1893456000L - 61L)
        assertEquals(1, boundary.size)
        val tooOld = MaxTurnFileCodec.parseAssignments(exampleJson(nowAdjust = 0L), "-80425095163241", 1893456000L - 60L)
        assertTrue(tooOld.isEmpty())
    }

    @Test
    fun filtersTcpTurnUrls() {
        assertTrue(MaxTurnFileCodec.isUdpTurnUrl("turn:host:3478?transport=udp"))
        assertTrue(MaxTurnFileCodec.isUdpTurnUrl("turn:host:3478"))
        assertFalse(MaxTurnFileCodec.isUdpTurnUrl("turn:host:3478?transport=tcp"))
        assertFalse(MaxTurnFileCodec.isUdpTurnUrl("turns:host:5349?transport=udp"))
        assertFalse(MaxTurnFileCodec.isUdpTurnUrl("stun:host:3478"))
        assertTrue(MaxTurnFileCodec.isStunUrl("stun:host:3478"))
        assertFalse(MaxTurnFileCodec.isStunUrl("turn:host:3478"))

        val now = 1700000000L
        val raw = exampleJson().replace(
            "turn:turn.example.net:3478?transport=udp",
            "turn:turn.example.net:3478?transport=tcp",
        )
        assertTrue(MaxTurnFileCodec.parseAssignments(raw, "-80425095163241", now).isEmpty())
    }

    @Test
    fun buildsRootAndAssignmentsArray() {
        val assignment = MaxTurnAssignment(
            conversationId = "conv",
            username = "2000000000:s",
            password = "p",
            urls = listOf("turn:a:3478?transport=udp"),
            stun = listOf("stun:a:3478"),
            expiresAt = 2000000000L,
        )
        val json = JSONObject(MaxTurnFileCodec.buildJson("-7", listOf(assignment)))
        assertEquals("-7", json.getString("group_id"))
        assertEquals("2000000000:s", json.getString("username"))
        assertEquals(1, json.getJSONArray("assignments").length())
        val first = json.getJSONArray("assignments").getJSONObject(0)
        assertEquals("conv", first.getString("conversation_id"))
        assertEquals(2000000000L, first.getLong("expires_at"))
    }

    @Test
    fun storeWritesAndReadsFresh() {
        val file = temp.newFolder("tots").resolve("max-turn.json")
        val now = 1700000000L
        val store = MaxTurnFileStore(file) { now }
        assertTrue(store.readFresh("-80425095163241").isEmpty())
        val assignment = MaxTurnAssignment(
            conversationId = null,
            username = "1893456000:session",
            password = "secret",
            urls = listOf("turn:turn.example.net:3478?transport=udp"),
            stun = emptyList(),
            expiresAt = 1893456000L,
        )
        store.write("-80425095163241", listOf(assignment))
        val fresh = store.readFresh("-80425095163241")
        assertEquals(1, fresh.size)
        assertEquals("secret", fresh.first().password)
        assertTrue(store.readFresh("-1").isEmpty())
        store.clear()
        assertFalse(file.exists())
    }
}
