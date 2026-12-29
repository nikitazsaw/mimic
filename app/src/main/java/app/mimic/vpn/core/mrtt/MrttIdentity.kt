package app.mimic.vpn.core.mrtt

import android.content.Context
import java.io.File
import java.util.UUID

/** Стабильный device_id для ядра MRTT: один UUID на установку приложения. */
object MrttIdentity {

    fun deviceId(context: Context): String {
        val file = File(context.filesDir, "mrtt/device_id")
        val existing = runCatching { file.readText().trim() }.getOrNull()
        if (!existing.isNullOrBlank() && UUID.fromString(existing).toString() == existing) return existing
        val fresh = UUID.randomUUID().toString()
        runCatching {
            file.parentFile?.mkdirs()
            file.writeText(fresh)
        }
        return fresh
    }
}
