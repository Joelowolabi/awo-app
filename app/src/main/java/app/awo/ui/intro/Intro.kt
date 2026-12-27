package app.awo.ui.intro

import android.window.SplashScreenView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.unit.dp
import app.awo.R
import kotlinx.coroutines.delay
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

/**
 * The opening animation: the name takes over from Android's splash screen where it stands, the letters before the ọ̀
 * go, the ọ̀ comes to the middle as the icon's mark, its tone marks slide into the ring, the iris opens onto the newest
 * photo, and the view flies through the lens into the app.
 * It plays once, when the app is opened from its icon, and never with the phone's animations off.
 */
class Intro(val playing: Boolean) {
    internal var handoff by mutableStateOf<Handoff?>(null)
    /** Milliseconds since the hand-over. */
    internal var t by mutableFloatStateOf(0f)
    /** When a tap ended it, in the same milliseconds. */
    internal var skippedAt by mutableStateOf<Float?>(null)
    var finished by mutableStateOf(!playing); private set
    internal fun finish() { finished = true }

    /** A tap: fade out from here. Before the hand-over the splash screen takes the tap, so the clock is already running. */
    internal fun skip() {
        if (finished || skippedAt != null) return
        if (handoff == null) handoff = Handoff(null, null, null)
        skippedAt = t
    }

    /** Android's splash screen is leaving: take the name over exactly where its icon is, then let it go. */
    fun handOver(splash: SplashScreenView) {
        val icon = splash.iconView
        if (handoff == null) {      // else the clock has already started on its own
            handoff = if (icon != null && icon.width > 0) {
                val at = IntArray(2); icon.getLocationInWindow(at)
                Handoff(at[0] + icon.width / 2f, at[1] + icon.height / 2f, icon.width.toFloat())
            } else Handoff(null, null, null)
        }
        // The app's first frame already has the name below, exactly where the icon is
        splash.postOnAnimation { splash.remove() }
    }

    /** Where the splash screen's icon view was, its middle and its width in pixels. */
    internal class Handoff(val cx: Float?, val cy: Float?, val icon: Float?)

    companion object {
        /** One unit of the mark as the launcher icon draws it, 32 × 0.04813 of the drawable's 108,
         *  against the splash screen's icon view, which is the drawable's middle 72, the circle it shows, 192 dp wide. The
         *  mark's size in the middle is this, times [Timeline.GROW]: as it was when the splash screen showed the icon. */
        const val UNIT_OF_ICON = 32f * 0.04813f / 72f
        val SPLASH_ICON = 192.dp
    }
}

/** Runs the clock, from the hand-over until the app has settled. If no splash screen came, it starts on its own. */
@Composable
fun IntroClock(intro: Intro) {
    if (intro.finished) return
    LaunchedEffect(Unit) { delay(700); if (intro.handoff == null) intro.handoff = Intro.Handoff(null, null, null) }
    LaunchedEffect(intro.handoff) {
        if (intro.handoff == null) return@LaunchedEffect
        val start = withFrameNanos { it }
        while (intro.t < Timeline.end(intro.skippedAt)) withFrameNanos { intro.t = (it - start) / 1e6f }
        intro.finish()
    }
}

/** The gallery's scale while the intro runs, read while drawing so it costs no recomposition. */
fun Intro.landScale(): Float = if (finished) 1f else Timeline.at(t, skippedAt = skippedAt).land

// The gallery is drawn under the navy from the start, so its pictures are on the GPU before anything shows them.
// Hidden until the lens opened, its first drawing came in the middle of the animation, or of a tap's fade.

/** The mark, drawn over the app until the lens covers the screen. A tap ends it; no touch reaches the app meanwhile. */
@Composable
fun IntroOverlay(intro: Intro, photo: ImageBitmap?) {
    if (intro.finished) return
    val navy = colorResource(R.color.awo_icon_back); val gold = colorResource(R.color.awo_icon_mark)
    val splashIcon = with(LocalDensity.current) { Intro.SPLASH_ICON.toPx() }
    val p = remember { MarkPaths() }
    val brush = remember(photo) { photo?.let { ShaderBrush(ImageShader(it)) } }
    val taps = Modifier.pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val e = awaitPointerEvent()
                if (e.changes.any { it.changedToDown() }) intro.skip()
                e.changes.forEach { it.consume() }
            }
        }
    }
    val fading = Modifier.graphicsLayer { alpha = Timeline.at(intro.t, skippedAt = intro.skippedAt).shown }
    Canvas(Modifier.fillMaxSize().then(taps).then(fading)) {
        val h = intro.handoff
        val icon = h?.icon ?: splashIcon
        val unit = icon * Intro.UNIT_OF_ICON
        val mid = Offset(h?.cx ?: center.x, h?.cy ?: center.y)
        val f = Timeline.at(if (h == null) 0f else intro.t, Timeline.zoomEnd(unit, size.width, size.height, mid.x, mid.y), intro.skippedAt)
        if (f.covered) return@Canvas
        // The ọ̀ travels from its place in the word to the middle, growing to the mark's size at an even pace
        val uName = icon * Name.UNIT_OF_ICON; val uMark = unit * Timeline.GROW
        val inWord = Offset(mid.x - Name.MID_X * uName, mid.y - Name.MID_Y * uName)
        val c = inWord + (mid - inWord) * f.move
        val u = exp(ln(uName) + (ln(uMark) - ln(uName)) * f.move) * f.zoom
        val lensR = Mark.LENS * u
        // Plain circles once the shutter has closed, no clipping, so each frame is cheap: navy round the lens, the app through it
        val far = hypot(max(c.x, size.width - c.x), max(c.y, size.height - c.y)) + 2f
        if (f.reveal <= 0f) drawRect(navy) else {
            // First the newest photo, filling the lens, then the gallery itself. Both reach 2 px under the navy round the
            // lens, so its soft edge never lets the gallery below show through as a hairline.
            val under = lensR + 2f
            if (photo != null && brush != null && f.swap < 1f) {
                val s = 2 * lensR * 1.06f / min(photo.width, photo.height)
                withTransform({ translate(c.x - s * photo.width / 2f, c.y - s * photo.height / 2f); scale(s, s, Offset.Zero) }) {
                    drawCircle(brush, under / s, Offset(photo.width / 2f, photo.height / 2f), alpha = 1f - f.swap)
                }
            }
            if (f.reveal < 1f) drawCircle(navy, under, c, alpha = 1f - f.reveal)
        }
        // The letters before the ọ̀: the À slides under the w while the w, with the À under it, slides into the ọ̀. They ride
        // with the ọ̀, which is already on its way to the middle. Each gets smaller as it goes and goes out of sight behind
        // the edge of the letter it moves under: the w's first stroke, the ọ̀'s ring, which is drawn over that edge.
        if (f.letters > 0f) withTransform({ translate(c.x, c.y); scale(u, u, Offset.Zero) }) {
            clipPath(p.ring, ClipOp.Difference) {
                slide(f.wGo, f.wSize, W_MID, W_Y, 0f, 0f) {
                    drawPath(p.w, gold)
                    if (f.aGo < 1f) clipPath(p.underW, ClipOp.Difference) {
                        slide(f.aGo, f.aSize, A_MID, BASE, W_MID, BASE) { drawPath(p.a, gold); drawPath(p.aTone, gold) }
                    }
                }
            }
        }
        withTransform({ translate(c.x, c.y); scale(u, u, Offset.Zero) }) {
            val m = f.move
            // Before the snap the blades sit as on the icon, inside the lens; after it they swing out and the navy round
            // the lens covers what passes it. Wide open they are all outside it.
            if (!f.opening) {
                // The tone marks, the word's turning into the icon's, then hidden by everything inside the ring except the
                // opening between the blades
                if (f.accentScale > 0f) withTransform({
                    translate(ACCENT_X + f.accentX, ACCENT_Y + f.accentY); scale(f.accentScale, f.accentScale, Offset.Zero); translate(-ACCENT_X, -ACCENT_Y)
                }) { drawPath(p.tone(m), gold) }
                drawCircle(gold, Name.DOT_R + (Mark.DOT_R - Name.DOT_R) * m, Offset(0f, Name.DOT_Y + (Mark.DOT_Y - Name.DOT_Y) * m + f.dotY))
                drawPath(p.plate, navy)
                // The word's six lines inside the o, going as the blades close in over them
                if (f.edges > 0f) for (i in Name.edges.indices step 4) drawLine(gold, Offset(Name.edges[i], Name.edges[i + 1]),
                    Offset(Name.edges[i + 2], Name.edges[i + 3]), Name.EDGE, StrokeCap.Round, alpha = f.edges)
            }
            if (f.theta > Timeline.OPEN_DEG) {
                val blades: DrawScope.() -> Unit = {
                    rotate(f.turn, Offset.Zero) { for ((i, b) in Mark.blades.withIndex()) rotate(f.theta, Offset(b.pivotX, b.pivotY)) { drawPath(p.blades[i], gold) } }
                }
                // Closing in, they come from outside the lens, where nothing covers them yet
                if (f.opening) blades() else clipPath(p.lens) { blades() }
            }
            if (f.opening && far > Mark.LENS * u) drawCircle(navy, (Mark.LENS + far / u) / 2f, Offset.Zero, style = Stroke(far / u - Mark.LENS))
            val inside = Name.INSIDE + (Mark.INSIDE - Name.INSIDE) * m
            drawCircle(gold, (Mark.RING + inside) / 2f, Offset.Zero, style = Stroke(Mark.RING - inside))
            if (f.opening && f.swallow < 1f) drawCircle(gold, Mark.DOT_R * f.pulse * (1f - f.swallow), Offset.Zero)
        }
    }
}

/** A letter [k] of the way from its place, the point ([fx], [fy]) of it going to ([tx], [ty]), and [size] times as big
 *  about that point. */
private fun DrawScope.slide(k: Float, size: Float, fx: Float, fy: Float, tx: Float, ty: Float, draw: DrawScope.() -> Unit) =
    withTransform({ translate((tx - fx) * k, (ty - fy) * k); scale(size, size, Offset(fx, fy)) }, draw)

private fun xs(v: FloatArray) = v.filterIndexed { i, _ -> i % 2 == 0 }
private fun ys(v: FloatArray) = v.filterIndexed { i, _ -> i % 2 == 1 }
/** The À's middle on the line the letters stand on, which goes to the w's; the w's middle, which goes to the ọ̀'s. */
private val A_MID = xs(Name.a).let { (it.min() + it.max()) / 2f }
private val BASE = ys(Name.a).max()
private val W_MID = xs(Name.w).let { (it.min() + it.max()) / 2f }
private val W_Y = ys(Name.w).let { (it.min() + it.max()) / 2f }
private const val BIG = 1000f

/** The accent's middle, which it shrinks about. */
private const val ACCENT_X = -1.375f
private const val ACCENT_Y = -16f

private class MarkPaths {
    val blades = Mark.blades.map { PathParser().parsePathString(it.path).toPath() }
    /** Inside the ring, all but the opening. */
    val plate = polygon(Mark.opening).apply { fillType = PathFillType.EvenOdd; addOval(Rect(Offset.Zero, Mark.RING)) }
    val lens = Path().apply { addOval(Rect(Offset.Zero, Mark.LENS)) }
    val a = polygon(Name.a).apply { fillType = PathFillType.EvenOdd; addPath(polygon(Name.aHole)) }
    val w = polygon(Name.w)
    val aTone = polygon(Name.aTone)
    /** Everything inside the ọ̀'s ring, where the letters go out of sight. */
    val ring = Path().apply { addOval(Rect(Offset.Zero, Mark.RING)) }
    /** Everything right of the w's first stroke, where the À goes out of sight: straight up from the stroke's top, and
     *  straight down from its foot. */
    val underW = Path().apply {
        val x0 = Name.w[0]; val y0 = Name.w[1]; val x1 = Name.w[Name.w.size - 2]; val y1 = Name.w[Name.w.size - 1]
        moveTo(x0, -BIG); lineTo(BIG, -BIG); lineTo(BIG, BIG); lineTo(x1, BIG); lineTo(x1, y1); lineTo(x0, y0); close()
    }
    private val toneNow = Path()

    /** The ọ̀'s tone mark: the word's at 0, the icon's accent at 1, corner by corner. */
    fun tone(m: Float): Path = toneNow.apply {
        reset()
        for (i in 0 until 4) {
            val x = Name.oTone[2 * i] + (Mark.accent[2 * i] - Name.oTone[2 * i]) * m
            val y = Name.oTone[2 * i + 1] + (Mark.accent[2 * i + 1] - Name.oTone[2 * i + 1]) * m
            if (i == 0) moveTo(x, y) else lineTo(x, y)
        }
        close()
    }

    private fun polygon(xy: FloatArray) = Path().apply {
        moveTo(xy[0], xy[1]); for (i in 2 until xy.size step 2) lineTo(xy[i], xy[i + 1]); close()
    }
}
