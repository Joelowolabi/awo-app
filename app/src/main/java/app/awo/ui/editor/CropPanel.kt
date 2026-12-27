package app.awo.ui.editor

import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.awo.R
import app.awo.edit.Aspect
import app.awo.edit.Crop
import app.awo.edit.Geometry
import app.awo.ui.components.AwoButton
import app.awo.ui.components.AwoSheet
import app.awo.ui.components.LocalHaptics
import app.awo.ui.components.RimState
import app.awo.ui.components.SheetChip
import app.awo.ui.theme.Awo
import app.awo.ui.theme.AwoNeutral
import app.awo.ui.theme.AwoSpace
import app.awo.ui.theme.AwoType
import kotlin.math.abs
import kotlin.math.roundToInt

/** The whole photo with the crop frame on top. Drag a corner or an edge to resize, the middle to move. */
@Composable
internal fun CropStage(s: EditSession, modifier: Modifier) {
    val h = LocalHaptics.current
    val img = s.preview ?: return
    var busy by remember { mutableStateOf(false) }
    val g by rememberUpdatedState(s.recipe.geometry)
    val (sw, sh) = s.size
    BoxWithConstraints(modifier.padding(horizontal = 18.dp), contentAlignment = Alignment.Center) {
        val (fw, fh) = g.frame(sw, sh)
        val k = minOf(constraints.maxWidth.toFloat() / fw, constraints.maxHeight.toFloat() / fh)
        val w = fw * k; val ht = fh * k
        val d = LocalDensity.current
        Image(
            img, "Photo being cropped", contentScale = ContentScale.FillBounds,
            modifier = Modifier.requiredSize(with(d) { w.toDp() }, with(d) { ht.toDp() }).graphicsLayer { rotationZ = g.angle },
        )
        Box(
            Modifier.fillMaxSize()
                .semantics { contentDescription = "Crop frame"; stateDescription = "${(g.crop.w * 100).roundToInt()} by ${(g.crop.h * 100).roundToInt()} percent of the photo" }
                .pointerInput(sw, sh) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        val start = g; val c = start.crop
                        val (aw, ah) = start.frame(sw, sh)
                        val q = minOf(size.width.toFloat() / aw, size.height.toFloat() / ah)
                        val pw = aw * q; val ph = ah * q
                        val reach = 28.dp.toPx()
                        val x = down.position.x - (size.width - pw) / 2; val y = down.position.y - (size.height - ph) / 2
                        if (x < c.l * pw - reach || x > c.r * pw + reach || y < c.t * ph - reach || y > c.b * ph + reach) return@awaitEachGesture
                        val nearL = abs(x - c.l * pw) < reach; val nearR = abs(x - c.r * pw) < reach; val nearT = abs(y - c.t * ph) < reach; val nearB = abs(y - c.b * ph) < reach
                        val dx = if (nearL && (!nearR || x < (c.l + c.r) / 2 * pw)) -1 else if (nearR) 1 else 0
                        val dy = if (nearT && (!nearB || y < (c.t + c.b) / 2 * ph)) -1 else if (nearB) 1 else 0
                        down.consume(); h.mark(); busy = true
                        var good = start
                        while (true) {
                            val e = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            if (!e.pressed) break
                            e.consume()
                            val mx = (e.position.x - down.position.x) / pw; val my = (e.position.y - down.position.y) / ph
                            val want = start.copy(crop = dragged(start, dx, dy, mx, my, 72.dp.toPx() / pw, 72.dp.toPx() / ph, aw.toFloat() / ah))
                            // Follow the finger as far as the photo goes. Straightened photos have slanted edges, so feel for them.
                            good = if (want.fits(sw, sh)) want else {
                                var lo = 0f; var hi = 1f
                                repeat(12) { val m = (lo + hi) / 2; if (good.copy(crop = mix(good.crop, want.crop, m)).fits(sw, sh)) lo = m else hi = m }
                                good.copy(crop = mix(good.crop, want.crop, lo))
                            }
                            s.change(good)
                        }
                        busy = false
                        s.commit("Crop", "crop")
                    }
                }
                .drawBehind {
                    val ox = (size.width - w) / 2; val oy = (size.height - ht) / 2; val u = density
                    val r = Rect(ox + g.crop.l * w, oy + g.crop.t * ht, ox + g.crop.r * w, oy + g.crop.b * ht)
                    val out = Color.Black.copy(.55f); val m = 400 * u
                    drawRect(out, Offset(-m, -m), Size(size.width + 2 * m, r.top + m)); drawRect(out, Offset(-m, r.bottom), Size(size.width + 2 * m, size.height + m - r.bottom))
                    drawRect(out, Offset(-m, r.top), Size(r.left + m, r.height)); drawRect(out, Offset(r.right, r.top), Size(size.width + m - r.right, r.height))
                    if (busy) for (i in 1..2) {
                        drawLine(Color.White.copy(.45f), Offset(r.left + r.width * i / 3, r.top), Offset(r.left + r.width * i / 3, r.bottom), u)
                        drawLine(Color.White.copy(.45f), Offset(r.left, r.top + r.height * i / 3), Offset(r.right, r.top + r.height * i / 3), u)
                    }
                    drawRect(Color.White, r.topLeft, r.size, style = Stroke(1.5f * u))
                    val t = 4 * u; val l = 22 * u; val cr = CornerRadius(2 * u)
                    for (right in listOf(false, true)) for (low in listOf(false, true)) {
                        val px = if (right) r.right + t / 2 else r.left - t / 2; val py = if (low) r.bottom + t / 2 else r.top - t / 2
                        drawRoundRect(Color.White, Offset(if (right) px - l else px, if (low) py - t else py), Size(l, t), cr)
                        drawRoundRect(Color.White, Offset(if (right) px - t else px, if (low) py - l else py), Size(t, l), cr)
                    }
                },
        )
    }
}

private fun mix(a: Crop, b: Crop, t: Float) = Crop(a.l + (b.l - a.l) * t, a.t + (b.t - a.t) * t, a.r + (b.r - a.r) * t, a.b + (b.b - a.b) * t)

/**
 * The crop after dragging side [dx] / [dy] (or the whole frame when both are 0) by [mx], [my] of the photo.
 * [frame] is the photo's width over height.
 */
internal fun dragged(g: Geometry, dx: Int, dy: Int, mx: Float, my: Float, leastW: Float, leastH: Float, frame: Float): Crop {
    val c = g.crop
    if (dx == 0 && dy == 0) {
        val x = mx.coerceIn(-c.l, 1 - c.r); val y = my.coerceIn(-c.t, 1 - c.b)
        return Crop(c.l + x, c.t + y, c.r + x, c.b + y)
    }
    val minW = minOf(leastW, c.w); val minH = minOf(leastH, c.h)
    if (g.aspect == Aspect.Free) return Crop(
        if (dx < 0) (c.l + mx).coerceIn(0f, c.r - minW) else c.l, if (dy < 0) (c.t + my).coerceIn(0f, c.b - minH) else c.t,
        if (dx > 0) (c.r + mx).coerceIn(c.l + minW, 1f) else c.r, if (dy > 0) (c.b + my).coerceIn(c.t + minH, 1f) else c.b,
    )
    // A fixed shape grows from the opposite corner, or from the middle of the opposite side.
    val shape = c.w / c.h                                                  // width over height, in parts of the photo
    val growX = dx * mx; val growY = dy * my * shape
    val midX = (c.l + c.r) / 2; val midY = (c.t + c.b) / 2
    val roomX = when (dx) { -1 -> c.r; 1 -> 1 - c.l; else -> 2 * minOf(midX, 1 - midX) }
    val roomY = when (dy) { -1 -> c.b; 1 -> 1 - c.t; else -> 2 * minOf(midY, 1 - midY) }
    val least = maxOf(minW, minH * shape).coerceAtMost(c.w)
    val w = (c.w + if (dx == 0) growY else if (dy == 0 || abs(growX) > abs(growY)) growX else growY).coerceIn(least, maxOf(least, minOf(roomX, roomY * shape)))
    val ht = w / shape
    val l = when (dx) { -1 -> c.r - w; 1 -> c.l; else -> midX - w / 2 }; val t = when (dy) { -1 -> c.b - ht; 1 -> c.t; else -> midY - ht / 2 }
    return Crop(l, t, l + w, t + ht)
}

@Composable
internal fun CropSheet(s: EditSession, rim: RimState) {
    val h = LocalHaptics.current
    val g = s.recipe.geometry
    val (w, ht) = s.size
    val out = g.outputSize(w, ht)
    AwoSheet("Crop", "${out.first} × ${out.second}", rim = rim, action = { if (g.changed > 0) SheetChip("${g.changed} changed") }) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(AwoSpace.s3)) {
            Aspect.entries.forEach { a ->
                val icon = when (a) {
                    Aspect.Free -> R.drawable.ic_awo_ratio_free; Aspect.Original -> null; Aspect.Square -> R.drawable.ic_awo_ratio_1x1; Aspect.FourFive -> R.drawable.ic_awo_ratio_4x5
                    Aspect.ThreeFour -> R.drawable.ic_awo_ratio_3x4; Aspect.NineSixteen -> R.drawable.ic_awo_ratio_9x16; Aspect.SixteenNine -> R.drawable.ic_awo_ratio_16x9
                }
                SheetChip(a.label, icon, selected = g.aspect == a) { h.mark(); s.change(g.withAspect(a, w, ht)); s.commit(if (a == Aspect.Free) "Crop" else "Crop ${a.label}", "crop") }
            }
        }
        Spacer(Modifier.height(AwoSpace.s5))
        Dial(g.angle, { s.change(s.recipe.geometry.straightened(it, w, ht)) }) { s.commit("Straighten ${degrees(s.recipe.geometry.angle)}", "straighten") }
        Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(AwoSpace.s4)) {
            AwoButton("Rotate", { h.mark(); s.change(s.recipe.geometry.turned()); s.commit("Rotate") }, Modifier.weight(1f), compact = true, icon = R.drawable.ic_awo_rotate)
            AwoButton("Flip", { h.mark(); s.change(s.recipe.geometry.mirrored()); s.commit("Flip") }, Modifier.weight(1f), compact = true, icon = R.drawable.ic_awo_flip)
            AwoButton("Reset", { h.confirm(); s.change(Geometry()); s.commit("Reset crop") }, Modifier.weight(1f), compact = true, enabled = !g.isIdentity)
        }
    }
}

private fun degrees(a: Float): String {
    val t = (a * 10).roundToInt(); val n = abs(t)
    return (if (t > 0) "+" else if (t < 0) "−" else "") + (if (n % 10 == 0) "${n / 10}" else "${n / 10}.${n % 10}") + "°"
}

/** The straighten dial: a ruler that moves under a fixed needle, 9 dp for each degree. */
@Composable
private fun Dial(angle: Float, onChange: (Float) -> Unit, onDone: () -> Unit) {
    val h = LocalHaptics.current
    val now by rememberUpdatedState(angle); val change by rememberUpdatedState(onChange); val done by rememberUpdatedState(onDone)
    var lastTap by remember { mutableLongStateOf(0L) }
    val ink = Awo.c.text1
    Text(degrees(angle), style = AwoType.numXs, color = ink, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
    Box(
        Modifier.fillMaxWidth().height(56.dp).clipToBounds()
            .semantics {
                contentDescription = "Straighten"; stateDescription = "${degrees(angle).dropLast(1)} degrees"
                progressBarRangeInfo = ProgressBarRangeInfo(angle, -45f..45f, 179)
                setProgress { t -> change((t * 2).roundToInt() / 2f); done(); true }
            }
            .pointerInput(Unit) {
                val px = 9.dp.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown()
                    var a = now; var moved = false; var tick = a.roundToInt()
                    while (true) {
                        val e = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        if (!e.pressed) break
                        if (!moved && abs(e.position.x - down.position.x) < viewConfiguration.touchSlop) continue
                        if (moved) a = (a - (e.position.x - e.previousPosition.x) / px).coerceIn(-45f, 45f)
                        moved = true; e.consume()
                        val shown = if (abs(a) < .35f) 0f else (a * 10).roundToInt() / 10f          // settles on level
                        if (shown.roundToInt() != tick) { tick = shown.roundToInt(); if (tick == 0) h.zero() else if (tick % 5 == 0) h.mark() }
                        if (shown != now) change(shown)
                    }
                    if (moved) done() else if (down.uptimeMillis - lastTap < 320) { h.confirm(); change(0f); done() }
                    lastTap = if (moved) 0 else down.uptimeMillis
                }
            }
            .drawBehind {
                val d = density; val step = 9 * d; val cx = size.width / 2; val top = 12 * d
                for (i in -45..45) {
                    val x = cx + (i - angle) * step
                    if (x < -step || x > size.width + step) continue
                    val long = i % 5 == 0; val near = 1f - (abs(x - cx) / (size.width / 2)).coerceIn(0f, 1f)
                    drawLine(ink.copy(alpha = (if (long) .75f else .32f) * (.15f + .85f * near)), Offset(x, top + if (long) 0f else 6 * d), Offset(x, top + 24 * d), if (i == 0) 2 * d else d)
                }
                drawRoundRect(AwoNeutral.N100, Offset(cx - 1.25f * d, 2 * d), Size(2.5f * d, 44 * d), CornerRadius(2 * d))
            },
    )
}
