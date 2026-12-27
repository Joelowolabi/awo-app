package app.awo.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider

/**
 * Material 3 wired to the Mono tokens. Dark is the primary theme; the viewer and editor stay dark
 * in either theme. Screens should reach for AwoDark / AwoType / AwoSpace directly; this mapping only
 * keeps stock Material components (dialogs, menus) on the same greys.
 */
private val MonoDark = darkColorScheme(
    primary = AwoNeutral.N96,
    onPrimary = AwoDark.onSilver,
    secondary = AwoNeutral.N69,
    onSecondary = AwoNeutral.N5,
    background = AwoDark.ground,
    onBackground = AwoDark.text1,
    surface = AwoDark.sheet1,
    onSurface = AwoDark.text1,
    surfaceVariant = AwoDark.sheet2,
    onSurfaceVariant = AwoDark.text2,
    surfaceContainer = AwoDark.sheet1,
    surfaceContainerHigh = AwoDark.sheet2,
    surfaceContainerHighest = AwoDark.sheet3,
    outline = AwoDark.lineStrong,
    outlineVariant = AwoDark.line,
    error = AwoDark.error,
    onError = AwoNeutral.N100,
    errorContainer = AwoDark.errorContainer,
    onErrorContainer = AwoDark.onErrorContainer,
    scrim = AwoDark.scrimModal,
)

private val MonoTypography = Typography(
    headlineMedium = AwoType.headline,
    titleLarge = AwoType.titleL,
    titleMedium = AwoType.titleM,
    bodyLarge = AwoType.body,
    bodyMedium = AwoType.body,
    bodySmall = AwoType.secondary,
    labelLarge = AwoType.label,
    labelMedium = AwoType.labelS,
    labelSmall = AwoType.caption,
)

private val MonoLight = lightColorScheme(
    primary = AwoLight.primary,
    onPrimary = AwoNeutral.N100,
    background = AwoLight.ground,
    onBackground = AwoLight.text1,
    surface = AwoLight.sheet1,
    onSurface = AwoLight.text1,
    surfaceVariant = AwoLight.sheet2,
    onSurfaceVariant = AwoLight.text2,
    outline = AwoNeutral.N81,
    outlineVariant = AwoNeutral.N91,
    error = AwoLight.errorText,
)

/** The theme setting: follow the phone, or stay dark or light. */
enum class ThemeMode(val label: String) { System("System"), Dark("Dark"), Light("Light") }

@Composable
fun AwoTheme(mode: ThemeMode = ThemeMode.System, content: @Composable () -> Unit) {
    val light = when (mode) { ThemeMode.System -> !isSystemInDarkTheme(); ThemeMode.Dark -> false; ThemeMode.Light -> true }
    CompositionLocalProvider(
        LocalAwoColors provides if (light) LightRoles else DarkRoles,
        LocalReducedMotion provides rememberReducedMotion(),
    ) {
        MaterialTheme(colorScheme = if (light) MonoLight else MonoDark, typography = MonoTypography, content = content)
    }
}
