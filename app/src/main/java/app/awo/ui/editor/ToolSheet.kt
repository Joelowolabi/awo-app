package app.awo.ui.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.awo.R
import app.awo.edit.Area
import app.awo.edit.Group
import app.awo.edit.Param
import app.awo.ui.components.AwoButton
import app.awo.ui.components.AwoMenu
import app.awo.ui.components.AwoSheet
import app.awo.ui.components.Btn
import app.awo.ui.components.LocalHaptics
import app.awo.ui.components.MenuItem
import app.awo.ui.components.MiniBar
import app.awo.ui.components.Pill
import app.awo.ui.components.RimState
import app.awo.ui.components.RulerSlider
import app.awo.ui.components.SheetChip
import app.awo.ui.components.TypedNumber
import app.awo.ui.components.awoPress
import app.awo.ui.components.signed
import app.awo.ui.theme.Awo
import app.awo.ui.theme.AwoNeutral
import app.awo.ui.theme.AwoRadius
import app.awo.ui.theme.AwoSpace
import app.awo.ui.theme.AwoType

/** The same height for every group, so the photo never moves when you change group. */
private val PanelHeight = 324.dp

/** How much more room the panel and its tiles need when the phone's text is large, so a value never sits on its name. */
@Composable
private fun roomForText() = (1 + (LocalDensity.current.fontScale - 1) * .7f).coerceIn(1f, 1.35f)

internal fun shownValue(p: Param, v: Int) = if (p.signed) signed(v) else "$v"

/** Skin tone changes the skin of the people found in the photo (edit/SkinTones.kt); this one has none. */
private const val NO_FACES = "No faces in this photo, so no skin to change"

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ToolSheet(s: EditSession, rim: RimState, parts: Boolean, onSaveLook: () -> Unit, onReset: () -> Unit) {
    val h = LocalHaptics.current
    val g = s.group ?: Group.Light                                        // null only while this sheet fades away for Crop
    val total = Group.entries.sumOf { s.edit.changed(it) }
    // On one part of the photo: there is nothing to work on until its subject is known
    val lost = s.onPart && !s.finding && s.sure && s.outline == null
    // Only a value being typed opens the keyboard here. The sheet then keeps just that value and its slider, so it stays
    // short above the keyboard and the photo stays in sight; the tiles and buttons come back when the keyboard goes.
    val typing = WindowInsets.isImeVisible
    AwoSheet(
        g.label, when {
            s.onPart -> partLine(s)
            g == Group.Mixer -> "Pick a colour, then slide"; g == Group.Curve -> "Shape the tones"; g == Group.Grading -> "Colour and light, part by part"
            s.tool == Param.SkinTone && s.faces == 0 -> NO_FACES
            else -> "Tap a tool, then slide"
        }, rim = workLight(s.onPart && s.finding, rim, s.outline != null), modifier = Modifier.imePadding(),     // a value being typed stays in sight above the keyboard
        action = { if (parts) AreaChip(s) },
    ) {
        Box(Modifier.fillMaxWidth().then(if (typing) Modifier else Modifier.height(PanelHeight * roomForText()))) {
            if (lost) NoSubject() else when (g) {
                Group.Mixer -> MixerPanel(s); Group.Curve -> CurvePanel(s); Group.Grading -> GradingPanel(s)
                else -> Tiles(s, g, typing)
            }
        }
        if (!typing) Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(AwoSpace.s4)) {
            if (s.area != Area.Photo) {
                // Large text needs the room: "Reset background" was cut off in half a row
                AwoButton("Reset ${s.area.label.lowercase()}", { h.confirm(); s.resetPart() }, Modifier.weight(if (LocalDensity.current.fontScale > 1.15f) 1.7f else 1f), compact = true, enabled = !s.edit.isIdentity)
                AwoButton(if (s.circling) "Cancel" else "Circle it", { h.mark(); s.circling = !s.circling }, Modifier.weight(1f), compact = true, kind = if (s.circling) Btn.Primary else Btn.Secondary)
            } else {
                AwoButton("Reset all", onReset, Modifier.weight(1f), compact = true, enabled = s.lookable || !s.recipe.geometry.isIdentity || !s.recipe.parts.isOff)
                AwoButton("Save as look", onSaveLook, Modifier.weight(1f), compact = true, enabled = s.lookable)
            }
        }
    }
}

/** What the tools work on, in the sheet's corner. The dot says that a part not on show has been changed too. */
@Composable
private fun AreaChip(s: EditSession) {
    val h = LocalHaptics.current
    AwoMenu(Area.entries.map { a ->
        val n = Group.entries.sumOf { s.recipe.edit(a).changed(it) }
        MenuItem(a.label + if (n > 0) " · $n changed" else "", checked = a == s.area) { h.mark(); s.work(a) }
    }) { open -> SheetChip(s.area.label, menu = true, description = "Working on: ${s.area.label.lowercase()}. Change", marked = Area.entries.any { it != s.area && !s.recipe.edit(it).isIdentity }) { h.mark(); open() } }
}

/** Which subject the tools are on, and how to say another. */
private fun partLine(s: EditSession) = when {
    s.circling -> "Draw a loop around the subject"
    s.finding || !s.sure -> "Finding the subject"
    s.outline == null -> "${s.area.label} only"
    s.area == Area.Subject -> "Tap or circle another subject"
    else -> "Everything but the subject"
}

@Composable
private fun NoSubject() = Column(Modifier.fillMaxSize().padding(horizontal = AwoSpace.s8), Arrangement.Center, Alignment.CenterHorizontally) {
    Text("No clear subject here", style = AwoType.titleM, color = Awo.c.text1)
    Text("Tap it on the photo, or circle it with a finger.", style = AwoType.secondary, color = Awo.c.text2, textAlign = TextAlign.Center, modifier = Modifier.padding(top = AwoSpace.s3))
}

@Composable
private fun Tiles(s: EditSession, g: Group, typing: Boolean) {
    val h = LocalHaptics.current
    val tools = remember(g, s.area) { s.tools(g) }
    Column(if (typing) Modifier.fillMaxWidth() else Modifier.fillMaxSize()) {
        // Three to a row, so every tool of the group is on show at once: none hides below the fold.
        if (!typing) BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
            val gap = AwoSpace.s4
            val tall = ((maxHeight - gap * 2) / 3).coerceAtMost(84.dp * roomForText())
            Column(verticalArrangement = Arrangement.spacedBy(gap)) {
                tools.chunked(3).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                        row.forEach { p -> ToolTile(p, s.edit[p], s.tool == p, Modifier.weight(1f).height(tall)) { if (s.tool == p) { h.confirm(); s.fine = true } else { h.mark(); s.tool = p } } }
                        repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
        val p = s.tool
        val end = AwoType.numXs.copy(fontSize = 13.sp)
        Row(Modifier.fillMaxWidth().padding(top = AwoSpace.s4), verticalAlignment = Alignment.CenterVertically) {
            Text(signed(p.min), style = end, color = Awo.c.text2, modifier = Modifier.widthIn(min = 44.dp), softWrap = false)
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(AwoSpace.s4, Alignment.CenterHorizontally)) {
                Text(p.label, style = AwoType.body, color = Awo.c.text1, modifier = Modifier.alignByBaseline())
                TypedNumber(s.edit[p], p.min..p.max, shownValue(p, s.edit[p]), AwoType.numXs, Awo.c.text1, p.label, { s.set(p, it); s.commit(p) }, Modifier.alignByBaseline())
            }
            Text(shownValue(p, p.max), style = end, color = Awo.c.text2, modifier = Modifier.widthIn(min = 44.dp), textAlign = TextAlign.End, softWrap = false)
        }
        Slide(s, p)
    }
}

@Composable
private fun Slide(s: EditSession, p: Param, modifier: Modifier = Modifier) {
    // A light tool shows what it pushes to pure white or black while the finger is on it
    val light = p.group == Group.Light
    DisposableEffect(p) { onDispose { s.zebra = false } }
    RulerSlider(s.edit[p], { s.set(p, it) }, p.label, modifier.height(48.dp), p.min..p.max, p.default,
        onStart = { if (light) s.zebra = true }, onDone = { s.zebra = false; s.commit(p) })
}

/** A tool as a small tile: its name, its value in thin numbers, and a dot once it has been changed. */
@Composable
private fun ToolTile(p: Param, value: Int, active: Boolean, modifier: Modifier, onTap: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(AwoRadius.m)
    val changed = value != p.default
    val c = Awo.c
    Box(
        modifier.awoPress(source, true, shape).clip(shape)
            .then(
                if (active) Modifier.background(Brush.verticalGradient(listOf(AwoNeutral.N31, AwoNeutral.N23)))
                    .drawBehind { drawRect(Brush.radialGradient(listOf(Color.White.copy(.16f), Color.Transparent), Offset(size.width * .1f, size.height), size.width * .8f)) }
                    .border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(.55f), Color.White.copy(.08f))), shape)
                else Modifier.background(c.surface).border(1.dp, c.edge, shape),
            )
            .selectable(active, source, null, role = Role.Tab, onClick = onTap)
            .semantics(mergeDescendants = true) { contentDescription = "${p.label}, ${shownValue(p, value)}" + (if (changed) ", changed" else "") + if (active) ". Tap again to fine-tune" else "" },
    ) {
        Text(p.label, style = AwoType.labelS, color = if (active) AwoNeutral.N100 else AwoNeutral.N81, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 12.dp, top = 10.dp, end = if (changed) 22.dp else 10.dp))
        if (changed) Box(Modifier.align(Alignment.TopEnd).padding(top = 17.dp, end = 12.dp).size(6.dp).clip(CircleShape).background(AwoNeutral.N100))
        Text(shownValue(p, value), style = AwoType.numS, color = if (active) AwoNeutral.N100 else if (changed) AwoNeutral.N96 else AwoNeutral.N69,
            modifier = Modifier.align(Alignment.BottomStart).padding(start = 12.dp, bottom = 8.dp))
    }
}

/** One tool with the whole sheet to itself: a very large number, a long slider, and the rest of its group below. */
@Composable
internal fun FineSheet(s: EditSession, rim: RimState) {
    val h = LocalHaptics.current
    val p = s.tool; val v = s.edit[p]
    val c = Awo.c
    AwoSheet(p.label, if (p == Param.SkinTone && s.faces == 0) NO_FACES else "${p.group.label} · ${if (s.area == Area.Photo) "fine-tune" else "${s.area.label.lowercase()} only"}", Modifier.imePadding(), rim = rim, action = { SheetChip(icon = R.drawable.ic_awo_arrow, description = "Back to all tools") { s.fine = false } }) {
        Row(Modifier.fillMaxWidth().padding(horizontal = AwoSpace.s3)) {
            Row(Modifier.weight(1f).alignByBaseline()) {
                TypedNumber(v, p.min..p.max, shownValue(p, v), AwoType.numXl, c.text1, p.label, { s.set(p, it); s.commit(p) }, Modifier.alignByBaseline())
                Text(" " + p.unit, style = AwoType.numXl.copy(fontSize = 22.sp, letterSpacing = 0.sp), color = c.text2, maxLines = 1, modifier = Modifier.alignByBaseline())
            }
            if (s.area == Area.Photo) s.look?.let { l -> Text("${signed(v - l[p])} vs look", style = AwoType.labelS, color = c.text2, modifier = Modifier.alignByBaseline()) }
        }
        Slide(s, p, Modifier.padding(top = 10.dp))
        val others = s.tools(p.group) - p
        BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 14.dp)) {
            val cell = (maxWidth - 34.dp) / 3
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                others.forEachIndexed { i, o ->
                    if (i > 0) Box(Modifier.padding(horizontal = 8.dp).width(1.dp).height(58.dp).background(Color.White.copy(.10f)))
                    val source = remember { MutableInteractionSource() }
                    Column(
                        Modifier.width(cell).awoPress(source, true, RoundedCornerShape(AwoRadius.s)).selectable(false, source, null, role = Role.Tab) { h.mark(); s.tool = o }
                            .semantics(mergeDescendants = true) {}.padding(vertical = AwoSpace.s2),
                    ) {
                        Text(shownValue(o, s.edit[o]), style = AwoType.numXs.copy(fontSize = 18.sp), color = c.text1)
                        Text(o.label, style = AwoType.secondary, color = c.text2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        MiniBar(s.edit[o], o.min..o.max, Modifier.padding(top = AwoSpace.s3))
                    }
                }
            }
        }
    }
}
