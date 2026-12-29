package app.mimic.vpn.core.system

import android.app.PendingIntent
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast
import app.mimic.vpn.MainActivity
import app.mimic.vpn.MimicApplication
import app.mimic.vpn.R
import app.mimic.vpn.core.model.ConnectionState
import app.mimic.vpn.core.vpn.MimicVpnService
import app.mimic.vpn.core.vpn.VpnStatusStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Плитка быстрых настроек: показывает состояние VPN и по нажатию подключает
 * или отключает активный профиль. Если профиля нет или не выдано разрешение
 * VPN — открывает Mimic (системный диалог согласия) и подсказывает, что делать.
 */
class MimicTileService : TileService() {

    private var scope: CoroutineScope? = null
    private var collectJob: Job? = null

    override fun onStartListening() {
        super.onStartListening()
        collectJob?.cancel()
        val newScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        scope = newScope
        collectJob = newScope.launch {
            VpnStatusStore.status.collect { updateTile() }
        }
        updateTile()
    }

    override fun onStopListening() {
        collectJob?.cancel()
        collectJob = null
        scope?.cancel()
        scope = null
        super.onStopListening()
    }

    override fun onClick() {
        super.onClick()
        when (VpnStatusStore.status.value.state) {
            ConnectionState.Connecting, ConnectionState.Connected -> {
                MimicVpnService.stop(this)
                updateTile()
            }

            else -> startActiveProfile()
        }
    }

    private fun startActiveProfile() {
        val app = application as? MimicApplication ?: return
        val container = app.container
        val profiles = container.profiles.load()
        val storedActive = container.settings.activeProfileId()
        val profile = profiles.firstOrNull { it.id == storedActive } ?: profiles.firstOrNull()
        if (profile == null) {
            toast(getString(R.string.tile_toast_no_profile))
            openApp()
            return
        }
        val consent = VpnService.prepare(this)
        if (consent != null) {
            toast(getString(R.string.tile_toast_consent_required))
            collapseToActivity(consent)
            return
        }
        container.logs.log(TAG, "Подключение из плитки: «${profile.name}»")
        MimicVpnService.start(this, profile.protocol, profile.id)
        updateTile()
    }

    private fun updateTile() {
        val tile = qsTile ?: return
        val status = VpnStatusStore.status.value
        tile.label = getString(R.string.tile_label)
        tile.state = when (status.state) {
            ConnectionState.Connecting, ConnectionState.Connected -> Tile.STATE_ACTIVE
            else -> Tile.STATE_INACTIVE
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = getString(
                when (status.state) {
                    ConnectionState.Connecting -> R.string.tile_subtitle_connecting
                    ConnectionState.Connected -> R.string.tile_subtitle_connected
                    else -> R.string.tile_subtitle_idle
                },
            )
        }
        tile.updateTile()
    }

    private fun collapseToActivity(intent: Intent) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pending = PendingIntent.getActivity(
                this,
                0,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            startActivityAndCollapse(pending)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    private fun openApp() {
        collapseToActivity(
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
        )
    }

    private fun toast(text: String) {
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
    }

    private companion object {
        const val TAG = "Tile"
    }
}
