package app.mimic.vpn

import android.app.Application
import app.mimic.vpn.core.AppContainer
import app.mimic.vpn.core.log.LogLevel
import app.mimic.vpn.core.vpn.MimicVpnService
import app.mimic.vpn.core.vpn.StaleCoreCleaner

class MimicApplication : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        MimicVpnService.createNotificationChannel(this)
        StaleCoreCleaner.killStaleCores(this)
        container.logs.log(TAG, "Приложение запущено")
    }

    private companion object {
        const val TAG = "App"
    }
}
