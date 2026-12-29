package app.mimic.vpn.ui.navigation

import androidx.annotation.StringRes
import androidx.compose.ui.graphics.vector.ImageVector
import app.mimic.vpn.R
import app.mimic.vpn.ui.components.MimicIcons

enum class MimicDestination(
    val route: String,
    @StringRes val labelRes: Int,
    val icon: ImageVector,
) {
    Home("home", R.string.nav_home, MimicIcons.Home),
    Profiles("profiles", R.string.nav_profiles, MimicIcons.Profiles),
    Logs("logs", R.string.nav_logs, MimicIcons.Logs),
    Settings("settings", R.string.nav_settings, MimicIcons.Settings),
}
