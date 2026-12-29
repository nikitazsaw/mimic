package app.mimic.vpn.core.wdtt

import android.util.Base64

/** Кодирование START_CONFIG для stdin `libwdttplus.so` (base64 url-safe). */
object WdttStartConfig {
    fun encode(payload: String): String =
        Base64.encodeToString(payload.toByteArray(Charsets.UTF_8),
            Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
}
