package app.mimic.vpn.core.wdtt

import android.content.Context
import android.os.Build
import java.util.Locale
import java.util.TimeZone

/** device-info JSON для WDTT Plus (референс buildDeviceInfoJson). */
object WdttDeviceInfo {

    fun build(context: Context): String {
        val locale = Locale.getDefault()
        val name = listOf(Build.MANUFACTURER, Build.MODEL).joinToString(" ").trim()
            .ifBlank { "Android device" }
        return org.json.JSONObject()
            .put("name", name)
            .put("manufacturer", Build.MANUFACTURER.orEmpty())
            .put("brand", Build.BRAND.orEmpty())
            .put("model", Build.MODEL.orEmpty())
            .put("android_version", Build.VERSION.RELEASE.orEmpty())
            .put("sdk", Build.VERSION.SDK_INT)
            .put("abi", Build.SUPPORTED_ABIS?.firstOrNull().orEmpty())
            .put("app_version", "Mimic")
            .put("locale", locale.toLanguageTag())
            .put("time_zone", TimeZone.getDefault().id)
            .toString()
    }
}
