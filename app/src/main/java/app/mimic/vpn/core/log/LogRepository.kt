package app.mimic.vpn.core.log

import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class LogRepository(private val capacity: Int = DEFAULT_CAPACITY) {

    private val lock = Any()
    private val buffer = ArrayDeque<LogEntry>()
    private var nextId = 1L
    private val _entries = MutableStateFlow<List<LogEntry>>(emptyList())
    val entries: StateFlow<List<LogEntry>> = _entries.asStateFlow()

    fun log(tag: String, message: String, level: LogLevel = LogLevel.INFO) {
        val entry: LogEntry
        val snapshot: List<LogEntry>
        synchronized(lock) {
            entry = LogEntry(
                id = nextId++,
                timestamp = System.currentTimeMillis(),
                level = level,
                tag = tag,
                message = message,
            )
            buffer.addLast(entry)
            while (buffer.size > capacity) {
                buffer.removeFirst()
            }
            snapshot = buffer.toList()
        }
        when (level) {
            LogLevel.DEBUG -> Log.d("Mimic/$tag", message)
            LogLevel.INFO -> Log.i("Mimic/$tag", message)
            LogLevel.WARN -> Log.w("Mimic/$tag", message)
            LogLevel.ERROR -> Log.e("Mimic/$tag", message)
        }
        _entries.value = snapshot
    }

    fun clear() {
        synchronized(lock) { buffer.clear() }
        _entries.value = emptyList()
    }

    companion object {
        const val DEFAULT_CAPACITY = 500
    }
}
