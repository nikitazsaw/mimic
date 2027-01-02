package app.mimic.vpn.ui

import android.app.Activity
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.Uri
import android.net.VpnService
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import app.mimic.vpn.MimicApplication
import app.mimic.vpn.R
import app.mimic.vpn.core.data.ThemePref
import app.mimic.vpn.core.model.ConnectionState
import app.mimic.vpn.core.model.Profile
import app.mimic.vpn.core.model.Protocol
import app.mimic.vpn.ui.components.MimicDialogOverlay
import app.mimic.vpn.ui.components.MimicIcons
import app.mimic.vpn.ui.components.MimicIconButton
import app.mimic.vpn.ui.components.MimicSheetOverlay
import app.mimic.vpn.ui.components.MimicTabBar
import app.mimic.vpn.ui.components.MimicToastHost
import app.mimic.vpn.ui.components.ProtocolBadge
import app.mimic.vpn.ui.components.SheetActionItem
import app.mimic.vpn.ui.components.mimicBackground
import app.mimic.vpn.ui.components.rememberPressScale
import app.mimic.vpn.ui.components.rememberProfileDetails
import app.mimic.vpn.ui.model.MimicDialog
import app.mimic.vpn.ui.model.tintColor
import app.mimic.vpn.ui.model.ui
import app.mimic.vpn.ui.navigation.MimicDestination
import app.mimic.vpn.ui.screens.AddProfileScreen
import app.mimic.vpn.ui.screens.CaptchaPromptOverlay
import app.mimic.vpn.ui.screens.HomeScreen
import app.mimic.vpn.ui.screens.LogsScreen
import app.mimic.vpn.ui.screens.MaxBindingScreen
import app.mimic.vpn.ui.screens.ProfilesScreen
import app.mimic.vpn.ui.screens.ProtocolPickerScreen
import app.mimic.vpn.ui.screens.SettingsScreen
import app.mimic.vpn.ui.screens.WbChatLoginScreen
import app.mimic.vpn.ui.theme.MimicText
import app.mimic.vpn.ui.theme.MimicTheme
import app.mimic.vpn.ui.theme.mimicColors
import kotlinx.coroutines.delay

private const val ROUTE_PROTOCOL = "protocol?mode={mode}"
private const val ROUTE_ADD = "add?editId={editId}"
private const val ROUTE_TOTS_WB = "tots-wb/{profileId}"
private const val ROUTE_TOTS_MAX = "tots-max/{profileId}"
private const val MODE_ACTIVE = "active"
private const val MODE_DEFAULT = "default"

private val tabRoutes = MimicDestination.entries.map { it.route }.toSet()

private var autoConnectHandled = false

@Composable
fun MimicRoot(viewModel: MimicViewModel) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val darkTheme = when (uiState.settings.themePref) {
        ThemePref.SYSTEM -> isSystemInDarkTheme()
        ThemePref.DARK -> true
        ThemePref.LIGHT -> false
    }
    MimicTheme(darkTheme = darkTheme) {
        MimicRootContent(viewModel = viewModel, uiState = uiState)
    }
}

@Composable
private fun MimicRootContent(
    viewModel: MimicViewModel,
    uiState: MimicUiState,
) {
    val c = mimicColors()
    val context = LocalContext.current
    val container = (context.applicationContext as MimicApplication).container
    val captchaPrompt by container.captchaUi.prompt.collectAsStateWithLifecycle()
    val vpnConsentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) viewModel.connect()
    }
    LaunchedEffect(Unit) {
        if (autoConnectHandled) return@LaunchedEffect
        autoConnectHandled = true
        if (!uiState.settings.autoConnect) return@LaunchedEffect
        if (uiState.profiles.isEmpty()) return@LaunchedEffect
        if (uiState.connectionState != ConnectionState.Disconnected) return@LaunchedEffect
        val consent = runCatching { VpnService.prepare(context) }.getOrNull()
        if (consent != null) vpnConsentLauncher.launch(consent) else viewModel.connect()
    }
    var previousConnection by remember { mutableStateOf(uiState.connectionState) }
    LaunchedEffect(uiState.connectionState) {
        val previous = previousConnection
        previousConnection = uiState.connectionState
        if (previous != ConnectionState.Connected &&
            uiState.connectionState == ConnectionState.Connected &&
            uiState.settings.sound
        ) {
            playConnectionTone()
        }
    }
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: MimicDestination.Home.route
    val showTabs = currentRoute in tabRoutes

    fun navigateToProfiles() {
        navController.navigate(MimicDestination.Profiles.route) {
            popUpTo(MimicDestination.Home.route) { inclusive = false }
            launchSingleTop = true
        }
    }

    fun navigateTab(destination: MimicDestination) {
        if (currentRoute == destination.route) return
        navController.navigate(destination.route) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            // Never restore the start destination: popUpTo(start, saveState) maps the
            // just-popped stack onto the start destination too, so restoring it would
            // put the previous tab right back on top of Home.
            restoreState = destination != MimicDestination.Home
        }
    }

    fun openAddForm(editId: String? = null) {
        viewModel.openAddForm(editId)
        val route = if (editId == null) "add" else "add?editId=${Uri.encode(editId)}"
        navController.navigate(route) { launchSingleTop = true }
    }

    fun openProtocolPicker(forDefault: Boolean) {
        navController.navigate("protocol?mode=${if (forDefault) MODE_DEFAULT else MODE_ACTIVE}") {
            launchSingleTop = true
        }
    }

    fun cancelAdd() {
        viewModel.cancelAdd()
        navigateToProfiles()
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                MimicEvent.NavigateToProfiles -> navigateToProfiles()
                is MimicEvent.OpenWbLogin -> {
                    val id = event.profileId
                    navController.navigate(if (id.isEmpty()) "tots-wb" else "tots-wb/${Uri.encode(id)}")
                }
                is MimicEvent.OpenMaxBind -> {
                    val id = event.profileId
                    navController.navigate(if (id.isEmpty()) "tots-max" else "tots-max/${Uri.encode(id)}")
                }
            }
        }
    }

    // Композируются только когда оверлей открыт, чтобы обработчик встал последним
    // в диспетчере «Назад» и закрывал оверлей раньше экранного BackHandler.
    if (uiState.dialog != null) {
        BackHandler { viewModel.closeDialog() }
    }
    if (uiState.addProtocolSheetOpen) {
        BackHandler { viewModel.closeAddProtocolSheet() }
    }
    if (uiState.sheetProfileId != null) {
        BackHandler { viewModel.closeProfileSheet() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .mimicBackground(c),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            NavHost(
                navController = navController,
                startDestination = MimicDestination.Home.route,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                enterTransition = {
                    val tabToTab = targetState.destination.route in tabRoutes &&
                        initialState.destination.route in tabRoutes
                    if (tabToTab) {
                        fadeIn(tween(260, easing = CubicBezierEasing(0.2f, 0.8f, 0.3f, 1f))) +
                            slideInVertically(tween(260, easing = CubicBezierEasing(0.2f, 0.8f, 0.3f, 1f))) { it / 40 }
                    } else {
                        fadeIn(tween(280, easing = CubicBezierEasing(0.2f, 0.8f, 0.3f, 1f))) +
                            slideInHorizontally(tween(280, easing = CubicBezierEasing(0.2f, 0.8f, 0.3f, 1f))) { it / 12 }
                    }
                },
                exitTransition = {
                    val tabToTab = targetState.destination.route in tabRoutes &&
                        initialState.destination.route in tabRoutes
                    if (tabToTab) {
                        fadeOut(tween(180)) + slideOutVertically(tween(180)) { -it / 50 }
                    } else {
                        fadeOut(tween(200)) + slideOutHorizontally(tween(200)) { -it / 14 }
                    }
                },
                popEnterTransition = {
                    fadeIn(tween(220)) + slideInHorizontally(tween(220)) { -it / 14 }
                },
                popExitTransition = {
                    fadeOut(tween(200)) + slideOutHorizontally(tween(200)) { it / 12 }
                },
            ) {
                composable(MimicDestination.Home.route) {
                    HomeScreen(
                        uiState = uiState,
                        onConnect = viewModel::connect,
                        onDisconnect = viewModel::disconnect,
                        onConsentDenied = viewModel::onVpnConsentDenied,
                        onOpenProtocolPicker = { openProtocolPicker(false) },
                        onOpenProfiles = { navigateTab(MimicDestination.Profiles) },
                        onOpenLogs = { navigateTab(MimicDestination.Logs) },
                        onAddProfile = { openAddForm() },
                    )
                }
                composable(MimicDestination.Profiles.route) {
                    ProfilesScreen(
                        uiState = uiState,
                        onQueryChange = viewModel::setProfileQuery,
                        onClearQuery = viewModel::clearProfileQuery,
                        onAddProfile = { openAddForm() },
                        onActivate = viewModel::activateProfile,
                        onOpenSheet = viewModel::openProfileSheet,
                    )
                }
                composable(MimicDestination.Logs.route) {
                    LogsScreen(
                        uiState = uiState,
                        onFilterChange = viewModel::setLogFilter,
                        onToggleAutoScroll = viewModel::toggleLogAutoScroll,
                        onExport = viewModel::exportLogs,
                    )
                }
                composable(MimicDestination.Settings.route) {
                    SettingsScreen(
                        uiState = uiState,
                        onSettingsChange = viewModel::updateSettings,
                        onOpenDefaultProtocol = { openProtocolPicker(true) },
                        onOpenLogs = { navigateTab(MimicDestination.Logs) },
                        onResetSettings = viewModel::openResetDialog,
                        onExportBackup = viewModel::exportBackup,
                        onImportBackup = viewModel::importBackup,
                        onCheckUpdates = { viewModel.checkForUpdates(manual = true) },
                        onDownloadUpdate = viewModel::downloadAndInstallUpdate,
                    )
                }
                composable(
                    route = ROUTE_PROTOCOL,
                    arguments = listOf(
                        navArgument("mode") {
                            type = NavType.StringType
                            defaultValue = MODE_ACTIVE
                        },
                    ),
                ) { entry ->
                    val mode = entry.arguments?.getString("mode") ?: MODE_ACTIVE
                    val forDefault = mode == MODE_DEFAULT
                    ProtocolPickerScreen(
                        uiState = uiState,
                        forDefault = forDefault,
                        onBack = { navController.popBackStack() },
                        onSelect = { protocol ->
                            viewModel.chooseProtocol(protocol, forDefault)
                            navController.popBackStack()
                        },
                    )
                }
                composable(
                    route = ROUTE_ADD,
                    arguments = listOf(
                        navArgument("editId") {
                            type = NavType.StringType
                            defaultValue = ""
                        },
                    ),
                ) { entry ->
                    val editId = entry.arguments?.getString("editId")?.takeIf { it.isNotEmpty() }
                    LaunchedEffect(editId) {
                        if (!uiState.addForm.sessionActive || uiState.addForm.editingId != editId) {
                            viewModel.openAddForm(editId)
                        }
                    }
                    AddProfileScreen(
                        uiState = uiState,
                        onBack = { cancelAdd() },
                        onTabSelect = viewModel::setAddTab,
                        onLinkChange = viewModel::onLinkChange,
                        onPasteLink = { viewModel.pasteLinkFromClipboard(switchToLink = false) },
                        onSubmitLink = viewModel::submitLink,
                        onPasteFromQr = { viewModel.pasteLinkFromClipboard(switchToLink = true) },
                        onSimulateQr = viewModel::simulateQrScan,
                        onNameChange = viewModel::setAddName,
                        onHostChange = viewModel::setAddHost,
                        onPortChange = viewModel::setAddPort,
                        onSecretChange = viewModel::setAddSecret,
                        onToggleSecret = viewModel::toggleAddSecretVisible,
                        onRovsChange = viewModel::updateRovsForm,
                        onVpnChange = viewModel::updateVpnForm,
                        onTotsChange = viewModel::updateTotsForm,
                        onOpenMaxBinding = {
                            viewModel.openMaxBinding(uiState.addForm.editingId.orEmpty())
                        },
                        onOpenWbLogin = {
                            viewModel.openWbLogin(uiState.addForm.editingId.orEmpty())
                        },
                        onOpenProtocolSheet = viewModel::openAddProtocolSheet,
                        onSubmitManual = viewModel::submitManual,
                    )
                }
                composable(
                    route = ROUTE_TOTS_WB,
                    arguments = listOf(
                        navArgument("profileId") {
                            type = NavType.StringType
                            defaultValue = ""
                        },
                    ),
                ) { entry ->
                    val profileId = entry.arguments?.getString("profileId")?.takeIf { it.isNotEmpty() }
                    val formUserId = uiState.addForm
                        .takeIf { it.sessionActive && it.editingId == profileId }
                        ?.tots?.wbClientUserId?.trim()?.takeIf { it.isNotEmpty() }
                    WbChatLoginScreen(
                        expectedUserId = formUserId ?: viewModel.wbClientUserIdFor(profileId),
                        onBack = { navController.popBackStack() },
                        onSaved = { userId -> viewModel.onWbSessionSaved(userId) },
                    )
                }
                composable(
                    route = ROUTE_TOTS_MAX,
                    arguments = listOf(
                        navArgument("profileId") {
                            type = NavType.StringType
                            defaultValue = ""
                        },
                    ),
                ) { entry ->
                    val context = LocalContext.current
                    val container = (context.applicationContext as MimicApplication).container
                    MaxBindingScreen(
                        currentGroupId = uiState.totsMaxGroupId,
                        store = container.totsMaxBinding,
                        onBack = { navController.popBackStack() },
                        onBound = { groupId -> viewModel.onMaxBound(groupId) },
                        onUnbound = { viewModel.unbindMax() },
                    )
                }
            }

            if (showTabs) {
                MimicTabBar(
                    currentRoute = currentRoute,
                    onSelect = { navigateTab(it) },
                )
            }
        }

        val sheetProfile = uiState.sheetProfileId?.let { id -> uiState.profiles.firstOrNull { it.id == id } }
        var cachedSheetProfile by remember { mutableStateOf<Profile?>(null) }
        if (sheetProfile != null) cachedSheetProfile = sheetProfile
        MimicSheetOverlay(
            visible = sheetProfile != null,
            onDismiss = viewModel::closeProfileSheet,
        ) {
            val profile = cachedSheetProfile
            if (profile != null) {
                val totsActionLabel = when (profile.protocol) {
                    Protocol.TOTS_VB_CHAT -> stringResource(R.string.tots_wb_action)
                    Protocol.TOTS_VK_WORKSPACE_MAX -> stringResource(R.string.tots_max_action)
                    else -> null
                }
                ProfileSheetContent(
                    profile = profile,
                    isActive = profile.id == uiState.activeProfile?.id,
                    totsActionLabel = totsActionLabel,
                    onTotsAction = totsActionLabel?.let {
                        {
                            viewModel.closeProfileSheet()
                            if (profile.protocol == Protocol.TOTS_VB_CHAT) {
                                viewModel.openWbLogin(profile.id)
                            } else {
                                viewModel.openMaxBinding(profile.id)
                            }
                        }
                    },
                    onMakeActive = {
                        viewModel.closeProfileSheet()
                        viewModel.activateProfile(profile.id)
                    },
                    onEdit = {
                        viewModel.closeProfileSheet()
                        openAddForm(profile.id)
                    },
                    onDelete = { viewModel.openDeleteDialog(profile.id) },
                    onClose = viewModel::closeProfileSheet,
                )
            }
        }

        MimicSheetOverlay(
            visible = uiState.addProtocolSheetOpen,
            onDismiss = viewModel::closeAddProtocolSheet,
        ) {
            AddProtocolSheetContent(
                current = uiState.addForm.protocol,
                onPick = viewModel::pickAddProtocol,
                onClose = viewModel::closeAddProtocolSheet,
            )
        }

        val deleteDialog = uiState.dialog as? MimicDialog.DeleteProfile
        val deleteProfile = deleteDialog?.let { dialog -> uiState.profiles.firstOrNull { it.id == dialog.profileId } }
        var cachedDeleteProfile by remember { mutableStateOf<Profile?>(null) }
        if (deleteProfile != null) cachedDeleteProfile = deleteProfile
        val deleteVisible = deleteProfile != null
        val deleteName = cachedDeleteProfile?.name ?: ""
        val deleteText = stringResource(R.string.profile_delete_text, deleteName)
        val deleteBody = remember(deleteText, deleteName) {
            styledNameBody(deleteText, deleteName, c.text, c.muted)
        }
        MimicDialogOverlay(
            visible = deleteVisible,
            onDismiss = viewModel::closeDialog,
            title = stringResource(R.string.profile_delete_title),
            body = deleteBody,
            cancelText = stringResource(R.string.action_cancel),
            confirmText = stringResource(R.string.profile_delete_confirm),
            onConfirm = viewModel::confirmDelete,
        )

        val resetVisible = uiState.dialog is MimicDialog.ResetSettings
        val resetText = stringResource(R.string.settings_reset_dialog_text)
        val resetBody = remember(resetText) { AnnotatedString(resetText) }
        MimicDialogOverlay(
            visible = resetVisible,
            onDismiss = viewModel::closeDialog,
            title = stringResource(R.string.settings_reset_dialog_title),
            body = resetBody,
            cancelText = stringResource(R.string.action_cancel),
            confirmText = stringResource(R.string.settings_reset_confirm),
            onConfirm = viewModel::confirmResetSettings,
        )

        MimicToastHost(
            toast = uiState.toast,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(
                    start = 16.dp,
                    end = 16.dp,
                    bottom = if (showTabs) 82.dp else 22.dp,
                ),
        )

        captchaPrompt?.let { prompt ->
            key(prompt.id) {
                CaptchaPromptOverlay(
                    prompt = prompt,
                    onResult = { value -> container.captchaUi.submit(prompt.id, value) },
                    onCancel = { container.captchaUi.cancel(prompt.id) },
                )
            }
        }
    }
}

@Composable
private fun ProfileSheetContent(
    profile: Profile,
    isActive: Boolean,
    totsActionLabel: String?,
    onTotsAction: (() -> Unit)?,
    onMakeActive: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onClose: () -> Unit,
) {
    val c = mimicColors()
    val info = profile.protocol.ui()
    val details = rememberProfileDetails(profile)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 4.dp, end = 4.dp, top = 2.dp, bottom = 12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        ProtocolBadge(profile.protocol, size = 40.dp, glyphSize = 22.dp)
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = profile.name,
                style = MimicText.body.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.5.sp,
                    lineHeight = 20.sp,
                ),
                color = c.text,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = buildString {
                    append(stringResource(info.labelRes))
                    append(" · ")
                    append(details.hostLine)
                    if (details.note.isNotBlank()) {
                        append(" · ")
                        append(details.note)
                    }
                },
                style = MimicText.host,
                color = c.faint,
            )
        }
        MimicIconButton(
            icon = MimicIcons.Close,
            contentDescription = stringResource(R.string.action_close),
            onClick = onClose,
            size = 34.dp,
            radius = 11.dp,
            ghost = true,
            iconSize = 18.dp,
        )
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (!isActive) {
            SheetActionItem(
                icon = MimicIcons.Check,
                label = stringResource(R.string.profile_sheet_make_active),
                onClick = onMakeActive,
            )
        }
        if (totsActionLabel != null && onTotsAction != null) {
            SheetActionItem(
                icon = MimicIcons.Link,
                label = totsActionLabel,
                onClick = onTotsAction,
            )
        }
        SheetActionItem(
            icon = MimicIcons.Edit,
            label = stringResource(R.string.profile_sheet_edit),
            onClick = onEdit,
        )
        SheetActionItem(
            icon = MimicIcons.Trash,
            label = stringResource(R.string.profile_sheet_delete),
            onClick = onDelete,
            coral = true,
        )
    }
}

@Composable
private fun AddProtocolSheetContent(
    current: Protocol,
    onPick: (Protocol) -> Unit,
    onClose: () -> Unit,
) {
    val c = mimicColors()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 4.dp, end = 4.dp, bottom = 6.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.add_protocol_sheet_title),
                style = MimicText.sheetTitle,
                color = c.text,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = stringResource(R.string.add_protocol_sheet_sub),
                style = MimicText.bodySmall.copy(fontSize = 12.5.sp),
                color = c.faint,
            )
        }
        MimicIconButton(
            icon = MimicIcons.Close,
            contentDescription = stringResource(R.string.action_close),
            onClick = onClose,
            size = 34.dp,
            radius = 11.dp,
            ghost = true,
            iconSize = 18.dp,
        )
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 392.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // Jorey добавляется только по ссылке jorey:// — в ручной форме у него нет полей.
        Protocol.entries.filterNot { it == Protocol.JOREY }.forEach { protocol ->
            key(protocol.id) {
                ProtocolSheetItem(
                    protocol = protocol,
                    selected = protocol == current,
                    onClick = { onPick(protocol) },
                )
            }
        }
    }
}

@Composable
private fun ProtocolSheetItem(
    protocol: Protocol,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val c = mimicColors()
    val info = protocol.ui()
    val interaction = remember { MutableInteractionSource() }
    val scale = rememberPressScale(interaction, 0.98f)
    val shape = RoundedCornerShape(17.dp)
    val background = if (selected) c.limeSoft else c.surface2
    val borderColor = if (selected) c.lime else Color.Transparent
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(shape)
            .background(background)
            .border(1.dp, borderColor, shape)
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ProtocolBadge(protocol, size = 36.dp, glyphSize = 20.dp)
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(info.labelRes),
                style = MimicText.input.copy(fontWeight = FontWeight.SemiBold),
                color = c.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = stringResource(info.tagRes).uppercase(),
                style = MimicText.tagChip,
                color = info.tintColor(c),
            )
        }
        Box(
            modifier = Modifier
                .size(20.dp)
                .clip(CircleShape)
                .background(if (selected) c.lime else Color.Transparent)
                .border(2.dp, if (selected) c.limeText else c.line2, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                Icon(
                    imageVector = MimicIcons.Check,
                    contentDescription = null,
                    tint = c.onLime,
                    modifier = Modifier.size(12.dp),
                )
            }
        }
    }
}

private fun styledNameBody(
    full: String,
    name: String,
    boldColor: Color,
    normalColor: Color,
): AnnotatedString {
    val token = "«$name»"
    val index = full.indexOf(token)
    return buildAnnotatedString {
        if (index < 0) {
            withStyle(SpanStyle(color = normalColor)) { append(full) }
        } else {
            withStyle(SpanStyle(color = normalColor)) { append(full.substring(0, index)) }
            withStyle(SpanStyle(color = boldColor, fontWeight = FontWeight.SemiBold)) { append(token) }
            withStyle(SpanStyle(color = normalColor)) { append(full.substring(index + token.length)) }
        }
    }
}

private suspend fun playConnectionTone() {
    val tone = runCatching { ToneGenerator(AudioManager.STREAM_NOTIFICATION, 80) }.getOrNull() ?: return
    try {
        tone.startTone(ToneGenerator.TONE_PROP_ACK, 180)
        delay(240)
    } finally {
        runCatching { tone.release() }
    }
}
