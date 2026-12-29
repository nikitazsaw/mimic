package app.mimic.vpn

import android.app.Application
import app.mimic.vpn.core.AppContainer
import app.mimic.vpn.core.log.LogLevel
import app.mimic.vpn.core.vpn.MimicVpnService

class MimicApplication : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        MimicVpnService.createNotificationChannel(this)
        container.logs.log(TAG, "Приложение запущено")
    }

    private companion object {
        const val TAG = "App"
    }
}
