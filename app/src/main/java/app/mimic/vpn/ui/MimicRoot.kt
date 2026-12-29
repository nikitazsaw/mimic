package app.mimic.vpn.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import app.mimic.vpn.ui.navigation.MimicDestination
import app.mimic.vpn.ui.screens.HomeScreen
import app.mimic.vpn.ui.screens.LogsScreen
import app.mimic.vpn.ui.screens.ProfilesScreen
import app.mimic.vpn.ui.screens.ProtocolsScreen
import app.mimic.vpn.ui.screens.SettingsScreen

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MimicRoot(viewModel: MimicViewModel) {
    val navController = rememberNavController()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: MimicDestination.Home.route
    val currentDestination = MimicDestination.entries.firstOrNull { it.route == currentRoute }
        ?: MimicDestination.Home

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text(stringResource(currentDestination.labelRes)) },
            )
        },
        bottomBar = {
            NavigationBar {
                MimicDestination.entries.forEach { destination ->
                    NavigationBarItem(
                        selected = currentRoute == destination.route,
                        onClick = {
                            if (currentRoute != destination.route) {
                                navController.navigate(destination.route) {
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            }
                        },
                        icon = { Icon(destination.icon, contentDescription = null) },
                        label = { Text(stringResource(destination.labelRes)) },
                    )
                }
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = MimicDestination.Home.route,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            composable(MimicDestination.Home.route) {
                HomeScreen(
                    uiState = uiState,
                    onConnect = viewModel::connect,
                    onDisconnect = viewModel::disconnect,
                    onConsentDenied = viewModel::onVpnConsentDenied,
                    onOpenProtocols = {
                        navController.navigate(MimicDestination.Protocols.route) { launchSingleTop = true }
                    },
                    onOpenProfiles = {
                        navController.navigate(MimicDestination.Profiles.route) { launchSingleTop = true }
                    },
                )
            }
            composable(MimicDestination.Protocols.route) {
                ProtocolsScreen(
                    selected = uiState.selectedProtocol,
                    onSelect = viewModel::selectProtocol,
                )
            }
            composable(MimicDestination.Profiles.route) {
                ProfilesScreen(
                    profiles = uiState.profiles,
                    activeProfileId = uiState.activeProfileId,
                    defaultProtocol = uiState.selectedProtocol,
                    onActivate = viewModel::activateProfile,
                    onDelete = viewModel::deleteProfile,
                    onAdd = viewModel::addProfile,
                )
            }
            composable(MimicDestination.Logs.route) {
                LogsScreen(
                    entries = uiState.logs,
                    onClear = viewModel::clearLogs,
                )
            }
            composable(MimicDestination.Settings.route) {
                SettingsScreen(
                    settings = uiState.settings,
                    onSettingsChange = viewModel::updateSettings,
                )
            }
        }
    }
}
