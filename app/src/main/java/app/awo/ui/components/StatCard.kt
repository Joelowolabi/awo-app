package app.awo.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import app.awo.ui.theme.Awo
import app.awo.ui.theme.AwoRadius
import app.awo.ui.theme.AwoSpace
import app.awo.ui.theme.AwoType
import kotlin.math.min
import kotlin.math.roundToInt

/** One mark of a chart that a finger can rest on: what the number and the footer say while it does. */
data class Mark(val number: String, val foot: String)

/** The four charts of Look detail: bars, a strip of days, a ruler and a share. With nothing to show yet they are an empty track. */
sealed interface StatChart {
    /** One bar a week, as tall as the photos it was used on; the last one is this week. */
    data class Weeks(val counts: List<Int>) : StatChart
    /** Two calendar weeks, Monday first. [today] is the place of today, 0–13. */
    data class Days(val used: Set<Int>, val today: Int) : StatChart
    data class Meter(val value: Float) : StatChart
    data class Units(val done: Int, val total: Int) : StatChart
}

/** One number and one small chart. [quiet] is for a number that has nothing behind it yet. */
@Composable
fun StatCard(
    label: String, @DrawableRes icon: Int, number: String, unit: String?, chart: StatChart, foot: String, modifier: Modifier = Modifier,
    trend: String? = null, marks: List<Mark> = emptyList(), quiet: Boolean = false,
) {
    val c = Awo.c; val still = Awo.still; val h = LocalHaptics.current
    val play = remember { Animatable(if (still) 1f else 0f) }
    LaunchedEffect(Unit) { if (!still) play.animateTo(1f, tween(1300, 120, LinearEasing)) }
    var on by remember { mutableStateOf<Int?>(null) }
    val hold = on?.let { marks.getOrNull(it) }
    val count = number.toIntOrNull()
    // Counts up from zero; the width is fixed by the final number, so nothing beside it moves.
    val shown = hold?.number ?: if (count != null && play.value < 1f) "${(count * ease(min(1f, play.value * 1300f / 700f))).roundToInt()}".padStart(number.length) else number
    Box(
        modifier.height(164.dp).awoSurface(RoundedCornerShape(AwoRadius.xl))
            .clearAndSetSemantics { contentDescription = listOfNotNull(label, number, unit, foot, trend).joinToString(" ") }
            .then(if (marks.isEmpty()) Modifier else Modifier.pointerInput(marks) {
                val slots = if (chart is StatChart.Days) 14 else marks.size
                fun pick(o: Offset) {
                    val i = ((o.x - 18.dp.toPx()) / (size.width - 36.dp.toPx()) * slots).toInt().coerceIn(0, marks.size - 1)
                    if (i != on) { on = i; h.mark() }
                }
                detectDragGesturesAfterLongPress(onDragStart = ::pick, onDragEnd = { on = null }, onDragCancel = { on = null }) { ch, _ -> ch.consume(); pick(ch.position) }
            }),
    ) {
        Text(label, style = AwoType.label.copy(fontWeight = AwoType.body.fontWeight), color = c.text1, modifier = Modifier.padding(start = 18.dp, top = 18.dp))
        Box(Modifier.align(Alignment.TopEnd).padding(12.dp).size(36.dp).background(c.well, CircleShape), contentAlignment = Alignment.Center) { AwoIcon(icon, 17.dp) }
        Row(Modifier.padding(start = 18.dp, top = 44.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(shown, style = AwoType.numM, color = if (quiet) c.text2 else c.text1, maxLines = 1)
            if (unit != null) Text(unit, style = AwoType.secondary, color = c.text2, modifier = Modifier.padding(bottom = 5.dp))
        }
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = 18.dp, end = 18.dp, bottom = 14.dp)) {
            Canvas(Modifier.fillMaxWidth().height(32.dp)) { chart(chart, c.text1, play.value * 1300f, on) }
            Row(Modifier.fillMaxWidth().padding(top = AwoSpace.s3), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(hold?.foot ?: foot, style = AwoType.caption, color = if (hold != null) c.text1 else c.text2, maxLines = 1)
                if (trend != null && hold == null) Text(trend, style = AwoType.caption, color = c.text1, maxLines = 1)
            }
        }
    }
}

private fun ease(t: Float) = 1f - (1f - t) * (1f - t) * (1f - t)

/** How far mark [i] has grown: each starts 22 ms after the one before it. */
private fun grow(ms: Float, i: Int) = ease(((ms - i * 22f) / 420f).coerceIn(0f, 1f))

private fun DrawScope.chart(ch: StatChart, ink: Color, ms: Float, on: Int?) {
    val w = size.width; val ht = size.height; val d = density; val faint = .16f
    fun a(i: Int, base: Float) = if (on == null) base else if (on == i) 1f else base * .35f
    fun pill(x: Float, width: Float, tall: Float, alpha: Float) = drawRoundRect(ink.copy(alpha = alpha), Offset(x, ht - tall), Size(width, tall), CornerRadius(min(width, tall) / 2))
    when (ch) {
        is StatChart.Weeks -> {
            val most = ch.counts.maxOrNull() ?: 0; val n = ch.counts.size
            val bw = 7 * d; val gap = (w - bw) / (n - 1)
            // Every week is a full track, filled as far as it was used. Short stubs for the empty weeks would read as a row of dots.
            ch.counts.forEachIndexed { i, v -> pill(i * gap, bw, ht * grow(ms, i), a(i, faint * .7f)); if (v > 0) pill(i * gap, bw, (ht * v / most * grow(ms, i)).coerceAtLeast(bw), a(i, if (i == n - 1) 1f else .62f)) }
        }
        is StatChart.Days -> {
            val bw = 7 * d; val gap = (w - bw) / 13
            // The days still to come this week are only just there
            for (i in 0..13) pill(i * gap, bw, 22 * d * grow(ms, i), a(i, if (i in ch.used) 1f else if (i <= ch.today) faint else faint * .45f))
        }
        is StatChart.Meter -> {
            val n = 30; val tw = 2 * d; val gap = (w - tw) / (n - 1); val lit = (ch.value * n).roundToInt()
            for (i in 0 until n) pill(i * gap, tw, 22 * d * (.15f + .85f * grow(ms, i)), if (i < lit) 1f else .2f)
        }
        is StatChart.Units -> {
            pill(0f, w, 10 * d, faint)
            if (ch.total > 0 && ch.done > 0) pill(0f, (w * ch.done / ch.total * grow(ms, 4)).coerceAtLeast(10 * d), 10 * d, 1f)
        }
    }
}
