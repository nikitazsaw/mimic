package app.mimic.vpn.core.data

import android.content.Context
import androidx.core.content.edit
import app.mimic.vpn.core.model.Protocol

enum class ThemePref { SYSTEM, DARK, LIGHT }

data class AppSettings(
    val autoConnect: Boolean = false,
    val bootAutostart: Boolean = false,
    val autoReconnect: Boolean = true,
    val autoUpdateCheck: Boolean = true,
    val dnsLeak: Boolean = true,
    val allowLan: Boolean = false,
    val haptics: Boolean = true,
    val persistentNotif: Boolean = true,
    val sound: Boolean = false,
    val themePref: ThemePref = ThemePref.SYSTEM,
)

class SettingsStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun selectedProtocol(): Protocol =
        Protocol.fromId(prefs.getString(KEY_PROTOCOL, null)) ?: Protocol.DEFAULT

    fun setSelectedProtocol(protocol: Protocol) {
        prefs.edit { putString(KEY_PROTOCOL, protocol.id) }
    }

    fun defaultProtocol(): Protocol =
        Protocol.fromId(prefs.getString(KEY_DEFAULT_PROTOCOL, null)) ?: selectedProtocol()

    fun setDefaultProtocol(protocol: Protocol) {
        prefs.edit { putString(KEY_DEFAULT_PROTOCOL, protocol.id) }
    }

    fun lastUpdateCheckAt(): Long = prefs.getLong(KEY_UPDATE_LAST_CHECK, 0L)

    fun setLastUpdateCheckAt(time: Long) {
        prefs.edit { putLong(KEY_UPDATE_LAST_CHECK, time) }
    }

    fun activeProfileId(): String? = prefs.getString(KEY_ACTIVE_PROFILE, null)

    fun setActiveProfileId(id: String?) {
        prefs.edit {
            if (id == null) remove(KEY_ACTIVE_PROFILE) else putString(KEY_ACTIVE_PROFILE, id)
        }
    }

    fun loadSettings(): AppSettings = AppSettings(
        autoConnect = prefs.getBoolean(KEY_AUTO_CONNECT, false),
        bootAutostart = prefs.getBoolean(KEY_BOOT_AUTOSTART, false),
        autoReconnect = prefs.getBoolean(KEY_AUTO_RECONNECT, true),
        autoUpdateCheck = prefs.getBoolean(KEY_AUTO_UPDATE_CHECK, true),
        dnsLeak = prefs.getBoolean(KEY_DNS_LEAK, true),
        allowLan = prefs.getBoolean(KEY_ALLOW_LAN, false),
        haptics = prefs.getBoolean(KEY_HAPTICS, true),
        persistentNotif = prefs.getBoolean(KEY_PERSISTENT_NOTIF, true),
        sound = prefs.getBoolean(KEY_SOUND, false),
        themePref = runCatching {
            ThemePref.valueOf(prefs.getString(KEY_THEME_PREF, ThemePref.SYSTEM.name) ?: ThemePref.SYSTEM.name)
        }.getOrDefault(ThemePref.SYSTEM),
    )

    fun saveSettings(settings: AppSettings) {
        prefs.edit {
            putBoolean(KEY_AUTO_CONNECT, settings.autoConnect)
            putBoolean(KEY_BOOT_AUTOSTART, settings.bootAutostart)
            putBoolean(KEY_AUTO_RECONNECT, settings.autoReconnect)
            putBoolean(KEY_AUTO_UPDATE_CHECK, settings.autoUpdateCheck)
            putBoolean(KEY_DNS_LEAK, settings.dnsLeak)
            putBoolean(KEY_ALLOW_LAN, settings.allowLan)
            putBoolean(KEY_HAPTICS, settings.haptics)
            putBoolean(KEY_PERSISTENT_NOTIF, settings.persistentNotif)
            putBoolean(KEY_SOUND, settings.sound)
            putString(KEY_THEME_PREF, settings.themePref.name)
        }
    }

    private companion object {
        const val PREFS_NAME = "mimic_prefs"
        const val KEY_PROTOCOL = "selected_protocol"
        const val KEY_DEFAULT_PROTOCOL = "default_protocol"
        const val KEY_ACTIVE_PROFILE = "active_profile_id"
        const val KEY_AUTO_CONNECT = "auto_connect"
        const val KEY_BOOT_AUTOSTART = "boot_autostart"
        const val KEY_AUTO_RECONNECT = "auto_reconnect"
        const val KEY_AUTO_UPDATE_CHECK = "auto_update_check"
        const val KEY_UPDATE_LAST_CHECK = "update_last_check"
        const val KEY_DNS_LEAK = "dns_leak"
        const val KEY_ALLOW_LAN = "allow_lan"
        const val KEY_HAPTICS = "haptics"
        const val KEY_PERSISTENT_NOTIF = "persistent_notif"
        const val KEY_SOUND = "sound"
        const val KEY_THEME_PREF = "theme_pref"
    }
}
