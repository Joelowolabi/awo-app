package app.awo.ui.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.awo.edit.Band
import app.awo.edit.Curves
import app.awo.edit.Hsl
import app.awo.edit.Param
import app.awo.edit.Tables
import app.awo.edit.ToneCurve
import app.awo.ui.components.LocalHaptics
import app.awo.ui.components.Pill
import app.awo.ui.components.RulerSlider
import app.awo.ui.components.SheetChip
import app.awo.ui.components.awoPress
import app.awo.ui.components.signed
import app.awo.ui.theme.Awo
import app.awo.ui.theme.AwoNeutral
import app.awo.ui.theme.AwoRadius
import app.awo.ui.theme.AwoSpace
import app.awo.ui.theme.AwoType
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/** A slider's name on the left and its value on the right, as the colour panels draw them. */
@Composable
internal fun Reading(label: String, value: String, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = AwoType.secondary, color = Awo.c.text2)
        Text(value, style = AwoType.numXs.copy(fontSize = 17.sp), color = Awo.c.text1)
    }
}

// ---------------------------------------------------------------- tone curve

private enum class Channel(val label: String, val dot: Color?) { Master("Master", null), Red("Red", Color(0xFFFF5F57)), Green("Green", Color(0xFF5BD66A)), Blue("Blue", Color(0xFF4F8DFF)) }

private fun Curves.of(c: Channel) = when (c) { Channel.Master -> master; Channel.Red -> red; Channel.Green -> green; Channel.Blue -> blue }
private fun Curves.with(c: Channel, t: ToneCurve) = when (c) { Channel.Master -> copy(master = t); Channel.Red -> copy(red = t); Channel.Green -> copy(green = t); Channel.Blue -> copy(blue = t) }

@Composable
internal fun CurvePanel(s: EditSession) {
    val h = LocalHaptics.current
    var channel by rememberSaveable { mutableStateOf(Channel.Master) }
    var active by remember(channel) { mutableIntStateOf(-1) }
    val curve = s.edit.curves.of(channel)
    if (active >= curve.points.size) active = -1
    fun set(t: ToneCurve) = s.change(s.edit.copy(curves = s.edit.curves.with(channel, t)))
    fun done() = s.did(if (channel == Channel.Master) "Curve" else "${channel.label} curve", "curve$channel")

    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(AwoSpace.s3)) {
            Channel.entries.forEach { c ->
                SheetChip(c.label, selected = c == channel, dot = c.dot, marked = !s.edit.curves.of(c).isLine) { h.mark(); channel = c }
            }
        }
        Spacer(Modifier.height(AwoSpace.s3))
        val now by rememberUpdatedState(curve)
        val put by rememberUpdatedState(::set)
        val end by rememberUpdatedState(::done)
        var lastTap by remember { mutableLongStateOf(0L) }
        Canvas(
            Modifier.fillMaxWidth().height(206.dp)
                .semantics {
                    contentDescription = "${channel.label} tone curve"
                    stateDescription = if (curve.isLine) "No change" else "${curve.points.size} points"
                    customActions = listOf(
                        CustomAccessibilityAction("Lift the midtones") { set(nudge(now, 128, 12)); done(); true },
                        CustomAccessibilityAction("Lower the midtones") { set(nudge(now, 128, -12)); done(); true },
                        CustomAccessibilityAction("Reset this curve") { set(ToneCurve()); done(); true },
                    )
                }
                .pointerInput(channel) {
                    val inset = 8.dp.toPx(); val reach = 22.dp.toPx(); val off = 30.dp.toPx()
                    val w = size.width - inset * 2; val ht = size.height - inset * 2 - 14.dp.toPx()
                    fun at(p: Pair<Int, Int>) = Offset(inset + p.first / 255f * w, inset + (1 - p.second / 255f) * ht)
                    awaitEachGesture {
                        val down = awaitFirstDown(); down.consume()
                        var pts = now.points
                        var i = pts.indices.minByOrNull { (at(pts[it]) - down.position).getDistance() }!!
                        val near = (at(pts[i]) - down.position).getDistance() < reach
                        val t = down.uptimeMillis
                        var fresh = false
                        if (!near) {
                            if (pts.size >= ToneCurve.MAX_POINTS) { h.refused(); return@awaitEachGesture }
                            val x = ((down.position.x - inset) / w * 255).roundToInt().coerceIn(0, 255)
                            if (pts.any { abs(it.first - x) < 6 }) return@awaitEachGesture
                            val y = ((1 - (down.position.y - inset) / ht) * 255).roundToInt().coerceIn(0, 255)
                            pts = (pts + (x to y)).sortedBy { it.first }; i = pts.indexOfFirst { it.first == x }; fresh = true
                            h.mark(); put(ToneCurve(pts))
                        } else if (t - lastTap < 320 && active == i) {       // double-tap a point to take it away
                            lastTap = 0
                            put(if (i == 0 || i == pts.size - 1) ToneCurve(pts.toMutableList().also { it[i] = if (i == 0) 0 to 0 else 255 to 255 }) else ToneCurve(pts - pts[i]))
                            h.confirm(); active = -1; end(); return@awaitEachGesture
                        }
                        active = i; lastTap = t
                        val grab = at(pts[i]) - down.position
                        var gone = false; var moved = fresh
                        while (true) {
                            val e = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            if (!e.pressed) break
                            e.consume()
                            val p = e.position + (if (fresh) Offset.Zero else grab)
                            if (!moved && (e.position - down.position).getDistance() < 4.dp.toPx()) continue
                            moved = true; lastTap = 0
                            val inner = i in 1 until pts.size - 1
                            val out = inner && (p.y < inset - off || p.y > inset + ht + off || p.x < inset - off || p.x > inset + w + off)
                            if (out != gone) { gone = out; h.mark() }
                            if (gone) { put(ToneCurve(pts.filterIndexed { k, _ -> k != i })); continue }
                            val lo = if (i == 0) 0 else pts[i - 1].first + 4; val hi = if (i == pts.size - 1) 255 else pts[i + 1].first - 4
                            val x = ((p.x - inset) / w * 255).roundToInt().coerceIn(lo, maxOf(lo, hi)); val y = ((1 - (p.y - inset) / ht) * 255).roundToInt().coerceIn(0, 255)
                            pts = pts.toMutableList().also { it[i] = x to y }
                            put(ToneCurve(pts))
                        }
                        if (gone) active = -1
                        if (moved) end()
                    }
                },
        ) {
            val d = density; val inset = 8 * d
            val w = size.width - inset * 2; val ht = size.height - inset * 2 - 14 * d
            val box = Offset(inset, inset)
            drawRoundRect(AwoNeutral.N15, box, Size(w, ht), CornerRadius(AwoRadius.s.toPx()))
            drawRoundRect(Color.White.copy(.12f), box, Size(w, ht), CornerRadius(AwoRadius.s.toPx()), style = Stroke(d))
            for (q in 1..3) {
                drawLine(Color.White.copy(.08f), Offset(inset + w * q / 4, inset), Offset(inset + w * q / 4, inset + ht), d)
                drawLine(Color.White.copy(.08f), Offset(inset, inset + ht * q / 4), Offset(inset + w, inset + ht * q / 4), d)
            }
            drawLine(Color.White.copy(.2f), Offset(inset, inset + ht), Offset(inset + w, inset), d, pathEffect = PathEffect.dashPathEffect(floatArrayOf(3 * d, 4 * d)))
            val t = Tables.curve(curve, 128)
            val path = Path().apply { for (k in t.indices) { val x = inset + w * k / 127f; val y = inset + ht * (1 - t[k]); if (k == 0) moveTo(x, y) else lineTo(x, y) } }
            drawPath(path, Color.White, style = Stroke(2 * d, cap = StrokeCap.Round, join = StrokeJoin.Round))
            curve.points.forEachIndexed { k, p ->
                val c = Offset(inset + p.first / 255f * w, inset + (1 - p.second / 255f) * ht)
                if (k == active) drawCircle(Color.White.copy(.12f), 16 * d, c)
                val r = (if (k == active) 9 else 6) * d; val sw = (if (k == active) 3 else 2) * d
                drawCircle(AwoNeutral.N5, r, c); drawCircle(Color.White, r - sw / 2, c, style = Stroke(sw))
            }
            drawRoundRect(Brush.horizontalGradient(listOf(Color.Black, Color.White), inset, inset + w), Offset(inset, size.height - 6 * d), Size(w, 6 * d), CornerRadius(3 * d))
        }
        Row(Modifier.fillMaxWidth().padding(top = AwoSpace.s4).height(24.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            val p = curve.points.getOrNull(active)
            if (p == null) Text("Tap the curve to add a point. Drag one off to remove it.", style = AwoType.secondary, color = Awo.c.text2)
            else for ((k, v) in listOf("Input" to p.first, "Output" to p.second)) Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(AwoSpace.s3)) {
                Text(k, style = AwoType.secondary, color = Awo.c.text2); Text("$v", style = AwoType.numXs.copy(fontSize = 15.sp), color = Awo.c.text1)
            }
        }
    }
}

private fun nudge(c: ToneCurve, x: Int, by: Int): ToneCurve {
    val i = c.points.indexOfFirst { abs(it.first - x) < 24 && it.first in 1..254 }
    val pts = c.points.toMutableList()
    if (i >= 0) pts[i] = pts[i].first to (pts[i].second + by).coerceIn(0, 255)
    else if (pts.size < ToneCurve.MAX_POINTS) pts.add(x to ((Tables.curve(c)[x] * 255).roundToInt() + by).coerceIn(0, 255))
    return ToneCurve(pts.sortedBy { it.first })
}

// ---------------------------------------------------------------- colour mixer

@Composable
internal fun MixerPanel(s: EditSession) {
    val h = LocalHaptics.current
    var band by rememberSaveable { mutableStateOf(Band.Red) }
    val v = s.edit.hsl(band)
    val c = Color(band.swatch)
    fun set(n: Hsl) = s.change(s.edit.with(band, n))
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Band.entries.forEach { b ->
                val source = remember { MutableInteractionSource() }
                Box(
                    Modifier.weight(1f).height(48.dp).awoPress(source).selectable(b == band, source, null, role = Role.Tab) { h.mark(); band = b }
                        .semantics { contentDescription = b.label + if (b in s.edit.mixer) ", changed" else "" },
                    contentAlignment = Alignment.Center,
                ) {
                    Canvas(Modifier.size(44.dp, 48.dp)) {
                        val d = density; val m = center
                        drawCircle(Color(b.swatch), 16 * d, m)
                        if (b == band) drawCircle(Color.White, 20 * d, m, style = Stroke(2 * d))
                        if (b in s.edit.mixer) drawCircle(Color.White, 2.5f * d, Offset(m.x, size.height + 1 * d))
                    }
                }
            }
        }
        Spacer(Modifier.height(AwoSpace.s5))
        val e = Band.entries; val i = e.indexOf(band)
        val before = Color(e[(i + 7) % 8].swatch); val after = Color(e[(i + 1) % 8].swatch)
        val grey = Color(0xFF8A8A8A)
        @Composable fun row(name: String, value: Int, track: List<Color>, put: (Int) -> Unit) {
            val t = (value + 100) / 200f * (track.size - 1); val k = t.toInt().coerceAtMost(track.size - 2)
            Reading(name, signed(value))
            RulerSlider(value, put, "${band.label} ${name.lowercase()}", Modifier.height(44.dp), track = Brush.horizontalGradient(track), fill = lerp(track[k], track[k + 1], t - k),
                onDone = { s.did("${band.label} ${name.lowercase()} ${signed(when (name) { "Hue" -> s.edit.hsl(band).h; "Saturation" -> s.edit.hsl(band).s; else -> s.edit.hsl(band).l })}", "mix$band$name") })
        }
        row("Hue", v.h, listOf(lerp(c, before, .55f), c, lerp(c, after, .55f))) { set(s.edit.hsl(band).copy(h = it)) }
        Spacer(Modifier.height(AwoSpace.s3))
        row("Saturation", v.s, listOf(grey, lerp(grey, c, .6f), c)) { set(s.edit.hsl(band).copy(s = it)) }
        Spacer(Modifier.height(AwoSpace.s3))
        row("Brightness", v.l, listOf(lerp(c, Color.Black, .7f), c, lerp(c, Color.White, .7f))) { set(s.edit.hsl(band).copy(l = it)) }
    }
}

// ---------------------------------------------------------------- grading

/** The three parts of the picture that Grading colours, each with its own point on the wheel and its own brightness. */
private enum class Part(val chip: String, val label: String, val hue: Param, val amount: Param, val light: Param) {
    Shadows("Shadows", "Shadow", Param.ShadowTintHue, Param.ShadowTintAmount, Param.ShadowLight),
    Midtones("Midtones", "Midtone", Param.MidTintHue, Param.MidTintAmount, Param.MidLight),
    Highlights("Highlights", "Highlight", Param.HighlightTintHue, Param.HighlightTintAmount, Param.HighlightLight),
}

/** The slider under the wheel: the chosen part's brightness, or how the parts meet. */
private enum class Under(val chip: String) { Brightness("Brightness"), Balance("Balance"), Blending("Blending") }

@Composable
internal fun GradingPanel(s: EditSession) {
    val h = LocalHaptics.current
    var partAt by rememberSaveable { mutableStateOf(Part.Shadows) }
    var under by rememberSaveable { mutableStateOf(Under.Brightness) }
    val hueP = partAt.hue; val amtP = partAt.amount
    val hue = s.edit[hueP]; val amt = s.edit[amtP]
    val part = partAt.label
    // Reads which part is on show when it is called: the wheel's gestures keep the first of these they were given
    fun done() = s.did("${partAt.label} tint ${s.edit[partAt.hue]}°, ${s.edit[partAt.amount]}", "tint${partAt.name}")

    Column(Modifier.fillMaxWidth()) {
        Row(horizontalArrangement = Arrangement.spacedBy(AwoSpace.s3)) {
            Part.entries.forEach { p -> SheetChip(p.chip, selected = p == partAt, marked = s.edit[p.amount] > 0 || s.edit[p.light] != 0) { h.mark(); partAt = p } }
        }
        Row(Modifier.fillMaxWidth().padding(vertical = AwoSpace.s2), horizontalArrangement = Arrangement.spacedBy(AwoSpace.s8), verticalAlignment = Alignment.CenterVertically) {
            val set by rememberUpdatedState { a: Int, d: Int -> s.change(s.edit.with(hueP, a).with(amtP, d)) }
            val end by rememberUpdatedState(::done)
            val hueNow by rememberUpdatedState(hue)
            var lastTap by remember { mutableLongStateOf(0L) }
            Box(
                Modifier.size(164.dp)
                    .semantics { contentDescription = "$part tint wheel"; stateDescription = "Hue $hue degrees, amount $amt" }
                    .pointerInput(partAt) {
                        val r = size.width / 2f; val full = r - 12.dp.toPx()
                        fun put(o: Offset) {
                            val x = o.x - r; val y = o.y - r
                            val d = (hypot(x, y) / full * 100).roundToInt().coerceIn(0, 100).let { if (it <= 4) 0 else it }
                            val a = if (d == 0) hueNow else (Math.toDegrees(atan2(y, x).toDouble()).roundToInt() + 360) % 360
                            set(a, d)
                        }
                        awaitEachGesture {
                            val down = awaitFirstDown(); down.consume()
                            if (down.uptimeMillis - lastTap < 320) { lastTap = 0; h.confirm(); set(hueNow, 0); end(); return@awaitEachGesture }
                            lastTap = down.uptimeMillis
                            var moved = false
                            while (true) {
                                val e = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                if (!e.pressed) { if (!moved) put(e.position); break }
                                if (!moved && (e.position - down.position).getDistance() < viewConfiguration.touchSlop / 2) continue
                                moved = true; lastTap = 0; e.consume(); put(e.position)
                            }
                            end()
                        }
                    }
                    .drawBehind {
                        val d = density; val r = size.width / 2
                        drawCircle(Brush.sweepGradient(*WheelStops), r)
                        drawCircle(Brush.radialGradient(0f to Color.White, .7f to Color.White.copy(0f), 1f to Color.White.copy(0f)), r)
                        drawCircle(Brush.radialGradient(0f to AwoNeutral.N15.copy(0f), 1f to AwoNeutral.N15.copy(.35f)), r)
                        drawCircle(Color.White.copy(.2f), r - d / 2, style = Stroke(d))
                        drawCircle(AwoNeutral.N5, 3 * d, center)
                        val a = Math.toRadians(hue.toDouble()); val dist = amt / 100f * (r - 12 * d)
                        val p = center + Offset((cos(a) * dist).toFloat(), (sin(a) * dist).toFloat())
                        drawCircle(Color.Black.copy(.25f), 14 * d, p + Offset(0f, 2 * d))
                        drawCircle(Color.White, 12 * d, p)
                        drawCircle(lerp(Color.White, Color.hsv(hue.toFloat() % 360f, .72f, 1f), (amt / 100f + .12f).coerceAtMost(1f)), 9 * d, p)
                    },
            )
            Column(Modifier.weight(1f)) {
                Reading("Hue", "$hue°")
                RulerSlider(hue, { s.set(hueP, it) }, "$part hue", Modifier.height(44.dp), 0..360, 0, track = WheelTrack, fill = Color.hsv(hue % 360f, .72f, .95f), onDone = ::done)
                Spacer(Modifier.height(AwoSpace.s5))
                Reading("Amount", "$amt")
                RulerSlider(amt, { s.set(amtP, it) }, "$part tint amount", Modifier.height(44.dp), 0..100, 0, onDone = ::done)
            }
        }
        val p = when (under) { Under.Brightness -> partAt.light; Under.Balance -> Param.Balance; Under.Blending -> Param.Blending }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(AwoSpace.s3), verticalAlignment = Alignment.CenterVertically) {
            Under.entries.forEach { u ->
                val at = when (u) { Under.Brightness -> partAt.light; Under.Balance -> Param.Balance; Under.Blending -> Param.Blending }
                SheetChip(u.chip, selected = u == under, marked = s.edit[at] != at.default) { h.mark(); under = u }
            }
            Text(shownValue(p, s.edit[p]), Modifier.weight(1f), style = AwoType.numXs.copy(fontSize = 17.sp), color = Awo.c.text1, textAlign = androidx.compose.ui.text.style.TextAlign.End, maxLines = 1)
        }
        RulerSlider(s.edit[p], { s.set(p, it) }, p.label, Modifier.height(44.dp), p.min..p.max, p.default, onDone = { s.commit(p) })
    }
}

private val WheelStops = arrayOf(0f to Color(0xFFFF4D4D), .167f to Color(0xFFFFD84A), .333f to Color(0xFF59D26B), .5f to Color(0xFF3FD6D0), .611f to Color(0xFF4A8DFF), .736f to Color(0xFF9B6BFF), .889f to Color(0xFFFF5FC8), 1f to Color(0xFFFF4D4D))
/** The wheel's own colours laid out in a line. */
private val WheelTrack = Brush.horizontalGradient(*WheelStops)
