package app.mimic.vpn.core.tots.max

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MaxBindingStoreTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun savesLoadsAndClearsBinding() {
        val file = temp.newFolder("tots").resolve("max-binding.json")
        val store = MaxBindingStore(file)
        assertNull(store.load())

        store.save(MaxBinding(groupUrl = "https://web.max.ru/-80425095163241", groupId = "-80425095163241"))
        val loaded = store.load()!!
        assertEquals("-80425095163241", loaded.groupId)
        assertEquals("https://web.max.ru/-80425095163241", loaded.groupUrl)
        assertEquals("-80425095163241", store.groupId())

        store.clear()
        assertNull(store.groupId())
    }

    @Test
    fun toleratesUrlOnlyAndRejectsGarbage() {
        val file = temp.newFolder("tots2").resolve("max-binding.json")
        val store = MaxBindingStore(file)
        file.writeText("""{"group_url":"https://web.max.ru/-77/"}""")
        assertEquals("-77", store.groupId())
        file.writeText("""{"group_id":"nope"}""")
        assertNull(store.groupId())
    }
}
