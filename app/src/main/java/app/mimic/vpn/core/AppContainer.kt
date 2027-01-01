package app.mimic.vpn.core

import android.content.Context
import app.mimic.vpn.core.captcha.CaptchaNotifier
import app.mimic.vpn.core.captcha.CaptchaUiHub
import app.mimic.vpn.core.data.AndroidKeystoreSecretCipher
import app.mimic.vpn.core.data.ProfileRepository
import app.mimic.vpn.core.data.RovsProfileStore
import app.mimic.vpn.core.data.SettingsStore
import app.mimic.vpn.core.jorey.JoreyProfileStore
import app.mimic.vpn.core.log.LogRepository
import app.mimic.vpn.core.tots.max.MaxBindingStore
import app.mimic.vpn.core.tots.max.MaxTurnBridge
import app.mimic.vpn.core.tots.max.MaxTurnFileStore
import app.mimic.vpn.core.tots.wb.WbSessionStore
import java.io.File

class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val logs = LogRepository()
    val profiles = ProfileRepository(appContext.filesDir)
    val settings = SettingsStore(appContext)
    val rovsProfiles = RovsProfileStore(AndroidKeystoreSecretCipher())
    val joreyProfiles = JoreyProfileStore(AndroidKeystoreSecretCipher())

    private val totsDir = File(appContext.filesDir, "tots")
    val totsWbSessions = WbSessionStore(File(totsDir, "wb-session.json"))
    val totsMaxBinding = MaxBindingStore(File(totsDir, "max-binding.json"))
    val totsMaxTurn = MaxTurnFileStore(File(totsDir, "max-turn.json"))
    val totsMaxBridge = MaxTurnBridge(appContext, totsMaxTurn, logs)

    val captchaUi = CaptchaUiHub()

    init {
        captchaUi.onPromptChanged = { prompt -> CaptchaNotifier.update(appContext, prompt) }
    }
}
