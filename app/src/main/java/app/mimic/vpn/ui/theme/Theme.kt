package app.mimic.vpn.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable

private val LightColors = lightColorScheme(
    primary = MimicPrimary,
    onPrimary = MimicOnPrimary,
    primaryContainer = MimicPrimaryContainer,
    onPrimaryContainer = MimicOnPrimaryContainer,
    secondary = MimicSecondary,
    onSecondary = MimicOnSecondary,
    secondaryContainer = MimicSecondaryContainer,
    onSecondaryContainer = MimicOnSecondaryContainer,
    tertiary = MimicTertiary,
    onTertiary = MimicOnTertiary,
    tertiaryContainer = MimicTertiaryContainer,
    onTertiaryContainer = MimicOnTertiaryContainer,
    background = MimicBackground,
    onBackground = MimicOnBackground,
    surface = MimicSurface,
    onSurface = MimicOnSurface,
    surfaceVariant = MimicSurfaceVariant,
    onSurfaceVariant = MimicOnSurfaceVariant,
    outline = MimicOutline,
    outlineVariant = MimicOutlineVariant,
    error = MimicError,
    onError = MimicOnError,
    errorContainer = MimicErrorContainer,
    onErrorContainer = MimicOnErrorContainer,
)

private val DarkColors = darkColorScheme(
    primary = MimicDarkPrimary,
    onPrimary = MimicDarkOnPrimary,
    primaryContainer = MimicDarkPrimaryContainer,
    onPrimaryContainer = MimicDarkOnPrimaryContainer,
    secondary = MimicDarkSecondary,
    onSecondary = MimicDarkOnSecondary,
    secondaryContainer = MimicDarkSecondaryContainer,
    onSecondaryContainer = MimicDarkOnSecondaryContainer,
    tertiary = MimicDarkTertiary,
    onTertiary = MimicDarkOnTertiary,
    tertiaryContainer = MimicDarkTertiaryContainer,
    onTertiaryContainer = MimicDarkOnTertiaryContainer,
    background = MimicDarkBackground,
    onBackground = MimicDarkOnBackground,
    surface = MimicDarkSurface,
    onSurface = MimicDarkOnSurface,
    surfaceVariant = MimicDarkSurfaceVariant,
    onSurfaceVariant = MimicDarkOnSurfaceVariant,
    outline = MimicDarkOutline,
    outlineVariant = MimicDarkOutlineVariant,
    error = MimicDarkError,
    onError = MimicDarkOnError,
    errorContainer = MimicDarkErrorContainer,
    onErrorContainer = MimicDarkOnErrorContainer,
)

@Composable
fun MimicTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = MimicTypography,
        content = content,
    )
}
