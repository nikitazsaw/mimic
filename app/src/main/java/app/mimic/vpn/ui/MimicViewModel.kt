package app.mimic.vpn.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.mimic.vpn.MimicApplication
import app.mimic.vpn.R
import app.mimic.vpn.core.data.AppSettings
import app.mimic.vpn.core.log.LogEntry
import app.mimic.vpn.core.log.LogLevel
import app.mimic.vpn.core.model.ConnectionState
import app.mimic.vpn.core.model.Profile
import app.mimic.vpn.core.model.Protocol
import app.mimic.vpn.core.vpn.MimicVpnService
import app.mimic.vpn.core.vpn.VpnStatus
import app.mimic.vpn.core.vpn.VpnStatusStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import java.util.UUID

data class MimicUiState(
    val connectionState: ConnectionState = ConnectionState.Disconnected,
    val connectedProtocol: Protocol? = null,
    val connectedAt: Long? = null,
    val errorMessage: String? = null,
    val selectedProtocol: Protocol = Protocol.DEFAULT,
    val profiles: List<Profile> = emptyList(),
    val activeProfileId: String? = null,
    val logs: List<LogEntry> = emptyList(),
    val settings: AppSettings = AppSettings(),
) {
    val activeProfile: Profile?
        get() = profiles.firstOrNull { it.id == activeProfileId }

    val displayProtocol: Protocol
        get() = when (connectionState) {
            ConnectionState.Connecting, ConnectionState.Connected -> connectedProtocol ?: selectedProtocol
            else -> selectedProtocol
        }
}

class MimicViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as MimicApplication
    private val container = app.container
    private val logs = container.logs
    private val profileStore = container.profiles
    private val settingsStore = container.settings

    private val selectedProtocol = MutableStateFlow(settingsStore.selectedProtocol())
    private val profiles = MutableStateFlow(profileStore.load())
    private val activeProfileId = MutableStateFlow(
        settingsStore.activeProfileId()?.takeIf { id -> profiles.value.any { it.id == id } },
    )
    private val settings = MutableStateFlow(settingsStore.loadSettings())

    private val coreState = combine(
        VpnStatusStore.status,
        selectedProtocol,
        profiles,
        activeProfileId,
        settings,
    ) { status, protocol, profileList, activeId, appSettings ->
        MimicUiState(
            connectionState = status.state,
            connectedProtocol = status.protocol,
            connectedAt = status.connectedAt,
            errorMessage = status.error,
            selectedProtocol = protocol,
            profiles = profileList,
            activeProfileId = activeId,
            settings = appSettings,
        )
    }

    val uiState: StateFlow<MimicUiState> = combine(coreState, logs.entries) { state, entries ->
        state.copy(logs = entries)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
        initialValue = initialState(),
    )

    fun connect() {
        val state = VpnStatusStore.status.value.state
        if (state == ConnectionState.Connecting || state == ConnectionState.Connected) return
        val protocol = selectedProtocol.value
        logs.log(TAG, "Запрошено подключение: ${app.getString(protocol.titleRes)}")
        MimicVpnService.start(app, protocol)
    }

    fun disconnect() {
        if (VpnStatusStore.status.value.state == ConnectionState.Disconnected) return
        logs.log(TAG, "Запрошено отключение")
        MimicVpnService.stop(app)
    }

    fun onVpnConsentDenied() {
        val message = app.getString(R.string.home_error_consent_denied)
        logs.log(TAG, message, LogLevel.WARN)
        VpnStatusStore.setError(message, selectedProtocol.value)
    }

    fun selectProtocol(protocol: Protocol) {
        if (selectedProtocol.value == protocol) return
        selectedProtocol.value = protocol
        settingsStore.setSelectedProtocol(protocol)
        logs.log(TAG, "Выбран протокол: ${app.getString(protocol.titleRes)}")
    }

    fun activateProfile(profileId: String) {
        val profile = profiles.value.firstOrNull { it.id == profileId } ?: return
        activeProfileId.value = profile.id
        settingsStore.setActiveProfileId(profile.id)
        if (selectedProtocol.value != profile.protocol) {
            selectedProtocol.value = profile.protocol
            settingsStore.setSelectedProtocol(profile.protocol)
        }
        logs.log(TAG, "Выбран профиль: ${profile.name} (${app.getString(profile.protocol.titleRes)})")
    }

    fun addProfile(name: String, protocol: Protocol, config: String) {
        val existing = profiles.value
        val cleanName = name.trim().ifBlank {
            app.getString(R.string.profile_default_name, existing.size + 1)
        }
        val profile = Profile(
            id = UUID.randomUUID().toString(),
            name = cleanName,
            protocol = protocol,
            config = config.trim(),
            createdAt = System.currentTimeMillis(),
        )
        val updated = existing + profile
        profiles.value = updated
        profileStore.save(updated)
        if (activeProfileId.value == null) {
            activeProfileId.value = profile.id
            settingsStore.setActiveProfileId(profile.id)
        }
        logs.log(TAG, "Добавлен профиль: ${profile.name} (${app.getString(protocol.titleRes)})")
    }

    fun deleteProfile(profileId: String) {
        val existing = profiles.value
        val profile = existing.firstOrNull { it.id == profileId } ?: return
        val updated = existing.filterNot { it.id == profileId }
        profiles.value = updated
        profileStore.save(updated)
        if (activeProfileId.value == profileId) {
            activeProfileId.value = null
            settingsStore.setActiveProfileId(null)
        }
        logs.log(TAG, "Удалён профиль: ${profile.name}")
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        val updated = transform(settings.value)
        if (updated == settings.value) return
        settings.value = updated
        settingsStore.saveSettings(updated)
        logs.log(TAG, "Настройки обновлены")
    }

    fun clearLogs() {
        logs.clear()
    }

    private fun initialState(): MimicUiState {
        val status = VpnStatusStore.status.value
        return MimicUiState(
            connectionState = status.state,
            connectedProtocol = status.protocol,
            connectedAt = status.connectedAt,
            errorMessage = status.error,
            selectedProtocol = selectedProtocol.value,
            profiles = profiles.value,
            activeProfileId = activeProfileId.value,
            logs = logs.entries.value,
            settings = settings.value,
        )
    }

    private companion object {
        const val TAG = "UI"
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
