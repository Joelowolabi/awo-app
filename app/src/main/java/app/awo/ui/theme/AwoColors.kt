package app.awo.ui.theme

import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext

/**
 * The roles a screen paints with, in either theme. Gallery, Looks, Batch and Settings follow the theme;
 * the viewer and editor wrap themselves in [AwoDarkScope] because photos are judged on black.
 */
@Immutable
class AwoColors(
    val isLight: Boolean,
    val ground: Color,
    /** Cards, buttons, chips, rows. */
    val surface: Brush,
    /** 1 dp gradient edge of a surface: lit at the top. */
    val edge: Brush,
    /** Slightly stronger edge, for secondary buttons. */
    val edgeButton: Brush,
    val sheet1: Color, val sheet2: Color, val sheet3: Color,
    val raised: Color,
    val text1: Color, val text2: Color, val text3: Color, val textDisabled: Color,
    /** Primary button: silver on dark, near-black on light. */
    val primary: Brush, val onPrimary: Color,
    val selected: Color, val onSelected: Color, val onSelected2: Color,
    /** Round wells behind row icons. */
    val well: Color,
    val line: Color, val lineStrong: Color,
    val error: Color, val errorText: Color,
    val press: Color,
    val skeleton: Color, val skeletonGlow: Color,
    /** The floating bars: dock and selection bar. */
    val bar: Color,
)

private fun v(vararg s: Pair<Float, Color>) = Brush.verticalGradient(*s)
private fun white(a: Float) = Color.White.copy(alpha = a)

val DarkRoles = AwoColors(
    isLight = false,
    ground = AwoDark.ground,
    surface = AwoDark.surface,
    edge = v(0f to white(.15f), .45f to white(.025f), 1f to white(.06f)),
    edgeButton = v(0f to white(.20f), 1f to white(.05f)),
    sheet1 = AwoDark.sheet1, sheet2 = AwoDark.sheet2, sheet3 = AwoDark.sheet3,
    raised = AwoDark.raised,
    text1 = AwoDark.text1, text2 = AwoDark.text2, text3 = AwoDark.text3, textDisabled = AwoDark.textDisabled,
    primary = AwoDark.silver, onPrimary = AwoDark.onSilver,
    selected = AwoDark.selected, onSelected = AwoNeutral.N5, onSelected2 = AwoNeutral.N31,
    well = AwoNeutral.N15,
    line = AwoDark.line, lineStrong = AwoDark.lineStrong,
    error = AwoDark.error, errorText = AwoDark.errorText,
    press = AwoState.press,
    skeleton = AwoNeutral.N9, skeletonGlow = AwoNeutral.N15,
    bar = AwoNeutral.N5.copy(alpha = .94f),
)

val LightRoles = AwoColors(
    isLight = true,
    ground = AwoLight.ground,
    surface = SolidColor(AwoLight.surface),
    edge = SolidColor(AwoNeutral.N91),
    edgeButton = SolidColor(AwoNeutral.N91),
    sheet1 = AwoLight.sheet1, sheet2 = AwoLight.sheet2, sheet3 = AwoLight.sheet3,
    raised = AwoLight.surface,
    text1 = AwoLight.text1, text2 = AwoLight.text2, text3 = AwoLight.text3, textDisabled = AwoNeutral.N69,
    primary = SolidColor(AwoLight.primary), onPrimary = AwoNeutral.N100,
    selected = AwoLight.selected, onSelected = AwoNeutral.N100, onSelected2 = AwoNeutral.N81,
    well = AwoNeutral.N96,
    line = AwoNeutral.N91, lineStrong = AwoNeutral.N81,
    error = AwoDark.error, errorText = AwoLight.errorText,
    press = Color.Black.copy(alpha = .08f),
    skeleton = AwoNeutral.N91, skeletonGlow = AwoNeutral.N96,
    bar = AwoNeutral.N100,
)

val LocalAwoColors = staticCompositionLocalOf { DarkRoles }

/** True when the phone's animations are off; nothing decorative may move then. */
val LocalReducedMotion = staticCompositionLocalOf { false }

object Awo {
    val c: AwoColors @Composable @ReadOnlyComposable get() = LocalAwoColors.current
    val still: Boolean @Composable @ReadOnlyComposable get() = LocalReducedMotion.current
}

/** The viewer and editor: dark in both themes. */
@Composable
fun AwoDarkScope(content: @Composable () -> Unit) = CompositionLocalProvider(LocalAwoColors provides DarkRoles, content = content)

@Composable
internal fun rememberReducedMotion(): Boolean {
    val context = LocalContext.current
    return remember { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
}
