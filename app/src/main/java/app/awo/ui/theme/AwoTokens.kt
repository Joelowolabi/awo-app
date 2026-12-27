// Generated from the design system's tokens.
package app.awo.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** The Mono neutral ramp. Each grey is named by its perceived lightness (CIE L*). */
object AwoNeutral {
    /** L* 0 */
    val N0 = Color(0xFF000000)
    /** L* 3 */
    val N3 = Color(0xFF0B0B0B)
    /** L* 5 */
    val N5 = Color(0xFF111111)
    /** L* 7 */
    val N7 = Color(0xFF161616)
    /** L* 9 */
    val N9 = Color(0xFF1A1A1A)
    /** L* 10 */
    val N10 = Color(0xFF1C1C1C)
    /** L* 12 */
    val N12 = Color(0xFF202020)
    /** L* 15 */
    val N15 = Color(0xFF262626)
    /** L* 19 */
    val N19 = Color(0xFF2F2F2F)
    /** L* 23 */
    val N23 = Color(0xFF383838)
    /** L* 31 */
    val N31 = Color(0xFF4A4A4A)
    /** L* 39 */
    val N39 = Color(0xFF5C5C5C)
    /** L* 46 */
    val N46 = Color(0xFF6E6E6E)
    /** L* 59 */
    val N59 = Color(0xFF8E8E8E)
    /** L* 69 */
    val N69 = Color(0xFFA8A8A8)
    /** L* 81 */
    val N81 = Color(0xFFC8C8C8)
    /** L* 91 */
    val N91 = Color(0xFFE4E4E4)
    /** L* 96 */
    val N96 = Color(0xFFF4F4F4)
    /** L* 100 */
    val N100 = Color(0xFFFFFFFF)
}

/** Dark theme roles. Screens use roles, never raw greys. */
object AwoDark {
    /** Screen background, with a 5.5% white dot grid */
    val ground = Color(0xFF0B0B0B)
    /** Cards, buttons, chips, rows */
    val surface: Brush get() = Brush.verticalGradient(listOf(Color(0xFF202020), Color(0xFF161616)))
    /** N10. Top layer of a bottom sheet: header and handle */
    val sheet1 = Color(0xFF1C1C1C)
    /** N15. Middle layer of a bottom sheet: the main content */
    val sheet2 = Color(0xFF262626)
    /** N19. Bottom layer of a bottom sheet: actions and the low tray */
    val sheet3 = Color(0xFF2F2F2F)
    /** N23, shadow 0 4 10 black 25 %. Chips and look chips sitting on a sheet */
    val raised = Color(0xFF383838)
    /** N96. Primary text and icons; 17.9:1 on ground */
    val text1 = Color(0xFFF4F4F4)
    /** N69. Secondary text, values, captions; passes AA on every dark surface */
    val text2 = Color(0xFFA8A8A8)
    /** Only on ground, surface, sheet 1 and sheet 2 */
    val text3 = Color(0xFF8E8E8E)
    /** N39. Disabled text only; never for anything you need to read */
    val textDisabled = Color(0xFF5C5C5C)
    /** N5. Text and icons on the silver primary button */
    val onSilver = Color(0xFF111111)
    /** Primary button */
    val silver: Brush get() = Brush.verticalGradient(listOf(Color(0xFFF4F4F4), Color(0xFFCBCBCB)))
    /** N96 flat fill. Selected filter chip, current history step; text on it is N5 */
    val selected = Color(0xFFF4F4F4)
    /** White with a 42 % glow. Only the slider thumb and the live marker */
    val signal = Color(0xFFFFFFFF)
    /** The one fixed hue. Error fills, the badge, the error folder glow */
    val error = Color(0xFFFF5A4F)
    /** Error text on dark surfaces; always with an icon or words, never colour alone */
    val errorText = Color(0xFFFF7A72)
    /** Error snackbar; 1 dp rgba(255,90,79,.4) edge */
    val errorContainer = Color(0xFF2A1513)
    /** Text on error container, 13.9:1 */
    val onErrorContainer = Color(0xFFFFD5D1)
    /** Hairline dividers and quiet 1 dp edges */
    val line = Color(0x14FFFFFF)
    /** Edges that must be seen: focused field, outlined chip */
    val lineStrong = Color(0x29FFFFFF)
    /** Behind dialogs */
    val scrimModal = Color(0x9E000000)
    /** Behind the status bar over a photo, so white text stays readable on a bright sky */
    val scrimTop: Brush get() = Brush.verticalGradient(listOf(Color(0x6B000000), Color.Transparent))
}

/** Light theme roles. Screens use roles, never raw greys. */
object AwoLight {
    /** N96. Screen background in light theme (Gallery, Looks, Settings) */
    val ground = Color(0xFFF4F4F4)
    /** with 1 dp #e4e4e4 edge */
    val surface = Color(0xFFFFFFFF)
    /** White. Top layer of a bottom sheet */
    val sheet1 = Color(0xFFFFFFFF)
    /** N96. Middle layer of a bottom sheet */
    val sheet2 = Color(0xFFF4F4F4)
    /** Bottom layer of a bottom sheet: actions */
    val sheet3 = Color(0xFFEBEBEB)
    /** N5. Primary text and icons on light */
    val text1 = Color(0xFF111111)
    /** Secondary text on light; AA on ground, surface and every sheet */
    val text2 = Color(0xFF5E5E5E)
    /** Only on ground and surface */
    val text3 = Color(0xFF6B6B6B)
    /** White label */
    val primary = Color(0xFF111111)
    /** White label */
    val selected = Color(0xFF111111)
    /** Error text on light surfaces, 4.8:1 on white */
    val errorText = Color(0xFFCC2F26)
}

/** Interaction states. */
object AwoState {
    /** Wash laid over a control while it is pressed */
    val press = Color(0x1AFFFFFF)
    /** Wash over something being dragged */
    val drag = Color(0x29FFFFFF)
    /** Opacity of a whole disabled control; no press, no haptic */
    const val disabledOpacity = 0.38f
    /** Scale while pressed, 90 ms in, springs back on release */
    const val pressScale = 0.97f
}

object AwoSpace {
    /** Hairline gaps */
    val s1 = 2.dp
    /** Tight gaps inside a control; the 4-column grid gutter */
    val s2 = 4.dp
    /** The 3-column photo grid gutter: the one step off the 4 dp base */
    val s3 = 6.dp
    /** Between related items: chips, buttons in a row; sheet inset from the screen */
    val s4 = 8.dp
    /** Inner padding of sheet content */
    val s5 = 12.dp
    /** Screen margin; between groups inside a sheet or card */
    val s6 = 16.dp
    /** Card padding */
    val s7 = 20.dp
    /** Between sections on a screen */
    val s8 = 24.dp
    /** Large gaps between blocks */
    val s9 = 32.dp
    /** Sheet header from the sheet top */
    val s10 = 40.dp
    /** Minimum touch target */
    val s11 = 48.dp
    /** The largest step, for breathing room around empty states */
    val s12 = 64.dp
}

object AwoRadius {
    /** The smallest corner, for small inner shapes */
    val xs = 8.dp
    /** Settings row icons and other small wells */
    val s = 14.dp
    /** Glass cards, photo tiles, batch tiles, fields, the histogram */
    val m = 20.dp
    /** Settings row groups, editor tool tiles */
    val l = 24.dp
    /** Top corners of sheets, stat cards, dialogs */
    val xl = 34.dp
    /** Bottom corners of sheets and the photo hero: screen 54 minus the 8 dp gap */
    val x2xl = 46.dp
    /** The Pixel 10 Pro XL screen corner; everything nests inside it */
    val device = 54.dp
    /** Anything as tall as it is round: buttons, pills, switches, badges, the dock */
    val full = 999.dp
}

object AwoLayout {
    /** Left and right margin for all content */
    val margin = 16.dp
    /** Sheets float 8 dp from the screen edges and the gesture bar */
    val sheetInset = 8.dp
    /** Smallest touch area for anything you tap, even when it looks smaller */
    val targetMin = 48.dp
    /** Photo grid, 3 columns (default) */
    val grid3Gutter = 6.dp
    /** Photo grid, 4 columns */
    val grid4Gutter = 4.dp
    /** Photo grid, 6 columns; pinch switches, the choice is remembered */
    val grid6Gutter = 2.dp
    /** Top bar starts below the status bar */
    val topBarTop = 50.dp
    /** Top bar height */
    val topBarHeight = 48.dp
    /** Dock floats this far above the bottom edge */
    val dockBottom = 26.dp
}

/** Durations in milliseconds. */
object AwoDuration {
    /** Press feedback, haptic ticks */
    const val instant = 90
    /** Chips, switches, selection, exits */
    const val quick = 150
    /** Content changes, sheet content, fades */
    const val standard = 250
    /** Sheet open, grid to viewer, viewer to editor */
    const val emphasised = 400
    /** Look stack fanning out, batch complete */
    const val long = 550
    /** One turn of the button spinner */
    const val spinner = 800
    /** Text field caret blink, on and off */
    const val caret = 1000
    /** One pass of the indeterminate progress bar */
    const val progress = 1400
}

object AwoEasing {
    /** Most movement */
    val standard = CubicBezierEasing(0.2f, 0.0f, 0.0f, 1.0f)
    /** Things arriving: sheets, the viewer */
    val decelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1.0f)
    /** Things leaving, at 70 % of the arrive time */
    val accelerate = CubicBezierEasing(0.3f, 0.0f, 0.8f, 0.15f)
    /** Dragged sheets, the look stack */
    const val springDampingRatio = 0.8f
    const val springStiffness = 380f
}

