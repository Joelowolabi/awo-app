package app.awo.ui.gallery

import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import app.awo.ui.theme.AwoLayout
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.awo.R
import app.awo.edit.Look
import app.awo.ui.components.AwoIcon
import app.awo.ui.components.Backdrop
import app.awo.ui.components.FolderPaint
import app.awo.ui.components.FolderScratch
import app.awo.ui.components.Glass
import app.awo.ui.components.LocalHaptics
import app.awo.ui.components.Papers
import app.awo.ui.components.RimKind
import app.awo.ui.components.backdropSource
import app.awo.ui.components.blurBehind
import app.awo.ui.components.folder
import app.awo.ui.components.lexendLight
import app.awo.ui.components.rememberBackdrop
import app.awo.ui.components.rim
import app.awo.ui.theme.Awo
import app.awo.ui.theme.AwoEasing
import app.awo.ui.theme.AwoNeutral
import app.awo.ui.theme.AwoRadius
import app.awo.ui.theme.AwoSpace
import app.awo.ui.theme.AwoType
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

/** Where the folders stand, from the design system's own page: five to the left, the current one, three to the right. */
private val PLACES = arrayOf(
    floatArrayOf(0.686650f, 0.081957f, -31.896774f, -0.241485f, 1.220389f, 98.012903f, -0.000348f, 0.002013f, 1f),
    floatArrayOf(0.695568f, 0.168568f, 8.658065f, -0.249008f, 1.257890f, 99.316129f, -0.000348f, 0.002013f, 1f),
    floatArrayOf(0.704261f, 0.256477f, 49.858065f, -0.255184f, 1.287601f, 96.748387f, -0.000348f, 0.002013f, 1f),
    floatArrayOf(0.712954f, 0.344387f, 91.058065f, -0.260687f, 1.313415f, 92.245161f, -0.000348f, 0.002013f, 1f),
    floatArrayOf(0.721648f, 0.432296f, 132.258065f, -0.264843f, 1.331439f, 83.870968f, -0.000348f, 0.002013f, 1f),
    floatArrayOf(1.469597f, 0.323921f, 157.419355f, -0.321397f, 0.919309f, 97.419355f, 0.001619f, 0.000571f, 1f),
    floatArrayOf(1.424096f, 0.130168f, 263.225806f, -0.252217f, 0.759221f, 101.290323f, 0.002571f, 0.000025f, 1f),
    floatArrayOf(1.468062f, -0.047920f, 316.129032f, -0.212146f, 0.679463f, 94.838710f, 0.002491f, -0.000401f, 1f),
    floatArrayOf(1.097985f, -0.124910f, 364.516129f, -0.212211f, 0.641041f, 95.483871f, 0.001641f, -0.000537f, 1f),
)
private val LIGHT = floatArrayOf(.5f, .68f, .8f, .9f, 1f, 1f, 1f, 1f, 1f)
private const val LEFT = 5
private const val RIGHT = 3

private fun place(pos: Float): FloatArray {
    val x = pos + LEFT; val i = floor(x).toInt().coerceIn(0, PLACES.size - 2); val t = x - i
    return FloatArray(9) { PLACES[i][it] + (PLACES[i + 1][it] - PLACES[i][it]) * t }
}
private fun lightAt(pos: Float): Float { val x = (pos + LEFT).coerceIn(0f, 8f); val i = floor(x).toInt().coerceAtMost(7); return LIGHT[i] + (LIGHT[i + 1] - LIGHT[i]) * (x - i) }

/** The three dots on every folder. */
private class LookGlyph : Drawable() {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun draw(canvas: Canvas) {
        val k = bounds.width() / 24f; val x = bounds.left; val y = bounds.top
        canvas.drawCircle(x + 8.6f * k, y + 6.6f * k, 3.7f * k, p); canvas.drawCircle(x + 15.6f * k, y + 10.2f * k, 3.4f * k, p); canvas.drawCircle(x + 8.2f * k, y + 16.4f * k, 4.3f * k, p)
    }
    override fun setTint(tint: Int) { p.color = tint }
    override fun setAlpha(alpha: Int) { p.alpha = alpha }
    override fun setColorFilter(f: ColorFilter?) { p.colorFilter = f }
    @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/**
 * The gallery's header: the user's looks as glass folders fanned in depth, the current one tallest and
 * closest with its milky card. Swipe sideways to bring another forward; tap the card to open it.
 * Places with no look yet hold clear ghost folders, so the fan keeps its shape from the first look on.
 */
@Composable
fun LookStack(looks: List<Look>, used: Map<String, Int>, current: String?, dim: Boolean = false, onCurrent: (Look) -> Unit, onOpen: (Look) -> Unit) {
    if (looks.isEmpty()) return
    val context = LocalContext.current
    val h = LocalHaptics.current; val still = Awo.still; val scope = rememberCoroutineScope()
    val scratch = remember { FolderScratch() }; val type = remember { lexendLight(context) }; val glyph = remember { LookGlyph() }
    val n = looks.size
    var index by remember(looks.map { it.id }) { mutableIntStateOf(looks.indexOfFirst { it.id == current }.coerceAtLeast(0)) }
    val shift = remember { Animatable(0f) }                         // how far the fan has been pushed, in places
    val look = looks[index.coerceIn(0, n - 1)]
    fun turn(by: Int) { if (n < 2 || by == 0) return; index = ((index + by) % n + n) % n; h.mark(); onCurrent(looks[index]) }
    LaunchedEffect(current) { val i = looks.indexOfFirst { it.id == current }; if (i >= 0 && i != index) index = i }
    fun settle(velocity: Float) {
        scope.launch {
            val by = -(shift.value + velocity).roundToInt().coerceIn(-1, 1)
            if (n > 1 && by != 0) { turn(by); shift.snapTo(shift.value + by) }
            shift.animateTo(0f, spring(if (still) 1f else AwoEasing.springDampingRatio, AwoEasing.springStiffness))
        }
    }
    val right = minOf(RIGHT, (n - 1) / 2); val left = minOf(LEFT, n - 1 - right)
    val backdrop = rememberBackdrop()
    val count = used[look.id] ?: 0

    // Drawn from one edge of the screen to the other, past the gallery's margins
    Column(Modifier.layout { m, c -> val e = AwoLayout.margin.roundToPx(); val p = m.measure(c.copy(minWidth = c.maxWidth + e * 2, maxWidth = c.maxWidth + e * 2)); layout(c.maxWidth, p.height) { p.place(-e, 0) } }.graphicsLayer { alpha = if (dim) .35f else 1f }) {
        Text("Your looks" + if (n > 1) " · swipe to change" else "", style = AwoType.secondary, color = Awo.c.text2, modifier = Modifier.padding(start = 16.dp, top = AwoSpace.s7))
        Box(
            Modifier.fillMaxWidth().height(290.dp).draggable(
                rememberDraggableState { d -> scope.launch { shift.snapTo((shift.value + d / (110 * context.resources.displayMetrics.density) * if (n > 1) 1f else .2f).coerceIn(-1.4f, 1.4f)) } },
                Orientation.Horizontal, onDragStopped = { v -> settle(v / 4000f) },
            ).semantics(mergeDescendants = true) {
                contentDescription = "Your looks. ${look.name}, current, " + if (count == 0) "not used yet" else "used on ${photoCount(count)}"
                if (n > 1) customActions = listOf(CustomAccessibilityAction("Next look") { turn(1); true }, CustomAccessibilityAction("Previous look") { turn(-1); true })
            },
        ) {
            val light = Awo.c.isLight
            Canvas(Modifier.fillMaxSize().backdropSource(backdrop)) {
                drawIntoCanvas { cv ->
                    val c = cv.nativeCanvas
                    c.save(); c.translate(0f, 12 * density); c.scale(density, density)
                    if (light) c.saveLayer(null, Paint())
                    data class Stand(val pos: Float, val look: Look?, val alpha: Float)
                    val s = shift.value; val all = ArrayList<Stand>(12)
                    for (k in -LEFT..RIGHT) if (k < -left || k > right) all += Stand(k.toFloat(), null, if (k < 0) .5f else .7f)
                    for (k in -(left + 1)..(right + 1)) {
                        if (n == 1 && k != 0) continue
                        val pos = k + s
                        // A look leaving one end comes back at the other, so it fades at the ends.
                        val a = (if (n > left + right + 1 || s != 0f) minOf((pos + left + 1).coerceIn(0f, 1f), (right + 1 - pos).coerceIn(0f, 1f)) else if (k < -left || k > right) 0f else 1f)
                        if (a <= .02f) continue
                        all += Stand(pos, looks[((index + k) % n + n) % n], a)
                    }
                    for (f in all.sortedBy { it.pos }) {
                        if (f.look == null) { c.folder(place(f.pos), FolderPaint(Glass.Ghost, 132f, "", "", null, 13f, 19f, 84f, Papers.None, brightness = if (light) .45f else 1f, alpha = f.alpha), type, scratch); continue }
                        val num = "${used[f.look.id] ?: 0}"; val m = place(f.pos)
                        // Near the middle a folder changes from one glass to the other, so both are drawn and cross over.
                        val near = (1.5f - abs(f.pos) * 2f).coerceIn(0f, 1f)
                        if (near < 1f) c.folder(m, if (f.pos < 0) FolderPaint(Glass.Left, 132f, f.look.name, num, glyph, 21f, 24f, 84f, Papers.LinesLeft, -5f to -3f, lightAt(f.pos), f.alpha) else FolderPaint(Glass.Right, 142f, f.look.name, num, glyph, 13f, 19f, 78f, Papers.LinesRight, -12f to -3f, 1f, f.alpha), type, scratch)
                        if (near > 0f) c.folder(m, FolderPaint(Glass.Active, 128f, f.look.name, num, glyph, 13f, 15f, 70f, Papers.LinesLeft, -6f to -2f, 1f, near * f.alpha), type, scratch)
                    }
                    if (light) c.restore()
                    c.restore()
                }
            }
            val shape = RoundedCornerShape(AwoRadius.m)
            Box(
                Modifier.offset(9.7.dp, 39.7.dp).size(192.3.dp, 121.9.dp).rim(RimKind.Card, AwoRadius.m)
                    .milky(shape, backdrop, light).clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Open ${look.name}", role = Role.Button) { onOpen(look) },
            ) {
                Column(Modifier.padding(start = 17.dp, top = 15.dp, end = 12.dp)) {
                    Text(look.name, modifier = Modifier.padding(end = 34.dp), style = AwoType.glassTitle.copy(fontWeight = AwoType.numS.fontWeight), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(if (count == 0) "Not used yet" else "Used on ${photoCount(count)}", style = AwoType.secondary.copy(fontFamily = AwoType.glassTitle.fontFamily, fontWeight = AwoType.numS.fontWeight), color = Color.White.copy(.88f), maxLines = 1, softWrap = false, modifier = Modifier.padding(top = 2.dp))
                }
                AwoIcon(R.drawable.ic_awo_arrow, 18.dp, Color.White, Modifier.align(Alignment.TopEnd).padding(top = 18.dp, end = 18.dp))
                Text(buildAnnotatedString { append("${look.intensity}"); withStyle(SpanStyle(color = Color.White.copy(.45f))) { append("%") } }, style = AwoType.numM.copy(fontSize = 31.sp), color = Color.White, modifier = Modifier.align(Alignment.BottomStart).padding(start = 17.dp, bottom = 17.dp))
                Box(Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 22.dp).size(22.dp).background(Color.White.copy(.85f), RoundedCornerShape(50)), contentAlignment = Alignment.Center) { Box(Modifier.size(7.dp).background(AwoNeutral.N5, RoundedCornerShape(50))) }
            }
        }
    }
}

/** Glass with a white haze to the right of centre and shade under the words, over the folders behind it. */
@Composable
private fun Modifier.milky(shape: RoundedCornerShape, backdrop: Backdrop, light: Boolean): Modifier {
    return clip(shape).blurBehind(backdrop, 8.dp, ground = Awo.c.ground).drawBehind {
        if (light) drawRect(Color(0x99303030))
        drawRect(Brush.linearGradient(listOf(Color.White.copy(.12f), Color.White.copy(.09f)), Offset(size.width, 0f), Offset(0f, size.height)))
        val r = size.width * .62f
        drawRect(Brush.radialGradient(0f to Color.White.copy(.5f), .58f to Color.White.copy(.16f), .9f to Color.Transparent, center = Offset(size.width * .76f, size.height * .62f), radius = r))
        drawRect(Brush.horizontalGradient(0f to Color.Black.copy(.36f), .48f to Color.Black.copy(.14f), .72f to Color.Transparent))
        drawRect(Brush.verticalGradient(0f to Color.Black.copy(.2f), .34f to Color.Transparent))
    }.border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(.5f), Color.White.copy(.3f))), shape)
}
