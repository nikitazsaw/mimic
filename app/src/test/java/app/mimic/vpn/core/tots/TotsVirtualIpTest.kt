package app.mimic.vpn.core.tots

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class TotsVirtualIpTest {

    @Test
    fun matchesPinnedVectors() {
        val stream = TotsVirtualIpTest::class.java.classLoader!!
            .getResourceAsStream("tots-test-vectors.json")
            ?: error("Ресурс tots-test-vectors.json не найден")
        val root = JSONObject(stream.bufferedReader(Charsets.UTF_8).use { it.readText() })
        val vectors = root.getJSONObject("virtual_ipv4").getJSONArray("vectors")
        for (index in 0 until vectors.length()) {
            val vector = vectors.getJSONObject(index)
            assertEquals(
                vector.getString("virtual_ipv4"),
                TotsVirtualIp.fromDeviceId(vector.getString("device_id")),
            )
        }
    }

    @Test(expected = TotsLinkException::class)
    fun rejectsInvalidUuid() {
        TotsVirtualIp.fromDeviceId("not-a-uuid")
    }
}
