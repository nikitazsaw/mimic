package app.mimic.vpn.core.data

import android.content.Context
import androidx.core.content.edit
import app.mimic.vpn.core.model.Protocol

data class AppSettings(
    val autoConnect: Boolean = false,
    val killSwitch: Boolean = false,
    val verboseLogs: Boolean = false,
)

class SettingsStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun selectedProtocol(): Protocol =
        Protocol.fromId(prefs.getString(KEY_PROTOCOL, null)) ?: Protocol.DEFAULT

    fun setSelectedProtocol(protocol: Protocol) {
        prefs.edit { putString(KEY_PROTOCOL, protocol.id) }
    }

    fun activeProfileId(): String? = prefs.getString(KEY_ACTIVE_PROFILE, null)

    fun setActiveProfileId(id: String?) {
        prefs.edit {
            if (id == null) remove(KEY_ACTIVE_PROFILE) else putString(KEY_ACTIVE_PROFILE, id)
        }
    }

    fun loadSettings(): AppSettings = AppSettings(
        autoConnect = prefs.getBoolean(KEY_AUTO_CONNECT, false),
        killSwitch = prefs.getBoolean(KEY_KILL_SWITCH, false),
        verboseLogs = prefs.getBoolean(KEY_VERBOSE_LOGS, false),
    )

    fun saveSettings(settings: AppSettings) {
        prefs.edit {
            putBoolean(KEY_AUTO_CONNECT, settings.autoConnect)
            putBoolean(KEY_KILL_SWITCH, settings.killSwitch)
            putBoolean(KEY_VERBOSE_LOGS, settings.verboseLogs)
        }
    }

    private companion object {
        const val PREFS_NAME = "mimic_prefs"
        const val KEY_PROTOCOL = "selected_protocol"
        const val KEY_ACTIVE_PROFILE = "active_profile_id"
        const val KEY_AUTO_CONNECT = "auto_connect"
        const val KEY_KILL_SWITCH = "kill_switch"
        const val KEY_VERBOSE_LOGS = "verbose_logs"
    }
}
