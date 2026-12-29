package app.mimic.vpn.core.system

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.VpnService
import app.mimic.vpn.MimicApplication
import app.mimic.vpn.core.log.LogLevel
import app.mimic.vpn.core.vpn.MimicVpnService

/**
 * Автозапуск после перезагрузки: если в настройках включён «Автозапуск при
 * загрузке» и системе уже выдано разрешение VPN, поднимает активный профиль.
 * Без разрешения VPN система не даёт запустить туннель — тихо пропускаем.
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val app = context.applicationContext as? MimicApplication ?: return
        val container = app.container
        if (!container.settings.loadSettings().bootAutostart) return
        val profiles = container.profiles.load()
        val storedActive = container.settings.activeProfileId()
        val profile = profiles.firstOrNull { it.id == storedActive } ?: profiles.firstOrNull()
        if (profile == null) {
            container.logs.log(TAG, "Автозапуск: нет профилей", LogLevel.WARN)
            return
        }
        if (VpnService.prepare(context) != null) {
            container.logs.log(TAG, "Автозапуск: нет разрешения VPN", LogLevel.WARN)
            return
        }
        container.logs.log(TAG, "Автозапуск: подключение профиля «${profile.name}»")
        MimicVpnService.start(context, profile.protocol, profile.id)
    }

    private companion object {
        const val TAG = "Boot"
    }
}
