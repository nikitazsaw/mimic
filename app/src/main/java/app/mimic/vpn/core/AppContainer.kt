package app.mimic.vpn.core

import android.content.Context
import app.mimic.vpn.core.data.AndroidKeystoreSecretCipher
import app.mimic.vpn.core.data.ProfileRepository
import app.mimic.vpn.core.data.RovsProfileStore
import app.mimic.vpn.core.data.SettingsStore
import app.mimic.vpn.core.log.LogRepository

class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val logs = LogRepository()
    val profiles = ProfileRepository(appContext.filesDir)
    val settings = SettingsStore(appContext)
    val rovsProfiles = RovsProfileStore(AndroidKeystoreSecretCipher())
}
