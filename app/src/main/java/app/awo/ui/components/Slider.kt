package app.awo.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.awo.ui.theme.Awo
import app.awo.ui.theme.AwoDuration
import app.awo.ui.theme.AwoNeutral
import app.awo.ui.theme.AwoState
import kotlin.math.abs
import kotlin.math.roundToInt

/** A value with its real minus sign and an explicit plus: "+12", "−20", "0". */
fun signed(v: Int): String = when { v > 0 -> "+$v"; v < 0 -> "−${-v}"; else -> "0" }

/**
 * The ruler slider: a hairline with end ticks, a lit bar from the resting point, and a glowing ring thumb.
 * Drag anywhere on it (relative, so the thumb never jumps). Pull the finger down or up while dragging for
 * quarter speed. Snaps within 3 points of zero with a tick. Double-tap returns to the default.
 */
@Composable
fun RulerSlider(
    value: Int, onChange: (Int) -> Unit, label: String, modifier: Modifier = Modifier,
    range: IntRange = -100..100, default: Int = 0, enabled: Boolean = true,
    /** Paints the line itself, for hue sliders. */
    track: Brush? = null,
    /** Fills the thumb with the colour it has reached, for colour sliders. */
    fill: Color? = null,
    onStart: () -> Unit = {}, onDone: () -> Unit = {},
) {
    val h = LocalHaptics.current
    val now by rememberUpdatedState(value)
    val change by rememberUpdatedState(onChange)
    val start by rememberUpdatedState(onStart)
    val done by rememberUpdatedState(onDone)
    var dragging by remember { mutableStateOf(false) }
    var lastTap by remember { mutableLongStateOf(0L) }
    val thumb by animateFloatAsState(if (dragging) 32f else 26f, tween(AwoDuration.quick), label = "thumb")
    // The halo is faint at rest and lights fully only under the finger, so a row of sliders doesn't glare.
    val lit by animateFloatAsState(if (dragging) 1f else 0f, tween(AwoDuration.quick), label = "lit")
    val light = Awo.c.isLight
    val ink = if (light) AwoNeutral.N5 else AwoNeutral.N100
    val span = (range.last - range.first).toFloat()
    val signedRange = range.first < 0

    Box(
        modifier
            .fillMaxWidth().height(48.dp)
            .alpha(if (enabled) 1f else AwoState.disabledOpacity)
            .semantics {
                contentDescription = label
                stateDescription = if (signedRange) signed(value) else "$value"
                progressBarRangeInfo = ProgressBarRangeInfo(value.toFloat(), range.first.toFloat()..range.last.toFloat())
                if (!enabled) disabled()
                setProgress { t -> change(t.roundToInt().coerceIn(range)); done(); true }
            }
            .then(if (!enabled) Modifier else Modifier.pointerInput(range, default) {
                val inset = 13.dp.toPx()
                val fine = 56.dp.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val t = down.uptimeMillis
                    var over = 0f
                    val drag = awaitHorizontalTouchSlopOrCancellation(down.id) { c, o -> c.consume(); over = o }
                    if (drag == null) {
                        if (currentEvent.changes.none { it.pressed }) {
                            if (t - lastTap < 320) { h.confirm(); start(); change(default); done(); lastTap = 0 } else lastTap = t
                        }
                        return@awaitEachGesture
                    }
                    lastTap = 0
                    dragging = true; start()
                    var raw = now.toFloat() + over / (size.width - inset * 2) * span
                    var shown = now
                    fun push() {
                        raw = raw.coerceIn(range.first.toFloat(), range.last.toFloat())
                        var v = raw.roundToInt()
                        if (signedRange && abs(v) <= 3) v = 0
                        if (v != shown) {
                            if (signedRange && v == 0) h.zero()
                            if (v == range.first || v == range.last) h.rangeEnd()
                            shown = v; change(v)
                        }
                    }
                    push()
                    while (true) {
                        val e = awaitPointerEvent()
                        val c = e.changes.firstOrNull { it.id == down.id } ?: break
                        if (!c.pressed) break
                        val speed = if (abs(c.position.y - down.position.y) > fine) .25f else 1f
                        raw += (c.position.x - c.previousPosition.x) / (size.width - inset * 2) * span * speed
                        c.consume(); push()
                    }
                    dragging = false; done()
                }
            })
            .drawBehind {
                val d = density; val cy = size.height / 2
                val pad = 13.dp.toPx(); val w = size.width - pad * 2
                fun x(v: Int) = pad + (v - range.first) / span * w
                if (track != null) {
                    drawRoundRect(track, Offset(pad - 2 * d, cy - 3 * d), Size(w + 4 * d, 6 * d), CornerRadius(3 * d))
                    if (signedRange) drawLine(ink.copy(alpha = .55f), Offset(x(0), cy + 7 * d), Offset(x(0), cy + 11 * d), d)
                }
                else {
                    drawLine(ink.copy(alpha = .26f), Offset(pad, cy), Offset(pad + w, cy), d)
                    drawLine(ink.copy(alpha = .40f), Offset(pad, cy - 4.5f * d), Offset(pad, cy + 4.5f * d), d)
                    drawLine(ink.copy(alpha = .40f), Offset(pad + w, cy - 4.5f * d), Offset(pad + w, cy + 4.5f * d), d)
                    val origin = if (signedRange) 0 else range.first
                    if (signedRange) drawLine(ink.copy(alpha = .55f), Offset(x(0), cy - 8 * d), Offset(x(0), cy + 8 * d), d)
                    else if (default != range.first) drawRoundRect(if (light) AwoNeutral.N69 else AwoNeutral.N96, Offset(x(default) - 10 * d, cy - 4 * d), Size(20 * d, 8 * d), CornerRadius(3 * d))
                    val a = x(origin); val b = x(value)
                    drawRoundRect(ink.copy(alpha = .75f), Offset(minOf(a, b), cy - 3 * d), Size(abs(b - a), 6 * d), CornerRadius(3 * d))
                }
                val c = Offset(x(value), cy); val r = thumb / 2 * d; val ring = (if (dragging) 9f else 7f) * d
                val halo = r + (12 + 10 * lit) * d
                if (!light && enabled) drawCircle(Brush.radialGradient((r * .7f) / halo to Color.White.copy(.15f + .21f * lit), (r + 5 * d) / halo to Color.White.copy(.07f + .13f * lit), 1f to Color.Transparent, center = c, radius = halo), halo, c)
                if (fill != null) { drawCircle(Color.White, r, c); drawCircle(fill, r - 3 * d, c) } else {
                    drawCircle(if (light) AwoNeutral.N100 else AwoNeutral.N0, r, c)
                    drawCircle(ink, r - ring / 2, c, style = Stroke(ring))
                }
            },
    )
}

/** The small read-only bar under a neighbouring value: where it sits between its ends. */
@Composable
fun MiniBar(value: Int, range: IntRange = -100..100, modifier: Modifier = Modifier, ink: Color = Awo.c.text1) {
    Box(modifier.fillMaxWidth().height(10.dp).drawBehind {
        val d = density; val cy = size.height / 2
        drawLine(ink.copy(alpha = .22f), Offset(0f, cy), Offset(size.width, cy), d)
        for (x in listOf(d / 2, size.width - d / 2)) drawLine(ink.copy(alpha = .35f), Offset(x, cy - 4.5f * d), Offset(x, cy + 4.5f * d), d)
        val span = (range.last - range.first).toFloat()
        fun x(v: Int) = (v - range.first) / span * size.width
        val a = x(if (range.first < 0) 0 else range.first); val b = x(value)
        val lo = minOf(a, b); val len = maxOf(abs(b - a), 10 * d)
        drawRoundRect(ink, Offset(lo.coerceAtMost(size.width - len), cy - 2.5f * d), Size(len, 5 * d), CornerRadius(3 * d))
    })
}

/** Hue line for tint sliders: the colour controls are the one place the interface shows colour. */
val HueTrack = Brush.horizontalGradient((0..12).map { Color.hsv(it * 30f % 360f, .72f, .92f) })
