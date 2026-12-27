package app.awo.ui.editor

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import app.awo.R
import app.awo.ui.components.AwoSheet
import app.awo.ui.components.GlassCard
import app.awo.ui.components.GlassDot
import app.awo.ui.components.LocalHaptics
import app.awo.ui.components.SheetChip
import app.awo.ui.theme.Awo
import app.awo.ui.theme.AwoSpace
import app.awo.ui.theme.AwoType
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt

/** Every step of this edit on one ruler. The photo follows your finger through them. */
@Composable
internal fun HistorySheet(s: EditSession) {
    val h = LocalHaptics.current
    val c = Awo.c
    val last = s.steps.size - 1
    AwoSheet("History", "Tap a step to go back to it", action = { SheetChip(icon = R.drawable.ic_awo_close, description = "Close history") { s.history = false } }) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            SheetChip("Original", enabled = s.at > 0) { h.mark(); s.goTo(0) }
            SheetChip("We're here", selected = true)
            SheetChip("Latest", enabled = s.at < last) { h.mark(); s.goTo(last) }
        }
        Spacer(Modifier.height(AwoSpace.s4))
        val at by rememberUpdatedState(s.at); val end by rememberUpdatedState(last)
        val ink = c.text1
        Box(
            Modifier.fillMaxWidth().height(62.dp)
                .semantics {
                    contentDescription = "Steps"; stateDescription = "Step ${s.at + 1} of ${s.steps.size}, ${s.steps[s.at].label}"
                    progressBarRangeInfo = ProgressBarRangeInfo(s.at.toFloat(), 0f..last.toFloat().coerceAtLeast(1f), (last - 1).coerceAtLeast(0))
                    setProgress { t -> s.goTo(t.roundToInt()); true }
                }
                .pointerInput(Unit) {
                    val pad = 14.dp.toPx()
                    fun put(x: Float) {
                        if (end == 0) return
                        val i = ((x - pad) / (size.width - 2 * pad) * end).roundToInt().coerceIn(0, end)
                        if (i != at) { h.mark(); s.goTo(i) }
                    }
                    awaitEachGesture {
                        val down = awaitFirstDown(); down.consume()
                        put(down.position.x)
                        while (true) { val e = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break; if (!e.pressed) break; e.consume(); put(e.position.x) }
                    }
                }
                .drawBehind {
                    val d = density; val pad = 14 * d; val dots = 27 * d; val base = size.height - 4 * d
                    val gap = if (last > 0) (size.width - 2 * pad) / last else 0f
                    val every = if (gap > 0f && gap < 9 * d) ceil(9 * d / gap).toInt() else 1
                    for (i in 0..last) {
                        val x = pad + gap * i
                        if (gap >= 4 * d || i % 5 == 0) drawLine(ink.copy(alpha = if (i % 5 == 0) .5f else .22f), Offset(x, base - (if (i % 5 == 0) 16 else 8) * d), Offset(x, base), d)
                        if (i == s.at || i % every != 0 || abs(i - s.at) * gap < 9 * d) continue
                        if (i < s.at) drawCircle(ink, 4 * d, Offset(x, dots)) else drawCircle(ink.copy(alpha = .55f), 3.5f * d, Offset(x, dots), style = Stroke(1.5f * d))
                    }
                    val x = pad + gap * s.at                                  // the needle: here
                    drawCircle(Brush.radialGradient(listOf(ink.copy(alpha = .30f), Color.Transparent), Offset(x, dots), 16 * d), 16 * d, Offset(x, dots))
                    drawRoundRect(ink, Offset(x - d, 0f), Size(2 * d, size.height), CornerRadius(d))
                    drawCircle(ink, 6.5f * d, Offset(x, dots))
                },
        )
        Row(Modifier.fillMaxWidth().padding(AwoSpace.s3), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Every step stays until you leave", style = AwoType.secondary, color = c.text2)
            Text("${s.steps.size}", style = AwoType.numXs.copy(fontSize = AwoType.body.fontSize), color = c.text1)
        }
    }
}

/** Over the photo while the history is open: which step this is, and the way forward again. */
@Composable
internal fun HistoryCard(s: EditSession, modifier: Modifier) {
    val h = LocalHaptics.current
    val ahead = s.steps.size - 1 - s.at
    GlassCard(
        "Step ${s.at + 1} of ${s.steps.size}", s.steps[s.at].label, "${s.at + 1}", "/${s.steps.size}", modifier,
        end = when (ahead) { 0 -> "The latest step"; 1 -> "1 step ahead · Redo"; else -> "$ahead steps ahead · Redo" }, corner = { GlassDot() },
        onClick = if (ahead > 0) ({ h.mark(); s.redo() }) else null,
    )
}
