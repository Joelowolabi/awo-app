package app.awo.ui.components

import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.SweepGradient
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.awo.ui.theme.Awo
import app.awo.ui.theme.AwoNeutral
import app.awo.ui.theme.AwoEasing
import app.awo.ui.theme.AwoRadius
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

val Pill = RoundedCornerShape(AwoRadius.full)
val SheetShape = RoundedCornerShape(AwoRadius.xl, AwoRadius.xl, AwoRadius.x2xl, AwoRadius.x2xl)

/** CSS-style linear gradient: [deg] clockwise from "up", corner to corner, as the design system writes them. */
fun DrawScope.cssGradient(deg: Float, vararg stops: Pair<Float, Color>): Brush {
    val a = Math.toRadians(deg.toDouble())
    val dx = sin(a).toFloat(); val dy = -cos(a).toFloat()
    val half = (abs(size.width * dx) + abs(size.height * dy)) / 2f
    val c = Offset(size.width / 2, size.height / 2)
    return Brush.linearGradient(*stops, start = c - Offset(dx * half, dy * half), end = c + Offset(dx * half, dy * half))
}

/** The raised surface every card, chip and button shares: a vertical grey gradient with a lit edge. */
@Composable
fun Modifier.awoSurface(shape: Shape = Pill, fill: Brush = Awo.c.surface, edge: Brush = Awo.c.edge): Modifier =
    this.clip(shape).background(fill).border(1.dp, edge, shape)

/** Soft shadow or glow behind a rounded shape. */
fun Modifier.glow(color: Color, blur: Dp, dy: Dp = 0.dp, radius: Dp = AwoRadius.full): Modifier = drawBehind {
    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color.toArgb()
        maskFilter = BlurMaskFilter(blur.toPx() / 2f, BlurMaskFilter.Blur.NORMAL)
    }
    val r = radius.toPx().coerceAtMost(size.minDimension / 2)
    drawIntoCanvas { it.nativeCanvas.drawRoundRect(0f, dy.toPx(), size.width, size.height + dy.toPx(), r, r, p) }
}

/** The ground's faint dot grid: 22 dp apart, white 5.5 %. Dark theme only. */
@Composable
fun Modifier.dotGrid(): Modifier {
    if (Awo.c.isLight) return this
    return drawWithCache {
        val step = 22.dp.toPx(); val r = 1.dp.toPx(); val w = size.width; val h = size.height
        val pts = buildList {
            var y = step / 2
            while (y < h) { var x = step / 2; while (x < w) { add(Offset(x, y)); x += step }; y += step }
        }
        onDrawBehind { drawPoints(pts, androidx.compose.ui.graphics.PointMode.Points, Color.White.copy(alpha = .055f), r * 2, androidx.compose.ui.graphics.StrokeCap.Round) }
    }
}

// ---------------------------------------------------------------- glass over photos

/** What glass on this screen looks through: the photo layer, recorded once and redrawn blurred under each pane. */
@Stable
class Backdrop(internal val layer: GraphicsLayer) {
    internal var origin by mutableStateOf(Offset.Zero)
    /** Average lightness (0–1) of the picture behind the glass, so the tint can rise over bright skies. */
    var lightness by mutableStateOf(.35f)
}

val LocalBackdrop = staticCompositionLocalOf<Backdrop?> { null }

@Composable
fun rememberBackdrop(): Backdrop { val l = rememberGraphicsLayer(); return remember(l) { Backdrop(l) } }

/** Put this on the content that glass should blur. Glass itself must be drawn outside it. */
fun Modifier.backdropSource(b: Backdrop): Modifier = this
    .onGloballyPositioned { b.origin = it.positionInRoot() }
    .drawWithContent {
        b.layer.record { this@drawWithContent.drawContent() }
        drawLayer(b.layer)
    }

enum class GlassKind { Dark, Milky }

/** True over a bright photo: glass turns milky and what sits on it turns dark. */
val LocalMilky = staticCompositionLocalOf { false }
val glassInk: Color @Composable get() = if (LocalMilky.current) AwoNeutral.N5 else AwoNeutral.N100

/** Redraws what [b] holds under this element, blurred. Clip first. */
@Composable
fun Modifier.blurBehind(b: Backdrop?, blur: Dp, filter: ColorFilter? = null, ground: Color = AwoNeutral.N3): Modifier {
    val own = rememberGraphicsLayer()
    var pos by remember { mutableStateOf(Offset.Zero) }
    if (b == null) return this
    return onGloballyPositioned { pos = it.positionInRoot() }.drawBehind {
        val px = blur.toPx()
        own.renderEffect = BlurEffect(px, px, TileMode.Clamp)
        own.colorFilter = filter
        own.record {
            drawRect(ground)
            translate(b.origin.x - pos.x, b.origin.y - pos.y) { drawLayer(b.layer) }
        }
        drawLayer(own)
    }
}

/**
 * The one dark glass over photos: blur 16, brightness 92 %, a graphite tint that rises with the
 * lightness of the photo, a 165° sheen and a 1 dp inner edge. Milky glass is for bright photos.
 */
@Composable
fun Modifier.glass(shape: Shape = Pill, kind: GlassKind = if (LocalMilky.current) GlassKind.Milky else GlassKind.Dark): Modifier {
    val b = LocalBackdrop.current
    val blur = if (kind == GlassKind.Dark) 16.dp else 18.dp
    val tint = if (b == null) .56f else (.26f + (b.lightness - .3f).coerceIn(0f, .5f) / .5f * .30f)
    val filter = remember(kind) {
        ColorFilter.colorMatrix(ColorMatrix().apply {
            setToSaturation(1.15f)
            if (kind == GlassKind.Dark) timesAssign(ColorMatrix().apply { setToScale(.92f, .92f, .92f, 1f) })
        })
    }
    return clip(shape)
        .blurBehind(b, blur, filter)
        .drawBehind {
            if (kind == GlassKind.Dark) {
                drawRect(Color(0xFF121212).copy(alpha = tint))
                drawRect(cssGradient(165f, 0f to Color.White.copy(alpha = .16f), .6f to Color.White.copy(alpha = .04f), 1f to Color.White.copy(alpha = .10f)))
            } else {
                drawRect(cssGradient(165f, 0f to Color.White.copy(alpha = .80f), .6f to Color.White.copy(alpha = .62f), 1f to Color.White.copy(alpha = .72f)))
            }
        }
        .border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = if (kind == GlassKind.Dark) .62f else 1f), Color.White.copy(alpha = if (kind == GlassKind.Dark) .38f else .75f))), shape)
}

// ---------------------------------------------------------------- the rainbow rim

/** How strong the rim is on each kind of floating surface. */
enum class RimKind(val edge: Float, val glow: Float, val glowWidth: Dp, val glowBlur: Dp) {
    Sheet(.80f, .50f, 6.dp, 7.dp), Card(.60f, .32f, 5.dp, 6.dp), Dock(.45f, .22f, 6.dp, 7.dp),
}

/** Rest: still. Work: one lap every 6 s. Done: eases to rest and flashes once. */
enum class RimState { Rest, Work, Done }

private val rimColors = intArrayOf(
    0x12FFFFFF, 0x12FFFFFF, 0x00FFFFFF, 0xCCFF7AD9.toInt(), 0xD98FD8FF.toInt(), 0xB3FFF48A.toInt(), 0x00FFF48A,
    0x0DFFFFFF, 0x0DFFFFFF, 0x00FFFFFF, 0x8CFFF48A.toInt(), 0x998FD8FF.toInt(), 0x8CFF7AD9.toInt(), 0x00FF7AD9,
    0x0DFFFFFF, 0x00FFFFFF, 0xB3EEEEEE.toInt(), 0xD98FD8FF.toInt(), 0xCCFF7AD9.toInt(), 0x99FFCF7A.toInt(), 0x00FFCF7A, 0x12FFFFFF, 0x12FFFFFF,
)
private val rimStops = floatArrayOf(
    0f, 64f, 70f, 76f, 82f, 87f, 94f, 104f, 226f, 232f, 238f, 243f, 248f, 254f, 264f, 296f, 301f, 307f, 313f, 318f, 326f, 338f, 360f,
).map { it / 360f }.toFloatArray()

/** How far the dock's bands slip, in degrees seen from its middle: along the top edge, about a button and a half. */
private const val NUDGE = 14f

/**
 * The rainbow light on floating surfaces: sheets, glass cards and the dock, nothing else.
 * [arrives] sweeps it into place once; the dock passes false and gives [nudge] instead: each time it changes, the three
 * bands slip a little way along the edge, towards the side the new section is on, and settle back where they were. The
 * dock passes the open section, so every change of section looks the same: never
 * a full turn, and never one band that follows the section.
 */
fun Modifier.rim(
    kind: RimKind, topRadius: Dp, bottomRadius: Dp = topRadius, state: RimState = RimState.Rest, arrives: Boolean = true,
    nudge: Int = 0,
): Modifier = composed {
    val still = Awo.still
    val angle = remember { Animatable(if (arrives && !still) -110f else 0f) }
    val flash = remember { Animatable(0f) }
    val nudged = remember { intArrayOf(nudge) }
    LaunchedEffect(nudge, still) {
        val side = nudge.compareTo(nudged[0])
        if (side == 0) return@LaunchedEffect
        nudged[0] = nudge
        if (still) return@LaunchedEffect
        // From wherever it is, when sections change quickly. A little glow with it, or so small a movement goes unseen
        launch { flash.animateTo(.35f, tween(200)); flash.animateTo(0f, tween(700)) }
        angle.animateTo(NUDGE * side, tween(280, easing = AwoEasing.standard)); angle.animateTo(0f, tween(620, easing = AwoEasing.standard))
    }
    LaunchedEffect(state, still) {
        if (still) { angle.snapTo(0f); return@LaunchedEffect }
        when (state) {
            RimState.Rest -> if (angle.value != 0f) angle.animateTo(if (angle.value > 0f) 360f else 0f, tween(900)).also { angle.snapTo(0f) }
            RimState.Work -> while (true) { angle.animateTo(angle.value + 360f, tween(6000, easing = LinearEasing)); angle.snapTo(angle.value % 360f) }
            RimState.Done -> {
                angle.animateTo(360f, tween(1100)); angle.snapTo(0f)
                flash.snapTo(1f); flash.animateTo(0f, tween(900))
            }
        }
    }
    drawWithCache {
        val cx = size.width / 2; val cy = size.height / 2
        val shader = SweepGradient(cx, cy, rimColors, rimStops)
        val m = Matrix()
        val rt = topRadius.toPx().coerceAtMost(size.minDimension / 2); val rb = bottomRadius.toPx().coerceAtMost(size.minDimension / 2)
        fun ring(w: Float) = Path().apply {
            val i = w / 2
            addRoundRect(
                RectF(i, i, size.width - i, size.height - i),
                floatArrayOf(rt - i, rt - i, rt - i, rt - i, rb - i, rb - i, rb - i, rb - i), Path.Direction.CW,
            )
        }
        val edgeW = 1.5.dp.toPx(); val glowW = kind.glowWidth.toPx()
        val edgePath = ring(edgeW); val glowPath = ring(glowW); val clip = ring(0f)
        val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = edgeW; this.shader = shader }
        val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = glowW; this.shader = shader
            maskFilter = BlurMaskFilter(kind.glowBlur.toPx(), BlurMaskFilter.Blur.NORMAL)
        }
        onDrawWithContent {
            drawContent()
            m.setRotate(angle.value - 90f, cx, cy)
            shader.setLocalMatrix(m)
            edge.shader = shader; glow.shader = shader
            val f = flash.value
            edge.alpha = (255 * (kind.edge + (1f - kind.edge) * f)).toInt()
            glow.alpha = (255 * (kind.glow + .5f * f)).coerceAtMost(255f).toInt()
            drawIntoCanvas { val c: Canvas = it.nativeCanvas; c.save(); c.clipPath(clip); c.drawPath(glowPath, glow); c.drawPath(edgePath, edge); c.restore() }
        }
    }
}
