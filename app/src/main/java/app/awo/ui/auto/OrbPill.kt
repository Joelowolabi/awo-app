package app.awo.ui.auto

import android.graphics.Bitmap
import android.graphics.BlendMode
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.awo.ui.components.AwoButton
import app.awo.ui.components.Btn
import app.awo.ui.looks.slab
import app.awo.ui.theme.Awo
import app.awo.ui.theme.AwoEasing
import app.awo.ui.theme.AwoNeutral
import app.awo.ui.theme.AwoType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * A glass marble with an oil-slick ribbon: the one moving point of colour. Only on things that float and go away,
 * and never two at once. The ribbon turns only while there is work going on.
 */
@Composable
fun Orb(size: Dp, working: Boolean = false, modifier: Modifier = Modifier) {
    val px = with(LocalDensity.current) { size.roundToPx() }; val still = Awo.still
    val body = remember(px) { marble(px, false).asImageBitmap() }; val ribbon = remember(px) { marble(px, true).asImageBitmap() }
    val turn = remember { Animatable(0f) }
    LaunchedEffect(working, still) { if (working && !still) while (true) { turn.animateTo(turn.value + 360f, tween(6000, easing = LinearEasing)); turn.snapTo(turn.value % 360f) } }
    Canvas(modifier.size(size)) {
        drawImage(body)
        rotate(turn.value) { drawImage(ribbon) }
        drawCircle(Color.White.copy(.85f), radius = this.size.minDimension / 2 - 1.dp.toPx(), style = Stroke(2.dp.toPx()))
    }
}

/** The dark glass with its highlight, or only the ribbon, so that can turn by itself. */
private fun marble(s: Int, ribbon: Boolean): Bitmap {
    val out = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888); val c = Canvas(out); val f = s.toFloat(); val p = Paint(Paint.ANTI_ALIAS_FLAG)
    if (!ribbon) {
        p.shader = RadialGradient(f * .7f, f * .4f, f * .74f, intArrayOf(0xFF000000.toInt(), 0xFF000000.toInt(), 0xFF0A1433.toInt(), 0xFF2C4A8C.toInt()), floatArrayOf(0f, .3f, .6f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(f / 2, f / 2, f / 2, p)
        p.shader = RadialGradient(0f, 0f, 1f, 0xD9FFFFFF.toInt(), 0x00FFFFFF, Shader.TileMode.CLAMP).apply { setLocalMatrix(Matrix().apply { setScale(f * .22f, f * .13f); postRotate(-32f); postTranslate(f * .34f, f * .21f) }) }
        c.drawCircle(f / 2, f / 2, f / 2, p); p.shader = null
        return out
    }
    val all = RectF(0f, 0f, f, f); c.saveLayer(all, null); c.rotate(-24f, f / 2, f / 2)
    p.shader = SweepGradient(f / 2, f / 2, intArrayOf(0xFFFF4FC8.toInt(), 0xFFFFB35C.toInt(), 0xFFFFF27A.toInt(), 0xFF5FF5C4.toInt(), 0xFF3AA4FF.toInt(), 0xFF8F6BFF.toInt(), 0xFFFF4FC8.toInt()), floatArrayOf(0f, .18f, .3f, .46f, .62f, .78f, 1f)).apply { setLocalMatrix(Matrix().apply { setRotate(30f, f / 2, f / 2) }) }
    c.drawCircle(f / 2, f / 2, f / 2, p)
    p.blendMode = BlendMode.DST_IN
    p.shader = RadialGradient(0f, 0f, 1f, intArrayOf(0, 0, -1, -1, 0), floatArrayOf(0f, .36f, .52f, .86f, 1f), Shader.TileMode.CLAMP).apply { setLocalMatrix(Matrix().apply { setScale(f * .69f, f * .63f); postTranslate(f * .66f, f * .42f) }) }
    c.drawRect(-f, -f, f * 2, f * 2, p); c.restore()
    p.reset(); p.isAntiAlias = true; p.style = Paint.Style.STROKE; p.strokeWidth = f * .1f; p.color = 0x73E1EEFF; p.maskFilter = BlurMaskFilter(f * .08f, BlurMaskFilter.Blur.NORMAL); c.drawCircle(f / 2, f / 2, f * .47f, p)
    return out
}

private val PillShape = RoundedCornerShape(32.dp)

/**
 * One passing message about Auto-style (surface 4O). The orb rises first, then the pill stretches out of it. Its glass takes its
 * colour from [photo]. It goes after six seconds or with a swipe down, but stays while it is [working].
 */
@Composable
fun OrbPill(small: String, big: String, photo: ImageBitmap?, working: Boolean, modifier: Modifier = Modifier, action: String? = null, onAction: () -> Unit = {}, onGone: () -> Unit) {
    val still = Awo.still; val scope = rememberCoroutineScope()
    val rise = remember { Animatable(0f) }; val open = remember { Animatable(if (still) 1f else 0f) }; val flash = remember { Animatable(0f) }; val drop = remember { Animatable(0f) }
    LaunchedEffect(Unit) { rise.animateTo(1f, tween(if (still) 150 else 240, easing = AwoEasing.decelerate)); if (!still) open.animateTo(1f, tween(560, easing = AwoEasing.standard)) }
    suspend fun leave() { if (still) rise.animateTo(0f, tween(150)) else drop.animateTo(1f, tween(260, easing = AwoEasing.accelerate)); onGone() }
    LaunchedEffect(working, big) {
        if (working) return@LaunchedEffect
        if (!still) { delay(700); flash.snapTo(1f); flash.animateTo(0f, tween(900)) }
        delay(if (still) 6_000 else 4_400); leave()
    }
    BoxWithConstraints(modifier.fillMaxWidth().height(64.dp)) {
        val full = maxWidth; val d = LocalDensity.current
        val glass by produceState<ImageBitmap?>(null, photo, full) { value = photo?.let { withContext(Dispatchers.Default) { slab(it.asAndroidBitmap(), with(d) { full.roundToPx() }, with(d) { 64.dp.roundToPx() }, d.density, 32f, .35f).asImageBitmap() } } }
        Box(
            Modifier.width(64.dp + (full - 64.dp) * open.value).height(64.dp)
                .graphicsLayer { alpha = rise.value * (1 - drop.value); translationY = (1 - rise.value) * 22.dp.toPx() + drop.value * 40.dp.toPx() }
                .pointerInput(Unit) { var sum = 0f; detectVerticalDragGestures(onDragStart = { sum = 0f }, onDragEnd = { if (sum > 40) scope.launch { leave() } }) { ch, y -> sum += y; ch.consume() } }
                .clip(PillShape).background(AwoNeutral.N5).semantics { liveRegion = LiveRegionMode.Polite },
        ) {
            glass?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
            Box(Modifier.fillMaxSize().border(1.dp, Brush.linearGradient(0f to Color.White.copy(.7f), .35f to Color.White.copy(.24f), .75f to Color.White.copy(.18f), 1f to Color.White.copy(.45f)), PillShape))
            Box(Modifier.fillMaxSize().border(2.dp, Color.White.copy(flash.value * .9f), PillShape))
            Orb(50.dp, working, Modifier.align(Alignment.CenterStart).offset(x = 7.dp))
            Column(Modifier.align(Alignment.CenterStart).padding(start = 70.dp, end = if (action != null) 110.dp else 20.dp).alpha(((open.value - .5f) * 2).coerceIn(0f, 1f))) {
                Text(small, style = AwoType.caption, color = Color.White.copy(.82f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(big, style = AwoType.glassTitle.copy(fontSize = 17.sp), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (action != null && open.value > .9f) AwoButton(action, onAction, Modifier.align(Alignment.CenterEnd).padding(end = 8.dp), Btn.Primary, compact = true)
        }
    }
}
