package app.mimic.vpn.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

private val DarkColors = darkColorScheme(
    primary = MimicDarkPalette.lime,
    onPrimary = MimicDarkPalette.onLime,
    secondary = MimicDarkPalette.mint,
    onSecondary = MimicDarkPalette.onLime,
    tertiary = MimicDarkPalette.sky,
    onTertiary = MimicDarkPalette.onLime,
    background = MimicDarkPalette.bg,
    onBackground = MimicDarkPalette.text,
    surface = MimicDarkPalette.surface,
    onSurface = MimicDarkPalette.text,
    surfaceVariant = MimicDarkPalette.surface2,
    onSurfaceVariant = MimicDarkPalette.muted,
    outline = MimicDarkPalette.line2,
    outlineVariant = MimicDarkPalette.line,
    error = MimicDarkPalette.coral,
    onError = MimicDarkPalette.onCoral,
    errorContainer = MimicDarkPalette.coralSoft,
    onErrorContainer = MimicDarkPalette.coralText,
)

private val LightColors = lightColorScheme(
    primary = MimicLightPalette.lime,
    onPrimary = MimicLightPalette.onLime,
    secondary = MimicLightPalette.mint,
    onSecondary = MimicLightPalette.onLime,
    tertiary = MimicLightPalette.sky,
    onTertiary = MimicLightPalette.onLime,
    background = MimicLightPalette.bg,
    onBackground = MimicLightPalette.text,
    surface = MimicLightPalette.surface,
    onSurface = MimicLightPalette.text,
    surfaceVariant = MimicLightPalette.surface2,
    onSurfaceVariant = MimicLightPalette.muted,
    outline = MimicLightPalette.line2,
    outlineVariant = MimicLightPalette.line,
    error = MimicLightPalette.coral,
    onError = MimicLightPalette.onCoral,
    errorContainer = MimicLightPalette.coralSoft,
    onErrorContainer = MimicLightPalette.coralText,
)

@Composable
fun MimicTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val palette = if (darkTheme) MimicDarkPalette else MimicLightPalette
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !darkTheme
            controller.isAppearanceLightNavigationBars = !darkTheme
        }
    }
    CompositionLocalProvider(LocalMimicPalette provides palette) {
        MaterialTheme(
            colorScheme = if (darkTheme) DarkColors else LightColors,
            typography = MimicTypography,
            content = content,
        )
    }
}
