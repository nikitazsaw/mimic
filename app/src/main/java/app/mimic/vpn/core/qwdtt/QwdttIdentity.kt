package app.mimic.vpn.core.qwdtt

import android.content.Context
import java.io.File
import java.util.UUID

/** Стабильный device_id для ядра qWDTT: один UUID на установку приложения. */
object QwdttIdentity {

    fun deviceId(context: Context): String {
        val file = File(context.filesDir, "qwdtt/device_id")
        val existing = runCatching { file.readText().trim() }.getOrNull()
        if (!existing.isNullOrBlank() && runCatching { UUID.fromString(existing) }.isSuccess) return existing
        val fresh = UUID.randomUUID().toString()
        runCatching {
            file.parentFile?.mkdirs()
            file.writeText(fresh)
        }
        return fresh
    }
}
