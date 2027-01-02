package app.mimic.vpn.ui

import android.app.Application
import android.content.ClipboardManager
import android.content.Intent
import android.net.TrafficStats
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.mimic.vpn.BuildConfig
import app.mimic.vpn.MimicApplication
import app.mimic.vpn.R
import app.mimic.vpn.core.data.AppSettings
import app.mimic.vpn.core.data.BackupException
import app.mimic.vpn.core.data.ProfileBackup
import app.mimic.vpn.core.data.ThemePref
import app.mimic.vpn.core.log.LogEntry
import app.mimic.vpn.core.log.LogLevel
import app.mimic.vpn.core.model.ConnectionState
import app.mimic.vpn.core.model.Profile
import app.mimic.vpn.core.model.Protocol
import app.mimic.vpn.core.rovs.RovsErrorMessages
import app.mimic.vpn.core.tots.TotsErrorMessages
import app.mimic.vpn.core.tots.TotsLinkException
import app.mimic.vpn.core.tots.TotsLinkParser
import app.mimic.vpn.core.update.UpdateChecker
import app.mimic.vpn.core.update.UpdateInfo
import app.mimic.vpn.core.vpn.MimicVpnService
import app.mimic.vpn.core.vpn.TrafficMeter
import app.mimic.vpn.core.vpn.VpnStatusStore
import org.json.JSONObject
import app.mimic.vpn.ui.data.LinkParseResult
import app.mimic.vpn.ui.data.LinkParser
import app.mimic.vpn.ui.data.ParsedLink
import app.mimic.vpn.ui.data.ProfileConfig
import app.mimic.vpn.ui.data.ProfileDetails
import app.mimic.vpn.ui.data.RovsFormMapper
import app.mimic.vpn.ui.data.RovsFormState
import app.mimic.vpn.ui.data.TotsFormMapper
import app.mimic.vpn.ui.data.TotsFormState
import app.mimic.vpn.ui.data.VpnFormState
import app.mimic.vpn.ui.data.VpnFormMapper
import app.mimic.vpn.ui.model.HomeState
import app.mimic.vpn.ui.model.MimicDialog
import app.mimic.vpn.ui.model.ToastState
import app.mimic.vpn.ui.model.ui
import app.mimic.vpn.ui.util.formatLogTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

enum class AddTab { LINK, QR, MANUAL }
enum class AddField {
    NAME,
    HOST,
    PORT,
    SECRET,
    HASHES,
    TURN_PORT,
    WEBRTC_PORT,
    DEVICE_ID,
    MTU,
    TOTS_WB_CLIENT,
    TOTS_WB_SERVER,
    TOTS_MAX,
}
enum class LogFilter { ALL, INFO, WARN, ERROR }
enum class BusyKind { ADDING, SAVING }

sealed interface MimicEvent {
    data object NavigateToProfiles : MimicEvent
    data class OpenWbLogin(val profileId: String) : MimicEvent
    data class OpenMaxBind(val profileId: String) : MimicEvent
}

data class AddFormState(
    val sessionActive: Boolean = false,
    val editingId: String? = null,
    val tab: AddTab = AddTab.LINK,
    val link: String = "",
    val linkError: String? = null,
    val name: String = "",
    val protocol: Protocol = Protocol.DEFAULT,
    val host: String = "",
    val port: String = "",
    val secret: String = "",
    val showSecret: Boolean = false,
    val fieldErrors: Map<AddField, String> = emptyMap(),
    val rovs: RovsFormState = RovsFormState(),
    val vpn: VpnFormState = VpnFormState(),
    val tots: TotsFormState = TotsFormState(),
    val busy: Boolean = false,
    val busyKind: BusyKind? = null,
    val qrScanning: Boolean = false,
) {
    val editing: Boolean get() = editingId != null
}

data class TrafficSnapshot(
    val rx: Long = 0L,
    val tx: Long = 0L,
    val rxSpeed: Long = 0L,
    val txSpeed: Long = 0L,
    val pingMs: Int? = null,
)

data class UpdateUiState(
    val checking: Boolean = false,
    val available: UpdateInfo? = null,
    val upToDate: Boolean = false,
    val downloading: Boolean = false,
    val progress: Float? = null,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val readyApk: String? = null,
    val error: String? = null,
    val lastCheckedAt: Long = 0L,
)

data class MimicUiState(
    val connectionState: ConnectionState = ConnectionState.Disconnected,
    val connectedProtocol: Protocol? = null,
    val connectedAt: Long? = null,
    val errorMessage: String? = null,
    val profiles: List<Profile> = emptyList(),
    val activeProfileId: String? = null,
    val defaultProtocol: Protocol = Protocol.DEFAULT,
    val logs: List<LogEntry> = emptyList(),
    val settings: AppSettings = AppSettings(),
    val addForm: AddFormState = AddFormState(),
    val profileQuery: String = "",
    val sheetProfileId: String? = null,
    val dialog: MimicDialog? = null,
    val addProtocolSheetOpen: Boolean = false,
    val logFilter: LogFilter = LogFilter.ALL,
    val logAutoScroll: Boolean = true,
    val toast: ToastState? = null,
    val stats: TrafficSnapshot = TrafficSnapshot(),
    val totsWbSessionUserId: String? = null,
    val totsMaxGroupId: String? = null,
    val update: UpdateUiState = UpdateUiState(),
) {
    val activeProfile: Profile?
        get() = profiles.firstOrNull { it.id == activeProfileId } ?: profiles.firstOrNull()

    val homeState: HomeState
        get() = when {
            profiles.isEmpty() -> HomeState.EMPTY
            connectionState == ConnectionState.Connecting -> HomeState.CONNECTING
            connectionState == ConnectionState.Connected -> HomeState.CONNECTED
            connectionState == ConnectionState.Error -> HomeState.ERROR
            else -> HomeState.IDLE
        }

    val displayProtocol: Protocol
        get() = activeProfile?.protocol ?: defaultProtocol
}

class MimicViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as MimicApplication
    private val container = app.container
    private val logs = container.logs
    private val profileStore = container.profiles
    private val settingsStore = container.settings

    private val profiles = MutableStateFlow(profileStore.load())
    private val activeProfileId = MutableStateFlow(resolveInitialActive())
    private val defaultProtocol = MutableStateFlow(settingsStore.defaultProtocol())
    private val settings = MutableStateFlow(settingsStore.loadSettings())
    private val local = MutableStateFlow(LocalState())
    private val stats = MutableStateFlow(TrafficSnapshot())
    private val _events = MutableSharedFlow<MimicEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<MimicEvent> = _events.asSharedFlow()

    private var toastCounter = 0L
    private var addJob: Job? = null
    private var qrJob: Job? = null
    private var toastJob: Job? = null
    private var statsJob: Job? = null

    init {
        ensureActiveProfile()
        refreshTotsState()
        viewModelScope.launch {
            VpnStatusStore.status.collect { status ->
                if (status.state == ConnectionState.Connected) {
                    startStatsTicker()
                } else {
                    stopStatsTicker()
                }
            }
        }
        maybeAutoCheckUpdates()
    }

    private val coreState = combine(
        VpnStatusStore.status,
        profiles,
        activeProfileId,
        defaultProtocol,
        settings,
    ) { status, profileList, activeId, defaultProto, appSettings ->
        CoreState(status.state, status.protocol, status.connectedAt, status.error, profileList, activeId, defaultProto, appSettings)
    }

    private val localState = combine(local, logs.entries, stats) { l, entries, traffic ->
        LocalCombined(l, entries, traffic)
    }

    val uiState: StateFlow<MimicUiState> = combine(coreState, localState) { core, extra ->
        val l = extra.local
        MimicUiState(
            connectionState = core.connectionState,
            connectedProtocol = core.connectedProtocol,
            connectedAt = core.connectedAt,
            errorMessage = core.errorMessage,
            profiles = core.profiles,
            activeProfileId = core.activeProfileId,
            defaultProtocol = core.defaultProtocol,
            logs = extra.entries,
            settings = core.settings,
            addForm = l.addForm,
            profileQuery = l.profileQuery,
            sheetProfileId = l.sheetProfileId,
            dialog = l.dialog,
            addProtocolSheetOpen = l.addProtocolSheetOpen,
            logFilter = l.logFilter,
            logAutoScroll = l.logAutoScroll,
            toast = l.toast,
            stats = extra.stats,
            totsWbSessionUserId = l.totsWbUserId,
            totsMaxGroupId = l.totsMaxGroupId,
            update = l.update,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
        initialValue = initialState(),
    )

    fun connect() {
        val state = VpnStatusStore.status.value.state
        if (state == ConnectionState.Connecting || state == ConnectionState.Connected) return
        val profile = activeProfile() ?: return
        if (profile.protocol == Protocol.ROVS) {
            val error = rovsConnectError(profile)
            if (error != null) {
                logs.log("vpn", "Профиль RoVS не готов к подключению: $error", LogLevel.WARN)
                VpnStatusStore.setError(error, Protocol.ROVS)
                showToast(error)
                return
            }
        }
        logs.log(
            "vpn",
            app.getString(R.string.log_connect_requested, profile.name, label(profile.protocol)),
        )
        MimicVpnService.start(app, profile.protocol, profile.id)
    }

    private fun rovsConnectError(profile: Profile): String? {
        val config = runCatching { container.rovsProfiles.decode(profile.config) }.getOrElse { error ->
            return error.message?.takeIf { it.isNotBlank() } ?: RovsErrorMessages.PROFILE_CORRUPT
        }
        return config.validationError()
    }

    fun disconnect() {
        val state = VpnStatusStore.status.value.state
        if (state == ConnectionState.Disconnected) return
        val wasConnecting = state == ConnectionState.Connecting
        if (wasConnecting) {
            logs.log("vpn", app.getString(R.string.log_connect_cancelled), LogLevel.WARN)
        } else {
            logs.log("vpn", app.getString(R.string.log_disconnect_requested))
        }
        MimicVpnService.stop(app)
        showToast(
            app.getString(
                if (wasConnecting) R.string.toast_connection_cancelled else R.string.toast_connection_closed,
            ),
        )
    }

    fun onVpnConsentDenied() {
        val message = app.getString(R.string.home_error_consent_denied)
        logs.log("vpn", message, LogLevel.WARN)
        VpnStatusStore.setError(message, activeProfile()?.protocol ?: defaultProtocol.value)
    }

    fun refreshTotsState() {
        val wbUserId = container.totsWbSessions.loadOrNull()?.userId
        val maxGroupId = container.totsMaxBinding.groupId()
        updateLocal { it.copy(totsWbUserId = wbUserId, totsMaxGroupId = maxGroupId) }
    }

    fun openWbLogin(profileId: String) {
        dismissToast()
        viewModelScope.launch { _events.emit(MimicEvent.OpenWbLogin(profileId)) }
    }

    fun openMaxBinding(profileId: String) {
        dismissToast()
        viewModelScope.launch { _events.emit(MimicEvent.OpenMaxBind(profileId)) }
    }

    fun onWbSessionSaved(userId: String) {
        refreshTotsState()
        showToast(app.getString(R.string.tots_wb_toast_saved, userId))
    }

    fun onMaxBound(groupId: String) {
        refreshTotsState()
        showToast(app.getString(R.string.tots_max_toast_bound, groupId))
    }

    fun unbindMax() {
        container.totsMaxBinding.clear()
        container.totsMaxTurn.clear()
        container.totsMaxBridge.stop()
        refreshTotsState()
        showToast(app.getString(R.string.tots_max_toast_unbound))
    }

    fun wbClientUserIdFor(profileId: String?): String? {
        val profile = profileId?.let { id -> profiles.value.firstOrNull { it.id == id } } ?: activeProfile()
        val link = profile?.config?.let { TotsLinkParser.parseOrNull(it) } ?: return null
        return link.providerData.optJSONObject("wb-chat")?.optString("client_user_id")?.takeIf { it.isNotEmpty() }
    }

    fun chooseProtocol(protocol: Protocol, forDefault: Boolean) {
        if (forDefault) {
            defaultProtocol.value = protocol
            settingsStore.setDefaultProtocol(protocol)
            logs.log("store", app.getString(R.string.log_default_protocol_set, label(protocol)))
            showToast(app.getString(R.string.toast_default_protocol, label(protocol)))
            return
        }
        val profile = activeProfile() ?: return
        val changed = profile.protocol != protocol
        if (changed) {
            val updated = profiles.value.map { item ->
                if (item.id == profile.id) item.copy(protocol = protocol) else item
            }
            profiles.value = updated
            profileStore.save(updated)
            val connection = VpnStatusStore.status.value.state
            if (connection == ConnectionState.Connecting || connection == ConnectionState.Connected) {
                MimicVpnService.stop(app)
                logs.log(
                    "vpn",
                    app.getString(R.string.log_protocol_changed_warn, label(protocol)),
                    LogLevel.WARN,
                )
            }
            logs.log(
                "store",
                app.getString(
                    R.string.log_profile_protocol_set,
                    profile.name,
                    label(protocol),
                    app.getString(protocol.ui().descRes).lowercase(Locale.getDefault()),
                ),
            )
        }
        showToast(app.getString(R.string.toast_protocol_changed, label(protocol)))
    }

    fun activateProfile(profileId: String) {
        val profile = profiles.value.firstOrNull { it.id == profileId } ?: return
        if (activeProfile()?.id == profileId) return
        activeProfileId.value = profileId
        settingsStore.setActiveProfileId(profileId)
        val connection = VpnStatusStore.status.value.state
        if (connection != ConnectionState.Disconnected) {
            MimicVpnService.stop(app)
            logs.log("vpn", app.getString(R.string.log_active_profile_changed_warn), LogLevel.WARN)
        }
        logs.log(
            "store",
            app.getString(R.string.log_active_profile_set, profile.name, label(profile.protocol)),
        )
        showToast(app.getString(R.string.toast_active_profile, profile.name))
    }

    fun openAddForm(editId: String?) {
        val existing = local.value.addForm
        if (existing.sessionActive && existing.editingId == editId) return
        addJob?.cancel()
        qrJob?.cancel()
        val profile = editId?.let { id -> profiles.value.firstOrNull { it.id == id } }
        if (profile != null) {
            val details = details(profile)
            val rovsConfig = if (profile.protocol == Protocol.ROVS) {
                runCatching { container.rovsProfiles.decode(profile.config) }.getOrNull()
            } else {
                null
            }
            val seed = if (profile.protocol != Protocol.ROVS) {
                VpnFormMapper.fromStoredConfig(profile.config, profile.protocol)
            } else {
                null
            }
            val totsSeed = if (TotsFormMapper.supports(profile.protocol)) {
                TotsFormMapper.fromStoredConfig(profile.config, profile.protocol)
            } else {
                null
            }
            val maxBound = container.totsMaxBinding.groupId() != null
            updateLocal {
                it.copy(
                    addForm = AddFormState(
                        sessionActive = true,
                        editingId = profile.id,
                        tab = AddTab.MANUAL,
                        name = profile.name,
                        protocol = profile.protocol,
                        host = rovsConfig?.host
                            ?: totsSeed?.host?.takeIf { it.isNotBlank() }
                            ?: seed?.host?.takeIf { it.isNotBlank() }
                            ?: details.host,
                        port = rovsConfig?.peerPort?.toString()
                            ?: totsSeed?.port?.takeIf { it.isNotBlank() }
                            ?: seed?.port?.takeIf { it.isNotBlank() }
                            ?: details.port,
                        secret = rovsConfig?.password ?: totsSeed?.secret
                            ?: seed?.secret ?: details.secret,
                        rovs = rovsConfig?.let(RovsFormMapper::fromConfig) ?: RovsFormState(),
                        vpn = seed?.vpn ?: if (VpnFormMapper.supportsForm(profile.protocol)) {
                            VpnFormMapper.fromConfig(JSONObject(), profile.protocol)
                        } else {
                            VpnFormState()
                        },
                        tots = totsSeed?.state
                            ?: if (TotsFormMapper.supports(profile.protocol)) {
                                TotsFormMapper.defaultState(profile.protocol, maxBound)
                            } else {
                                TotsFormState()
                            },
                    ),
                    addProtocolSheetOpen = false,
                )
            }
        } else {
            val defaultProto = defaultProtocol.value
            val maxBound = container.totsMaxBinding.groupId() != null
            updateLocal {
                it.copy(
                    addForm = AddFormState(
                        sessionActive = true,
                        editingId = null,
                        tab = AddTab.LINK,
                        protocol = defaultProto,
                        port = when {
                            defaultProto == Protocol.ROVS -> RovsFormMapper.DEFAULT_PORT.toString()
                            TotsFormMapper.supports(defaultProto) ->
                                TotsFormMapper.DEFAULT_TURN_PORT.toString()
                            else -> ""
                        },
                        vpn = VpnFormMapper.fromConfig(JSONObject(), defaultProto),
                        tots = if (TotsFormMapper.supports(defaultProto)) {
                            TotsFormMapper.defaultState(defaultProto, maxBound)
                        } else {
                            TotsFormState()
                        },
                    ),
                    addProtocolSheetOpen = false,
                )
            }
        }
    }

    fun cancelAdd() {
        addJob?.cancel()
        addJob = null
        qrJob?.cancel()
        qrJob = null
        updateLocal { it.copy(addForm = AddFormState(), addProtocolSheetOpen = false) }
    }

    fun setAddTab(tab: AddTab) {
        val form = local.value.addForm
        if (form.busy || form.qrScanning) return
        updateLocal {
            it.copy(
                addForm = it.addForm.copy(
                    tab = tab,
                    linkError = null,
                    fieldErrors = emptyMap(),
                ),
            )
        }
    }

    fun setAddName(value: String) {
        updateLocal {
            it.copy(addForm = it.addForm.copy(name = value, fieldErrors = it.addForm.fieldErrors - AddField.NAME))
        }
    }

    fun setAddHost(value: String) {
        updateLocal {
            it.copy(addForm = it.addForm.copy(host = value, fieldErrors = it.addForm.fieldErrors - AddField.HOST))
        }
    }

    fun setAddPort(value: String) {
        val digits = value.filter { it.isDigit() }.take(5)
        updateLocal {
            it.copy(addForm = it.addForm.copy(port = digits, fieldErrors = it.addForm.fieldErrors - AddField.PORT))
        }
    }

    fun setAddSecret(value: String) {
        updateLocal {
            it.copy(
                addForm = it.addForm.copy(
                    secret = value,
                    fieldErrors = it.addForm.fieldErrors - AddField.SECRET,
                ),
            )
        }
    }

    fun toggleAddSecretVisible() {
        updateLocal { it.copy(addForm = it.addForm.copy(showSecret = !it.addForm.showSecret)) }
    }

    fun updateRovsForm(transform: (RovsFormState) -> RovsFormState) {
        val form = local.value.addForm
        if (form.busy) return
        updateLocal {
            it.copy(
                addForm = it.addForm.copy(
                    rovs = transform(it.addForm.rovs),
                    fieldErrors = it.addForm.fieldErrors -
                        AddField.HASHES - AddField.TURN_PORT - AddField.SECRET - AddField.HOST - AddField.PORT,
                ),
            )
        }
    }

    fun updateVpnForm(transform: (VpnFormState) -> VpnFormState) {
        val form = local.value.addForm
        if (form.busy) return
        updateLocal {
            it.copy(
                addForm = it.addForm.copy(
                    vpn = transform(it.addForm.vpn),
                    fieldErrors = it.addForm.fieldErrors - AddField.SECRET - AddField.HOST - AddField.PORT,
                ),
            )
        }
    }

    fun updateTotsForm(transform: (TotsFormState) -> TotsFormState) {
        val form = local.value.addForm
        if (form.busy) return
        updateLocal {
            it.copy(
                addForm = it.addForm.copy(
                    tots = transform(it.addForm.tots),
                    fieldErrors = it.addForm.fieldErrors -
                        AddField.WEBRTC_PORT - AddField.DEVICE_ID - AddField.MTU -
                        AddField.TOTS_WB_CLIENT - AddField.TOTS_WB_SERVER - AddField.TOTS_MAX,
                ),
            )
        }
    }

    fun pickAddProtocol(protocol: Protocol) {
        if (protocol == Protocol.JOREY) {
            updateLocal { it.copy(addProtocolSheetOpen = false) }
            showToast(app.getString(R.string.add_protocol_jorey_link_only))
            return
        }
        updateLocal {
            val form = it.addForm
            val rovsPort = RovsFormMapper.DEFAULT_PORT.toString()
            val totsProtocol = TotsFormMapper.supports(protocol)
            val port = when {
                protocol == Protocol.ROVS && (form.port.isBlank() || form.port == "443") -> rovsPort
                totsProtocol && (form.port.isBlank() || form.port == "443") ->
                    TotsFormMapper.DEFAULT_TURN_PORT.toString()
                else -> form.port
            }
            val maxBound = container.totsMaxBinding.groupId() != null
            it.copy(
                addForm = form.copy(
                    protocol = protocol,
                    port = port,
                    vpn = VpnFormMapper.fromConfig(JSONObject(), protocol),
                    tots = if (totsProtocol) {
                        TotsFormMapper.defaultState(protocol, maxBound)
                    } else {
                        TotsFormState()
                    },
                    fieldErrors = emptyMap(),
                ),
                addProtocolSheetOpen = false,
            )
        }
    }

    fun openAddProtocolSheet() {
        dismissToast()
        updateLocal { it.copy(addProtocolSheetOpen = true) }
    }

    fun closeAddProtocolSheet() {
        updateLocal { it.copy(addProtocolSheetOpen = false) }
    }

    fun onLinkChange(newValue: String) {
        val form = local.value.addForm
        if (form.busy || !form.sessionActive) return
        val old = form.link
        if (newValue == old) return
        updateLocal { it.copy(addForm = it.addForm.copy(link = newValue, linkError = null)) }
        if (newValue.isBlank()) return
        // При ручном наборе профиль не сохраняется автоматически: пользователь
        // нажимает «Добавить профиль», когда ссылка введена целиком.
        when (val result = LinkParser.parseDetailed(newValue)) {
            is LinkParseResult.Valid -> Unit
            is LinkParseResult.Invalid -> {
                val inserted = newValue.length - old.length
                if (inserted >= 2) {
                    updateLocal {
                        it.copy(
                            addForm = it.addForm.copy(
                                linkError = result.message ?: app.getString(R.string.add_link_error),
                            ),
                        )
                    }
                }
            }
        }
    }

    fun pasteLinkFromClipboard(switchToLink: Boolean = false) {
        val form = local.value.addForm
        if (form.busy || !form.sessionActive) return
        if (switchToLink) {
            qrJob?.cancel()
            updateLocal {
                it.copy(
                    addForm = it.addForm.copy(
                        tab = AddTab.LINK,
                        qrScanning = false,
                        linkError = null,
                        fieldErrors = emptyMap(),
                    ),
                )
            }
        }
        val text = readClipboard()
        if (text.isNullOrBlank()) {
            showToast(app.getString(R.string.toast_clipboard_empty))
            return
        }
        updateLocal { it.copy(addForm = it.addForm.copy(link = text, linkError = null)) }
        when (val result = LinkParser.parseDetailed(text)) {
            is LinkParseResult.Valid -> {
                if (canAutoAddLink(result.parsed)) {
                    addLinkProfile(text, result.parsed)
                } else {
                    updateLocal {
                        it.copy(
                            addForm = it.addForm.copy(
                                linkError = app.getString(R.string.add_link_error_incomplete),
                            ),
                        )
                    }
                }
            }

            is LinkParseResult.Invalid -> updateLocal {
                it.copy(
                    addForm = it.addForm.copy(
                        linkError = result.message ?: app.getString(R.string.add_link_error),
                    ),
                )
            }
        }
    }

    private fun canAutoAddLink(parsed: ParsedLink): Boolean {
        val host = parsed.host.trim()
        return parsed.port.isNotEmpty() ||
            host.contains('.') ||
            host.startsWith("[") ||
            host.isEmpty()
    }

    fun submitLink() {
        val form = local.value.addForm
        if (form.busy || !form.sessionActive) return
        val result = LinkParser.parseDetailed(form.link)
        if (result !is LinkParseResult.Valid) {
            val message = (result as? LinkParseResult.Invalid)?.message
                ?: app.getString(R.string.add_link_error)
            updateLocal {
                it.copy(addForm = it.addForm.copy(linkError = message))
            }
            return
        }
        updateLocal {
            it.copy(
                addForm = it.addForm.copy(
                    linkError = null,
                    busy = true,
                    busyKind = BusyKind.ADDING,
                ),
            )
        }
        addJob?.cancel()
        addJob = viewModelScope.launch {
            delay(ADD_DELAY_MS)
            addLinkProfile(form.link, result.parsed)
        }
    }

    fun submitManual() {
        val form = local.value.addForm
        if (form.busy || !form.sessionActive) return
        val errors = mutableMapOf<AddField, String>()
        if (form.name.trim().isEmpty()) {
            errors[AddField.NAME] = app.getString(R.string.add_err_name)
        }
        if (form.protocol == Protocol.ROVS) {
            // Профиль из ссылки с VK-токеном (auto_js) хранит токен, а не хеши:
            // при редактировании передаём его, чтобы пустые хеши не блокировали сохранение.
            val base = form.editingId?.let { id ->
                profiles.value.firstOrNull { it.id == id && it.protocol == Protocol.ROVS }
                    ?.let { stored -> runCatching { container.rovsProfiles.decode(stored.config) }.getOrNull() }
            }
            errors.putAll(RovsFormMapper.validate(form.host, form.port, form.secret, form.rovs, base))
        } else if (TotsFormMapper.supports(form.protocol)) {
            errors.putAll(
                TotsFormMapper.validate(
                    protocol = form.protocol,
                    host = form.host,
                    port = form.port,
                    password = form.secret,
                    state = form.tots,
                    maxGroupId = container.totsMaxBinding.groupId(),
                ),
            )
        } else if (form.protocol == Protocol.SOAR) {
            val domain = form.host.trim()
            if (domain.isEmpty()) {
                errors[AddField.HOST] = app.getString(R.string.add_vpn_soar_domain_error)
            }
            val pubkey = form.vpn.pubkey.trim()
            if (pubkey.isEmpty()) {
                errors[AddField.SECRET] = app.getString(R.string.add_vpn_soar_pubkey_error)
            }
        } else if (VpnFormMapper.supportsForm(form.protocol)) {
            val host = form.host.trim()
            if (host.isEmpty()) {
                errors[AddField.HOST] = app.getString(R.string.add_err_host_empty)
            } else if (host.any { it.isWhitespace() }) {
                errors[AddField.HOST] = app.getString(R.string.add_err_host_spaces)
            }
            val portNumber = form.port.trim().toIntOrNull()
            if (portNumber == null || portNumber !in 1..65535) {
                errors[AddField.PORT] = app.getString(R.string.add_err_port_range)
            }
            if (form.secret.isEmpty()) {
                errors[AddField.SECRET] = app.getString(R.string.add_vpn_password_error)
            }
        } else {
            val host = form.host.trim()
            if (host.isEmpty()) {
                errors[AddField.HOST] = app.getString(R.string.add_err_host_empty)
            } else if (host.any { it.isWhitespace() }) {
                errors[AddField.HOST] = app.getString(R.string.add_err_host_spaces)
            }
            val portText = form.port.trim()
            val portNumber = portText.toIntOrNull()
            if (portText.isEmpty()) {
                errors[AddField.PORT] = app.getString(R.string.add_err_port_empty)
            } else if (portNumber == null || portNumber !in 1..65535) {
                errors[AddField.PORT] = app.getString(R.string.add_err_port_range)
            }
        }
        if (errors.isNotEmpty()) {
            updateLocal { it.copy(addForm = it.addForm.copy(fieldErrors = errors)) }
            return
        }
        val editing = form.editingId != null
        updateLocal {
            it.copy(
                addForm = it.addForm.copy(
                    busy = true,
                    busyKind = if (editing) BusyKind.SAVING else BusyKind.ADDING,
                    fieldErrors = emptyMap(),
                ),
            )
        }
        addJob?.cancel()
        addJob = viewModelScope.launch {
            delay(ADD_DELAY_MS)
            finishManual(form)
        }
    }

    fun simulateQrScan() {
        val form = local.value.addForm
        if (form.busy || form.qrScanning || !form.sessionActive) return
        updateLocal { it.copy(addForm = it.addForm.copy(qrScanning = true)) }
        qrJob?.cancel()
        qrJob = viewModelScope.launch {
            delay(QR_DELAY_MS)
            val name = app.getString(R.string.profile_qr_name)
            val profile = Profile(
                id = UUID.randomUUID().toString(),
                name = name,
                protocol = Protocol.ROVS,
                config = ProfileConfig.encode(
                    host = app.getString(R.string.profile_qr_host),
                    port = app.getString(R.string.profile_qr_port),
                    note = app.getString(R.string.profile_qr_note),
                ),
                createdAt = System.currentTimeMillis(),
            )
            addProfileInternal(profile, app.getString(R.string.toast_profile_added, name))
        }
    }

    fun setProfileQuery(value: String) {
        updateLocal { it.copy(profileQuery = value) }
    }

    fun clearProfileQuery() {
        updateLocal { it.copy(profileQuery = "") }
    }

    fun openProfileSheet(profileId: String) {
        dismissToast()
        updateLocal { it.copy(sheetProfileId = profileId) }
    }

    fun closeProfileSheet() {
        updateLocal { it.copy(sheetProfileId = null) }
    }

    fun openDeleteDialog(profileId: String) {
        dismissToast()
        updateLocal { it.copy(sheetProfileId = null, dialog = MimicDialog.DeleteProfile(profileId)) }
    }

    fun openResetDialog() {
        dismissToast()
        updateLocal { it.copy(dialog = MimicDialog.ResetSettings) }
    }

    fun closeDialog() {
        updateLocal { it.copy(dialog = null) }
    }

    fun confirmDelete() {
        val dialog = local.value.dialog as? MimicDialog.DeleteProfile ?: return
        updateLocal { it.copy(dialog = null) }
        val existing = profiles.value
        val removed = existing.firstOrNull { it.id == dialog.profileId } ?: return
        val updated = existing.filterNot { it.id == removed.id }
        profiles.value = updated
        profileStore.save(updated)
        val wasActive = activeProfileId.value == removed.id
        if (wasActive) {
            val newActive = updated.firstOrNull()?.id
            activeProfileId.value = newActive
            settingsStore.setActiveProfileId(newActive)
        }
        if (wasActive || updated.isEmpty()) {
            val connection = VpnStatusStore.status.value.state
            if (connection != ConnectionState.Disconnected) {
                MimicVpnService.stop(app)
            }
        }
        logs.log("store", app.getString(R.string.log_profile_deleted, removed.name), LogLevel.WARN)
        showToast(app.getString(R.string.toast_profile_deleted))
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        val updated = transform(settings.value)
        if (updated == settings.value) return
        settings.value = updated
        settingsStore.saveSettings(updated)
    }

    fun exportBackup(uri: Uri, password: String) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val all = profiles.value
                    val json = ProfileBackup.export(all, container.rovsProfiles, password)
                    val stream = app.contentResolver.openOutputStream(uri, "wt")
                        ?: throw BackupException(app.getString(R.string.backup_error_write))
                    stream.use { it.write(json.toByteArray(Charsets.UTF_8)) }
                    all.size
                }
            }
            result.onSuccess { count ->
                logs.log("store", app.getString(R.string.log_backup_exported, count))
                showToast(app.getString(R.string.toast_backup_exported, count))
            }.onFailure { error ->
                val message = error.message?.takeIf { it.isNotBlank() }
                    ?: app.getString(R.string.backup_error_write)
                logs.log("store", "Не удалось экспортировать резервную копию: $message", LogLevel.WARN)
                showToast(app.getString(R.string.toast_backup_failed, message))
            }
        }
    }

    fun importBackup(uri: Uri, password: String) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val text = app.contentResolver.openInputStream(uri)
                        ?.use { it.readBytes().toString(Charsets.UTF_8) }
                        ?: throw BackupException(app.getString(R.string.backup_error_read))
                    ProfileBackup.import(text, container.rovsProfiles, password)
                }
            }
            result.onSuccess { imported -> applyImportedProfiles(imported) }
                .onFailure { error ->
                    val message = error.message?.takeIf { it.isNotBlank() }
                        ?: app.getString(R.string.backup_error_read)
                    logs.log("store", "Не удалось импортировать резервную копию: $message", LogLevel.WARN)
                    showToast(app.getString(R.string.toast_backup_failed, message))
                }
        }
    }

    private fun applyImportedProfiles(imported: List<Profile>) {
        if (imported.isEmpty()) {
            showToast(app.getString(R.string.toast_backup_empty))
            return
        }
        val existing = profiles.value
        val importedById = imported.associateBy { it.id }
        val merged = existing.map { importedById[it.id] ?: it } +
            imported.filter { item -> existing.none { it.id == item.id } }
        profiles.value = merged
        profileStore.save(merged)
        ensureActiveProfile()
        val connection = VpnStatusStore.status.value.state
        if (connection == ConnectionState.Connecting || connection == ConnectionState.Connected) {
            MimicVpnService.stop(app)
        }
        logs.log("store", app.getString(R.string.log_backup_imported, imported.size))
        showToast(app.getString(R.string.toast_backup_imported, imported.size))
    }

    fun checkForUpdates(manual: Boolean = true) {
        val current = local.value.update
        if (current.checking || current.downloading) return
        if (!manual && !settings.value.autoUpdateCheck) return
        updateLocal { it.copy(update = it.update.copy(checking = true, error = null)) }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { UpdateChecker.fetchLatest() } }
            val now = System.currentTimeMillis()
            result.onSuccess { info ->
                // Время последней проверки фиксируем только при успехе: после сетевой
                // ошибки автопроверка повторится при следующем запуске, а не через 6 часов.
                settingsStore.setLastUpdateCheckAt(now)
                val newer = UpdateChecker.isNewer(info.version, BuildConfig.VERSION_NAME)
                updateLocal {
                    it.copy(
                        update = it.update.copy(
                            checking = false,
                            available = if (newer) info else null,
                            upToDate = !newer,
                            readyApk = if (newer && it.update.available?.version == info.version) {
                                it.update.readyApk
                            } else {
                                null
                            },
                            error = null,
                            lastCheckedAt = now,
                        ),
                    )
                }
                logs.log(
                    "update",
                    if (newer) {
                        app.getString(R.string.log_update_available, info.tagName)
                    } else {
                        app.getString(R.string.log_update_up_to_date, BuildConfig.VERSION_NAME)
                    },
                )
                if (manual) {
                    showToast(
                        if (newer) {
                            app.getString(R.string.toast_update_available, info.tagName)
                        } else {
                            app.getString(R.string.toast_update_up_to_date)
                        },
                    )
                }
            }.onFailure { error ->
                val message = error.message?.takeIf { it.isNotBlank() }
                    ?: app.getString(R.string.update_error_generic)
                updateLocal {
                    it.copy(update = it.update.copy(checking = false, error = message))
                }
                logs.log("update", "Не удалось проверить обновления: $message", LogLevel.WARN)
                if (manual) showToast(app.getString(R.string.toast_update_check_failed, message))
            }
        }
    }

    fun downloadAndInstallUpdate() {
        val update = local.value.update
        val info = update.available ?: return
        if (update.downloading) return
        val ready = update.readyApk?.let(::File)?.takeIf { it.isFile && it.length() > 0L }
        if (ready != null) {
            installApk(ready)
            return
        }
        updateLocal {
            it.copy(
                update = it.update.copy(
                    downloading = true,
                    progress = 0f,
                    downloadedBytes = 0L,
                    totalBytes = info.apk.size,
                    error = null,
                    readyApk = null,
                ),
            )
        }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val dir = File(app.cacheDir, "updates").apply { mkdirs() }
                    val target = File(dir, "mimic-${info.version}.apk")
                    var lastPostedAt = 0L
                    UpdateChecker.downloadApk(info.apk, target) { downloaded, total ->
                        val now = System.currentTimeMillis()
                        if (now - lastPostedAt >= PROGRESS_UPDATE_MS || (total > 0 && downloaded >= total)) {
                            lastPostedAt = now
                            val fraction = if (total > 0) {
                                (downloaded.toFloat() / total).coerceIn(0f, 1f)
                            } else {
                                null
                            }
                            local.update {
                                it.copy(
                                    update = it.update.copy(
                                        progress = fraction,
                                        downloadedBytes = downloaded,
                                        totalBytes = total,
                                    ),
                                )
                            }
                        }
                    }
                    target
                }
            }
            result.onSuccess { apk ->
                updateLocal {
                    it.copy(
                        update = it.update.copy(
                            downloading = false,
                            progress = 1f,
                            downloadedBytes = apk.length(),
                            totalBytes = apk.length(),
                            readyApk = apk.absolutePath,
                            error = null,
                        ),
                    )
                }
                logs.log("update", app.getString(R.string.log_update_downloaded, apk.name))
                installApk(apk)
            }.onFailure { error ->
                val message = error.message?.takeIf { it.isNotBlank() }
                    ?: app.getString(R.string.update_error_download)
                updateLocal {
                    it.copy(
                        update = it.update.copy(
                            downloading = false,
                            progress = null,
                            error = message,
                        ),
                    )
                }
                logs.log("update", "Не удалось скачать обновление: $message", LogLevel.WARN)
                showToast(app.getString(R.string.toast_update_download_failed, message))
            }
        }
    }

    private fun installApk(apk: File) {
        if (!app.packageManager.canRequestPackageInstalls()) {
            showToast(app.getString(R.string.toast_update_install_permission))
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${app.packageName}"),
            ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
            runCatching { app.startActivity(intent) }
            return
        }
        val uri = runCatching {
            FileProvider.getUriForFile(app, "${app.packageName}.updates", apk)
        }.getOrElse { error ->
            logs.log("update", "Не удалось получить URI установщика: ${error.message}", LogLevel.WARN)
            showToast(app.getString(R.string.toast_update_install_failed))
            return
        }
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { app.startActivity(intent) }.onFailure { error ->
            logs.log("update", "Не удалось открыть установщик: ${error.message}", LogLevel.WARN)
            showToast(app.getString(R.string.toast_update_install_failed))
        }
    }

    private fun maybeAutoCheckUpdates() {
        val now = System.currentTimeMillis()
        val last = settingsStore.lastUpdateCheckAt()
        if (now - last >= UpdateChecker.CHECK_INTERVAL_MS) {
            checkForUpdates(manual = false)
        }
    }

    fun confirmResetSettings() {
        updateLocal { it.copy(dialog = null) }
        val defaults = AppSettings()
        settings.value = defaults
        settingsStore.saveSettings(defaults)
        defaultProtocol.value = Protocol.DEFAULT
        settingsStore.setDefaultProtocol(Protocol.DEFAULT)
        logs.log("app", app.getString(R.string.settings_reset_log))
        showToast(app.getString(R.string.toast_settings_reset))
    }

    fun setLogFilter(filter: LogFilter) {
        updateLocal { it.copy(logFilter = filter) }
    }

    fun toggleLogAutoScroll() {
        updateLocal { it.copy(logAutoScroll = !it.logAutoScroll) }
    }

    fun exportLogs() {
        val entries = logs.entries.value
        val date = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val fileName = "mimic-log-$date.txt"
        val text = entries.joinToString("\n") { entry ->
            "${formatLogTime(entry.timestamp)} ${entry.level.name} ${entry.tag} ${entry.message}"
        }
        runCatching {
            val dir = File(app.filesDir, "logs").apply { mkdirs() }
            val file = File(dir, fileName)
            file.writeText(text, Charsets.UTF_8)
        }
        logs.log("app", app.getString(R.string.logs_exported_log, fileName))
        showToast(app.getString(R.string.toast_log_exported, fileName))
        shareLogs(text)
    }

    /** Открывает системное меню «Поделиться» с текстом журнала: файл в приватной папке приложения не отправить. */
    private fun shareLogs(text: String) {
        if (text.isBlank()) return
        runCatching {
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "Mimic log")
                putExtra(Intent.EXTRA_TEXT, text)
            }
            val chooser = Intent.createChooser(send, app.getString(R.string.logs_share_title))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            app.startActivity(chooser)
        }.onFailure { error ->
            logs.log("app", "Не удалось открыть меню «Поделиться»: ${error.message}", LogLevel.WARN)
        }
    }

    private fun addLinkProfile(raw: String, parsed: ParsedLink) {
        val protocol = parsed.protocol
        val name = parsed.name ?: app.getString(R.string.profile_import_name, label(protocol))
        val storedConfig = if (protocol == Protocol.ROVS) {
            val link = parsed.rovs
            if (link == null) {
                updateLocal {
                    it.copy(addForm = it.addForm.copy(linkError = app.getString(R.string.add_err_rovs_link)))
                }
                return
            }
            val encoded = runCatching { container.rovsProfiles.encode(link.toConfig()) }
            val config = encoded.getOrNull()
            if (config == null) {
                logs.log(
                    "store",
                    "Не удалось сохранить профиль RoVS: ${encoded.exceptionOrNull()?.message}",
                    LogLevel.WARN,
                )
                resetAddBusy()
                showToast(app.getString(R.string.add_err_rovs_save))
                return
            }
            config
        } else if (TotsFormMapper.supports(protocol)) {
            val config = canonicalTotsLink(raw)
            if (config == null) {
                val message = runCatching { TotsLinkParser.parse(raw) }
                    .exceptionOrNull()?.message
                    ?: app.getString(R.string.add_link_error)
                updateLocal {
                    it.copy(addForm = it.addForm.copy(linkError = message))
                }
                resetAddBusy()
                return
            }
            config
        } else {
            raw.trim()
        }
        val profile = Profile(
            id = UUID.randomUUID().toString(),
            name = name,
            protocol = protocol,
            config = storedConfig,
            createdAt = System.currentTimeMillis(),
        )
        addProfileInternal(profile, app.getString(R.string.toast_profile_added, name))
    }

    private fun canonicalTotsLink(raw: String): String? = try {
        TotsLinkParser.parse(raw).encodeUri()
    } catch (e: TotsLinkException) {
        null
    }

    private fun finishManual(form: AddFormState) {
        val name = form.name.trim()
        val editingId = form.editingId
        if (editingId != null) {
            val existing = profiles.value.firstOrNull { it.id == editingId }
            if (existing != null) {
                val updatedConfig = buildConfigForForm(form, existing) ?: return
                val updatedProfile = existing.copy(
                    name = name,
                    protocol = form.protocol,
                    config = updatedConfig,
                )
                val updated = profiles.value.map { if (it.id == editingId) updatedProfile else it }
                profiles.value = updated
                profileStore.save(updated)
                logs.log("store", app.getString(R.string.log_profile_changed, name, label(form.protocol)))
                updateLocal { it.copy(addForm = AddFormState(), addProtocolSheetOpen = false) }
                showToast(app.getString(R.string.toast_profile_saved))
                _events.tryEmit(MimicEvent.NavigateToProfiles)
                return
            }
        }
        val storedConfig = buildConfigForForm(form, existing = null) ?: return
        val profile = Profile(
            id = UUID.randomUUID().toString(),
            name = name,
            protocol = form.protocol,
            config = storedConfig,
            createdAt = System.currentTimeMillis(),
        )
        addProfileInternal(profile, app.getString(R.string.toast_profile_added, name))
    }

    /**
     * Собирает Profile.config из формы: для RoVS — шифрованный JSON RovsConfig,
     * для ToTS — каноническая ссылка `tots://`, для остальных протоколов —
     * JSON ui.data.ProfileConfig. При ошибке показывает сообщение и возвращает null.
     */
    private fun buildConfigForForm(form: AddFormState, existing: Profile?): String? {
        val host = form.host.trim()
        val port = form.port.trim()
        if (form.protocol == Protocol.ROVS) {
            val base = if (existing?.protocol == Protocol.ROVS) {
                runCatching { container.rovsProfiles.decode(existing.config) }.getOrNull()
            } else {
                null
            }
            val config = RovsFormMapper.toConfig(host, port, form.secret, form.rovs, base)
            val encoded = runCatching { container.rovsProfiles.encode(config) }
            val stored = encoded.getOrNull()
            if (stored == null) {
                logs.log(
                    "store",
                    "Не удалось сохранить профиль RoVS: ${encoded.exceptionOrNull()?.message}",
                    LogLevel.WARN,
                )
                resetAddBusy()
                showToast(app.getString(R.string.add_err_rovs_save))
                return null
            }
            return stored
        }
        val sameProtocol = existing != null && existing.protocol == form.protocol
        if (TotsFormMapper.supports(form.protocol)) {
            val base = if (sameProtocol) existing?.config?.let { TotsLinkParser.parseOrNull(it) } else null
            return try {
                TotsFormMapper.buildLink(
                    protocol = form.protocol,
                    host = host,
                    turnPort = port,
                    password = form.secret,
                    state = form.tots,
                    base = base,
                )
            } catch (e: TotsLinkException) {
                logs.log(
                    "store",
                    "Не удалось собрать ссылку ToTS: ${e.message}",
                    LogLevel.WARN,
                )
                resetAddBusy()
                showToast(e.message ?: TotsErrorMessages.LINK_SCHEME)
                return null
            }
        }
        val oldDetails = existing?.let(::details)
        val secret = form.secret.ifBlank { oldDetails?.secret.orEmpty() }
        val note = if (secret.isNotBlank()) app.getString(R.string.profile_note_has_password) else ""
        if (VpnFormMapper.supportsForm(form.protocol)) {
            return VpnFormMapper.buildConfig(
                protocol = form.protocol,
                name = form.name,
                host = host,
                port = port,
                secret = secret,
                vpn = form.vpn,
                existingConfig = if (sameProtocol) existing?.config else null,
                note = note,
            ).toString()
        }
        if (sameProtocol && form.protocol in PRESERVED_CONFIG_PROTOCOLS) {
            existing?.config?.takeIf { it.isNotBlank() }?.let { return it }
        }
        return ProfileConfig.encode(host, port, note, secret)
    }

    private fun resetAddBusy() {
        updateLocal {
            it.copy(addForm = it.addForm.copy(busy = false, busyKind = null))
        }
    }

    private fun addProfileInternal(profile: Profile, toastText: String) {
        addJob?.cancel()
        addJob = null
        qrJob?.cancel()
        qrJob = null
        val existing = profiles.value
        val updated = listOf(profile) + existing
        profiles.value = updated
        profileStore.save(updated)
        if (existing.isEmpty() || activeProfileId.value == null) {
            activeProfileId.value = profile.id
            settingsStore.setActiveProfileId(profile.id)
        }
        val connection = VpnStatusStore.status.value.state
        if (connection == ConnectionState.Connecting || connection == ConnectionState.Connected) {
            MimicVpnService.stop(app)
        }
        logs.log(
            "store",
            app.getString(R.string.log_profile_added, profile.name, label(profile.protocol)),
        )
        updateLocal { it.copy(addForm = AddFormState(), addProtocolSheetOpen = false) }
        showToast(toastText)
        _events.tryEmit(MimicEvent.NavigateToProfiles)
    }

    private fun resolveInitialActive(): String? {
        val list = profiles.value
        if (list.isEmpty()) return null
        val stored = settingsStore.activeProfileId()
        return if (stored != null && list.any { it.id == stored }) stored else list.first().id
    }

    private fun ensureActiveProfile() {
        val list = profiles.value
        val current = activeProfileId.value
        if (list.isEmpty()) {
            if (current != null) {
                activeProfileId.value = null
                settingsStore.setActiveProfileId(null)
            }
            return
        }
        if (current == null || list.none { it.id == current }) {
            val first = list.first().id
            activeProfileId.value = first
            settingsStore.setActiveProfileId(first)
        }
    }

    private fun activeProfile(): Profile? =
        profiles.value.firstOrNull { it.id == activeProfileId.value } ?: profiles.value.firstOrNull()

    private fun details(profile: Profile): ProfileDetails =
        ProfileConfig.decode(
            profile,
            linkNote = app.getString(R.string.profile_link_note),
            linkHostFallback = app.getString(R.string.profile_link_note),
        )

    private fun label(protocol: Protocol): String = app.getString(protocol.titleRes)

    private fun updateLocal(transform: (LocalState) -> LocalState) {
        local.value = transform(local.value)
    }

    private fun showToast(text: String) {
        toastCounter += 1
        val toast = ToastState(toastCounter, text)
        updateLocal { it.copy(toast = toast) }
        toastJob?.cancel()
        toastJob = viewModelScope.launch {
            delay(TOAST_MS)
            updateLocal { if (it.toast?.id == toast.id) it.copy(toast = null) else it }
        }
    }

    private fun dismissToast() {
        toastJob?.cancel()
        updateLocal { it.copy(toast = null) }
    }

    private fun readClipboard(): String? {
        val manager = app.getSystemService(ClipboardManager::class.java) ?: return null
        val clip = manager.primaryClip ?: return null
        if (clip.itemCount == 0) return null
        return runCatching { clip.getItemAt(0).coerceToText(app).toString() }.getOrNull()
    }

    /**
     * Тикер «Принято/Отдано» на главной. Если протокол публикует счётчики
     * в [VpnStatusStore] (SOCKS-мост hev для WDTT/CSQTT/Soar/qWDTT, RoVS, ToTS),
     * показываем их; иначе (qWDTT raw, MRTT, Jorey) — общесистемный TrafficStats.
     */
    private fun startStatsTicker() {
        if (statsJob?.isActive == true) return
        val baseRx = safeTraffic { TrafficStats.getTotalRxBytes() }
        val baseTx = safeTraffic { TrafficStats.getTotalTxBytes() }
        stats.value = TrafficSnapshot()
        statsJob = viewModelScope.launch {
            val meter = TrafficMeter()
            var vpnSource = false
            while (isActive) {
                delay(1_000L)
                val now = SystemClock.elapsedRealtime()
                val traffic = VpnStatusStore.status.value.traffic
                if (traffic != null) {
                    if (!vpnSource) {
                        meter.reset()
                        vpnSource = true
                    }
                    val rate = meter.sample(traffic.bytesDown, traffic.bytesUp, now)
                    stats.value = TrafficSnapshot(
                        rx = rate.rx,
                        tx = rate.tx,
                        rxSpeed = rate.rxSpeed,
                        txSpeed = rate.txSpeed,
                        pingMs = null,
                    )
                    continue
                }
                if (vpnSource) {
                    meter.reset()
                    vpnSource = false
                }
                val totalRx = safeTraffic { TrafficStats.getTotalRxBytes() }
                val totalTx = safeTraffic { TrafficStats.getTotalTxBytes() }
                if (totalRx < 0L || totalTx < 0L || baseRx < 0L || baseTx < 0L) continue
                val rate = meter.sample(
                    rx = (totalRx - baseRx).coerceAtLeast(0L),
                    tx = (totalTx - baseTx).coerceAtLeast(0L),
                    nowMs = now,
                )
                stats.value = TrafficSnapshot(
                    rx = rate.rx,
                    tx = rate.tx,
                    rxSpeed = rate.rxSpeed,
                    txSpeed = rate.txSpeed,
                    pingMs = null,
                )
            }
        }
    }

    private fun stopStatsTicker() {
        statsJob?.cancel()
        statsJob = null
        stats.value = TrafficSnapshot()
    }

    private inline fun safeTraffic(block: () -> Long): Long =
        runCatching(block).getOrDefault(-1L)

    private fun initialState(): MimicUiState {
        val status = VpnStatusStore.status.value
        val l = local.value
        return MimicUiState(
            connectionState = status.state,
            connectedProtocol = status.protocol,
            connectedAt = status.connectedAt,
            errorMessage = status.error,
            profiles = profiles.value,
            activeProfileId = activeProfileId.value,
            defaultProtocol = defaultProtocol.value,
            logs = logs.entries.value,
            settings = settings.value,
            addForm = l.addForm,
            profileQuery = l.profileQuery,
            sheetProfileId = l.sheetProfileId,
            dialog = l.dialog,
            addProtocolSheetOpen = l.addProtocolSheetOpen,
            logFilter = l.logFilter,
            logAutoScroll = l.logAutoScroll,
            toast = l.toast,
            stats = stats.value,
            update = l.update,
        )
    }

    private data class CoreState(
        val connectionState: ConnectionState,
        val connectedProtocol: Protocol?,
        val connectedAt: Long?,
        val errorMessage: String?,
        val profiles: List<Profile>,
        val activeProfileId: String?,
        val defaultProtocol: Protocol,
        val settings: AppSettings,
    )

    private data class LocalState(
        val addForm: AddFormState = AddFormState(),
        val profileQuery: String = "",
        val sheetProfileId: String? = null,
        val dialog: MimicDialog? = null,
        val addProtocolSheetOpen: Boolean = false,
        val logFilter: LogFilter = LogFilter.ALL,
        val logAutoScroll: Boolean = true,
        val toast: ToastState? = null,
        val totsWbUserId: String? = null,
        val totsMaxGroupId: String? = null,
        val update: UpdateUiState = UpdateUiState(),
    )

    private data class LocalCombined(
        val local: LocalState,
        val entries: List<LogEntry>,
        val stats: TrafficSnapshot,
    )

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
        const val TOAST_MS = 2_600L
        const val ADD_DELAY_MS = 750L
        const val QR_DELAY_MS = 950L
        const val PROGRESS_UPDATE_MS = 120L
        val PRESERVED_CONFIG_PROTOCOLS = setOf(Protocol.JOREY)
    }
}
