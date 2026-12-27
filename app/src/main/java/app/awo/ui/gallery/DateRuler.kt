package app.awo.ui.gallery

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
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
import app.awo.data.Photo
import app.awo.ui.components.AwoButton
import app.awo.ui.components.AwoSheet
import app.awo.ui.components.Btn
import app.awo.ui.components.LocalHaptics
import app.awo.ui.components.SheetChip
import app.awo.ui.components.SheetHost
import app.awo.ui.theme.Awo
import app.awo.ui.theme.AwoSpace
import app.awo.ui.theme.AwoType
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.math.sqrt

private class DayMark(val day: LocalDate, val count: Int, val styled: Int, val item: Int)

/**
 * The camera roll's date scrubber: one mark per day on a ruler. White marks are days you styled, hollow
 * ones days you didn't; the bigger the mark, the more photos. The grid behind follows your finger.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DateRuler(photos: List<Photo>, entries: List<Entry>, styled: Set<String>, grid: LazyGridState, top: Int, onClose: () -> Unit) {
    val c = Awo.c
    val h = LocalHaptics.current
    val today = remember { LocalDate.now() }
    val marks = remember(entries, styled) {
        val out = ArrayList<DayMark>()
        // Counted by day: small days share a row, so a day's photos needn't follow its header
        val edited = HashMap<LocalDate, Int>()
        for (p in photos) if (p.isAwoCopy || p.baseName in styled) edited[p.day] = (edited[p.day] ?: 0) + 1
        entries.forEachIndexed { i, e ->
            if (e is Entry.Header) out += DayMark(e.day, e.count, edited[e.day] ?: 0, i + 1)       // + 1 for the header block
        }
        out
    }
    if (marks.isEmpty()) { onClose(); return }
    val byDay = remember(marks) { marks.associateBy { it.day } }
    val last = marks.last().day
    val total = ChronoUnit.DAYS.between(last, today).toInt().coerceAtLeast(1)
    val startDay = remember { entries.getOrNull((grid.firstVisibleItemIndex - 1).coerceAtLeast(0))?.day ?: today }
    /** Days back from today, fractional while dragging. */
    var back by remember { mutableFloatStateOf(ChronoUnit.DAYS.between(startDay, today).toFloat().coerceAtLeast(0f)) }
    val day = today.minusDays(back.roundToInt().toLong())
    var picking by remember { mutableStateOf(false) }

    // The nearest day with photos at or before the one under the needle.
    val here = byDay[day] ?: marks.firstOrNull { it.day <= day } ?: marks.last()
    LaunchedEffect(here) { grid.scrollToItem(here.item, -top) }
    fun go(d: LocalDate) { back = ChronoUnit.DAYS.between(d, today).toFloat().coerceIn(0f, total.toFloat()) }

    SheetHost(onClose, scrim = false) { close ->
        AwoSheet("Camera roll", "Scrub to any day", action = { SheetChip(icon = R.drawable.ic_awo_close, description = "Close", onClick = close) }) {
            val exact = byDay[day]
            Column(Modifier.padding(horizontal = AwoSpace.s3, vertical = AwoSpace.s2)) {
                Text(if (exact == null) "No photos" else photoCount(exact.count), style = AwoType.titleM, color = c.text1)
                val date = day.format(DateTimeFormatter.ofPattern("EEE, d MMM yyyy", Locale.getDefault()))
                Text(if (exact != null && exact.styled > 0) "$date · ${exact.styled} styled" else date, style = AwoType.secondary, color = c.text2)
            }
            Row(Modifier.fillMaxWidth().padding(top = AwoSpace.s3), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                val monthBack = day.minusMonths(1)
                SheetChip(monthBack.format(DateTimeFormatter.ofPattern("MMM", Locale.getDefault())), enabled = monthBack >= last.withDayOfMonth(1), description = "Back a month") { h.mark(); go(monthBack) }
                val prevStyled = marks.firstOrNull { it.day < day && it.styled > 0 }
                SheetChip(icon = R.drawable.ic_awo_star, enabled = prevStyled != null, description = "Last day you styled") { prevStyled?.let { h.mark(); go(it.day) } }
                SheetChip("Today", selected = back < .5f) { h.mark(); go(today) }
                SheetChip(icon = R.drawable.ic_awo_calendar, description = "Pick a date") { picking = true }
                val yearBack = day.minusYears(1)
                SheetChip("${day.year}", description = "${day.year}. Back a year", enabled = yearBack >= last.minusMonths(1)) { h.mark(); go(yearBack) }
            }
            Spacer(Modifier.height(AwoSpace.s5))
            val step = 14.dp
            val ink = c.text1
            Box(
                Modifier.fillMaxWidth().height(78.dp).clipToBounds()
                    .semantics {
                        contentDescription = "Days"
                        stateDescription = "${dayLabel(day)}, ${exact?.count ?: 0} photos"
                        progressBarRangeInfo = ProgressBarRangeInfo(total - back, 0f..total.toFloat(), total)
                        setProgress { t -> back = (total - t).coerceIn(0f, total.toFloat()); true }
                    }
                    .pointerInput(total) {
                        val px = step.toPx()
                        awaitEachGesture {
                            val down = awaitFirstDown(); var shown = back.roundToInt()
                            while (true) {
                                val ev = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                if (!ev.pressed) break
                                // Faster drags cover more days, so years are a few swipes away.
                                val dx = ev.position.x - ev.previousPosition.x
                                val speed = 1f + (kotlin.math.abs(dx) / px).coerceAtMost(6f)
                                back = (back + dx / px * speed).coerceIn(0f, total.toFloat()); ev.consume()
                                val now = back.roundToInt()
                                if (now != shown) {
                                    if (today.minusDays(now.toLong()).month != today.minusDays(shown.toLong()).month) h.mark() else h.zero()
                                    shown = now
                                }
                            }
                            back = back.roundToInt().toFloat()
                        }
                    }
                    .drawBehind {
                        val d = density; val px = step.toPx(); val mid = size.width / 2; val base = size.height - 10 * d
                        val span = (mid / px).toInt() + 2; val at = back.roundToInt()
                        val edgeFade = size.width * .14f
                        for (k in (at - span)..(at + span)) {
                            if (k < 0 || k > total) continue
                            val x = mid + (back - k) * px
                            val fade = (minOf(x, size.width - x) / edgeFade).coerceIn(0f, 1f)
                            val dd = today.minusDays(k.toLong())
                            val first = dd.dayOfMonth == 1
                            drawLine(ink.copy(alpha = (if (first) .5f else .22f) * fade), Offset(x, base - (if (first) 16 else 8) * d), Offset(x, base), d)
                            byDay[dd]?.let { m ->
                                val r = (2.5f + sqrt(m.count.toFloat()) * .9f).coerceAtMost(7f) * d
                                val o = Offset(x, base - 30 * d)
                                if (m.styled > 0) drawCircle(ink.copy(alpha = fade), r, o) else drawCircle(ink.copy(alpha = .55f * fade), r - .75f * d, o, style = Stroke(1.5f * d))
                            }
                        }
                        // the needle: now
                        drawRoundRect(Brush.radialGradient(listOf(ink.copy(alpha = .30f), Color.Transparent), Offset(mid, base - 30 * d), 16 * d), Offset(mid - 16 * d, base - 46 * d), Size(32 * d, 32 * d))
                        drawRoundRect(ink, Offset(mid - d, 2 * d), Size(2 * d, size.height - 6 * d), CornerRadius(d))
                        drawCircle(ink, 6.5f * d, Offset(mid, base - 30 * d))
                    },
            )
        }
    }

    if (picking) {
        val s = rememberDatePickerState(initialSelectedDateMillis = day.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli())
        DatePickerDialog(
            onDismissRequest = { picking = false },
            confirmButton = {
                AwoButton("Go to day", {
                    s.selectedDateMillis?.let { go(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
                    picking = false
                }, kind = Btn.Text)
            },
            dismissButton = { AwoButton("Cancel", { picking = false }, kind = Btn.Text) },
        ) { DatePicker(s) }
    }
}
