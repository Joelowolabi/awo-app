package app.awo.ui.looks

import app.awo.ui.components.topFade
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import app.awo.data.Styler
import app.awo.edit.Portrait
import app.awo.edit.Pre
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.awo.R
import app.awo.data.Looks
import app.awo.data.Photo
import app.awo.data.Previews
import app.awo.data.Use
import app.awo.edit.Band
import app.awo.edit.Edit
import app.awo.edit.Group
import app.awo.edit.Health
import app.awo.edit.Look
import app.awo.edit.Param
import app.awo.edit.Recipe
import app.awo.edit.Scene
import app.awo.ui.components.AwoButton
import app.awo.ui.components.AwoIcon
import app.awo.ui.components.AwoIconButton
import app.awo.ui.components.AwoMenu
import app.awo.ui.components.AwoSwitch
import app.awo.ui.components.BottomFade
import app.awo.ui.components.Btn
import app.awo.ui.components.GlassKind
import app.awo.ui.components.LocalHaptics
import app.awo.ui.components.Mark
import app.awo.ui.components.MenuItem
import app.awo.ui.components.RowGroup
import app.awo.ui.components.SettingRow
import app.awo.ui.components.SheetChip
import app.awo.ui.components.StatCard
import app.awo.ui.components.StatChart
import app.awo.ui.components.dotGrid
import app.awo.ui.components.glass
import app.awo.ui.components.signed
import app.awo.ui.components.skeleton
import app.awo.ui.gallery.screenTop
import app.awo.ui.theme.Awo
import app.awo.ui.theme.AwoNeutral
import app.awo.ui.theme.AwoRadius
import app.awo.ui.theme.AwoSpace
import app.awo.ui.theme.AwoType
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/** One look: what it does, how often it's used, and everything you can do with it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LookDetail(
    look: Look, photos: List<Photo>, onBack: () -> Unit, onEdit: () -> Unit, onApply: () -> Unit, onRename: () -> Unit, onDuplicate: () -> Unit, onExport: () -> Unit,
    onReference: () -> Unit, onDelete: () -> Unit,
) {
    val context = LocalContext.current
    val looks = Looks(context); val h = LocalHaptics.current; val c = Awo.c
    val uses = looks.uses.collectAsState().value.filter { it.lookId == look.id }
    val ref = remember(look.photoId, photos) { referencePhoto(look, photos) }
    var strength by remember(look.id) { mutableIntStateOf(look.intensity) }
    var bend by remember(look.id) { mutableIntStateOf(look.adaptive.strength) }
    var lastBlur by remember(look.id) { mutableIntStateOf(look.portrait.blur.takeIf { it > 0 } ?: Portrait.START) }
    var blur by remember(look.id, look.portrait.blur) { mutableIntStateOf(look.portrait.blur) }
    // The photo at the top shows what the settings below do, on the reference photo or on another one
    val others = remember(photos, ref?.id) { photos.filter { !it.isRaw && !it.isAwoCopy && it.id != ref?.id }.take(8) }
    var other by remember(look.id, ref?.id) { mutableStateOf<Photo?>(null) }
    val scope = rememberCoroutineScope(); var finding by remember { mutableStateOf<Job?>(null) }
    /** Adapting leaves the reference photo alone, so its settings are shown on the photo they change the most. */
    fun showAdapting() {
        if (other != null || finding?.isActive == true) return
        finding = scope.launch { others.map { it to (Styler.recipe(context, it, look.copy(adaptive = look.adaptive.copy(enabled = true, strength = 100)), blur = false).pre) }.filter { !it.second.isZero }.maxByOrNull { it.second.size }?.let { if (other == null) other = it.first } }
    }
    // The health check: the look tried on a spread of the photos, against each photo as it was (Health)
    var testing by remember(look.id) { mutableStateOf<Pair<Int, Int>?>(null) }
    var checked by remember(look.id) { mutableStateOf<Pair<Int, List<Health.Finding>>?>(null) }
    var testJob by remember { mutableStateOf<Job?>(null) }
    val pool = remember(photos) { Health.spread(photos.filter { !it.isRaw && !it.isAwoCopy }, TRIED) }
    fun test(l: Look) {
        if (pool.isEmpty()) return
        testJob?.cancel()
        testJob = scope.launch {
            val before = ArrayList<Health.Measure>(); val after = ArrayList<Health.Measure>()
            pool.forEachIndexed { i, p ->
                testing = i to pool.size
                val a = Previews.render(context, p, Recipe(), 256) ?: return@forEachIndexed
                val b = Previews.render(context, p, Styler.recipe(context, p, l, blur = false), 256) ?: return@forEachIndexed
                before += measure(a); after += measure(b)
            }
            checked = before.size to Health.check(before, after); testing = null
        }
    }
    val top = screenTop(); val pin = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 8.dp
    val scroll = rememberScrollState(); var head by remember { mutableIntStateOf(0) }

    Box(Modifier.fillMaxSize().background(c.ground).dotGrid()) {
        Column(Modifier.fillMaxSize().topFade().underPhoto(pin) { scroll.value - (head + (top - pin).toPx()) }.verticalScroll(scroll).padding(horizontal = 16.dp).padding(top = top, bottom = 130.dp)) {
          Column(Modifier.onSizeChanged { head = it.height }) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(AwoSpace.s4)) {
                AwoIconButton(R.drawable.ic_awo_back, "Back", onBack)
                Spacer(Modifier.weight(1f))
                AwoIconButton(if (look.favourite) R.drawable.ic_awo_star_f else R.drawable.ic_awo_star, if (look.favourite) "Remove from favourites" else "Make a favourite", { h.toggle(!look.favourite); looks.put(look.copy(favourite = !look.favourite)) })
                AwoMenu(listOf(
                    MenuItem("Rename and tag", R.drawable.ic_awo_rename, onPick = onRename), MenuItem("Duplicate", R.drawable.ic_awo_duplicate, onPick = onDuplicate),
                    MenuItem("Change reference photo", R.drawable.ic_awo_image, onPick = onReference), MenuItem("Save as a file", R.drawable.ic_awo_file_export, onPick = onExport),
                    MenuItem("Delete look", R.drawable.ic_awo_trash, danger = true, onPick = onDelete),
                )) { open -> AwoIconButton(R.drawable.ic_awo_more, "More", open) }
            }
            Text(look.name, style = AwoType.headline, color = c.text1, modifier = Modifier.padding(start = AwoSpace.s2, top = AwoSpace.s6))
            Text(
                Group.entries.filter { it in look.groups && look.edit.changed(it) > 0 }.joinToString(" · ") { it.label }.ifEmpty { if (look.portrait.isOff) "Changes nothing yet" else "No colour changes" } + (if (look.portrait.isOff) "" else " · Portrait blur") + if (look.adaptive.enabled) " · adapts to each photo" else "",
                style = AwoType.labelS, color = c.text2, modifier = Modifier.padding(start = AwoSpace.s2, top = AwoSpace.s2, bottom = AwoSpace.s5),
            )
          }
            Spacer(Modifier.height(PHOTO + AwoSpace.s4))
            Stats(look, uses, strength)

            RowGroup("Strength", Modifier.padding(top = AwoSpace.s7)) {
                Box(Modifier.padding(start = 18.dp, end = 18.dp, bottom = 10.dp)) { StrengthRow(strength, "Starts at", onDone = { if (strength != look.intensity) looks.put(look.copy(intensity = strength, updated = System.currentTimeMillis())) }) { strength = it } }
            }
            RowGroup("Fit", Modifier.padding(top = AwoSpace.s7)) {
                SettingRow(R.drawable.ic_awo_adapt, "Adapt to each photo", "Evens out light and white balance first, so the look lands the same", last = !look.adaptive.enabled) {
                    AwoSwitch(look.adaptive.enabled, { on -> h.toggle(on); showAdapting(); looks.put(look.copy(adaptive = look.adaptive.copy(enabled = on))) }, "Adapt to each photo")
                }
                if (look.adaptive.enabled) Box(Modifier.padding(start = 18.dp, end = 18.dp, bottom = 10.dp)) { StrengthRow(bend, "How much", onDone = { if (bend != look.adaptive.strength) looks.put(look.copy(adaptive = look.adaptive.copy(strength = bend))) }) { bend = it; showAdapting() } }
            }
            RowGroup("Portrait", Modifier.padding(top = AwoSpace.s7)) {
                val p = look.portrait
                fun set(n: Portrait, everywhere: Boolean = look.everywhere) = looks.put(look.copy(portrait = n, everywhere = everywhere, updated = System.currentTimeMillis()))
                SettingRow(R.drawable.ic_awo_person, "Portrait blur", if (p.isOff) "Blurs what's behind the subject, along with the look" else "Each photo's own subject stays sharp", last = p.isOff) {
                    AwoSwitch(!p.isOff, { on -> h.toggle(on); set(p.copy(blur = if (on) lastBlur else 0)) }, "Portrait blur")
                }
                if (!p.isOff) {
                    Box(Modifier.padding(horizontal = 18.dp)) { StrengthRow(blur, "Blur", onDone = { if (blur != p.blur) { lastBlur = blur.coerceAtLeast(1); set(p.copy(blur = lastBlur)) } }) { blur = it } }
                    BlurWhere(look.everywhere, Modifier.padding(start = 18.dp, end = 18.dp, bottom = 10.dp)) { set(p, it) }
                }
            }
            RowGroup("Health", Modifier.padding(top = AwoSpace.s7)) {
                val t = testing; val ch = checked; val found = ch?.second.orEmpty()
                SettingRow(
                    R.drawable.ic_awo_check, "Test on your photos",
                    when {
                        t != null -> "Trying it on ${t.first + 1} of ${t.second}"
                        ch == null -> if (pool.isEmpty()) "No photos to try it on yet" else "Tries it on ${pool.size} of your photos and says where it struggles"
                        found.isEmpty() -> "Fine on all ${ch.first} photos tried"
                        else -> "Struggles on some of the ${ch.first} photos tried"
                    },
                    last = t != null || found.isEmpty(),
                ) { AwoButton(if (ch == null) "Test" else "Again", { h.mark(); test(look) }, compact = true, loading = t != null, enabled = t == null && pool.isNotEmpty()) }
                if (t == null) found.forEach { f ->
                    Column(Modifier.padding(horizontal = 18.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(f.words(look.name), style = AwoType.labelS, color = c.text1)
                        SheetChip(f.fault.fix, R.drawable.ic_awo_adapt, description = "${f.fault.fix}, then test again") {
                            h.mark(); val fixed = look.copy(edit = f.fault.ease(look.edit), updated = System.currentTimeMillis()); looks.put(fixed); test(fixed)
                        }
                    }
                }
            }
            Text("Good for", style = AwoType.secondary, color = c.text2, modifier = Modifier.padding(start = AwoSpace.s2, top = AwoSpace.s7, bottom = AwoSpace.s2))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(AwoSpace.s3)) {
                Scene.entries.filter { it != Scene.Other }.forEach { s -> SheetChip(s.label, sceneIcon(s), selected = s in look.scenes, description = "Good for ${s.label.lowercase()}" + if (s in look.scenes) ", on" else ", off") { h.mark(); looks.put(look.copy(scenes = if (s in look.scenes) look.scenes - s else look.scenes + s)) } }
            }
            for (g in Group.entries) {
                val rows = remember(look.edit, g) { valuesOf(look.edit, g) }
                if (rows.isEmpty()) continue
                RowGroup(modifier = Modifier.padding(top = AwoSpace.s7)) {
                    val on = g in look.groups
                    SettingRow(null, g.label, if (on) "Part of this look" else "Left out", last = !on) {
                        AwoSwitch(on, { v -> if (v || look.groups.size > 1) { h.toggle(v); looks.put(look.copy(groups = if (v) look.groups + g else look.groups - g)) } else h.refused() }, "Include ${g.label}")
                    }
                    if (on) Column(Modifier.padding(horizontal = 18.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        rows.forEach { (k, v) -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text(k, style = AwoType.labelS, color = c.text2); Text(v, style = AwoType.numXs, color = c.text1) } }
                    }
                }
            }
        }
        // Scrolls with the page until it reaches the clock, then stays there. A drag that starts on it still scrolls.
        LookPhoto(
            look, other ?: ref, other != null, strength, bend,
            Modifier.padding(horizontal = 16.dp).offset { IntOffset(0, maxOf(pin.roundToPx(), top.roundToPx() + head - scroll.value)) }.graphicsLayer { alpha = if (head == 0) 0f else 1f }.scrollable(scroll, Orientation.Vertical, reverseDirection = true),
            onPill = { if (other != null) other = null else onReference() },
            onNext = if (others.isEmpty()) null else ({ h.mark(); other = others.getOrNull(others.indexOfFirst { it.id == other?.id } + 1) }),
        )
        BottomFade(130.dp)
        Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 34.dp), horizontalArrangement = Arrangement.spacedBy(AwoSpace.s4)) {
            AwoButton("Edit values", onEdit, Modifier.weight(.85f), enabled = ref != null)
            AwoButton("Apply to photos", onApply, Modifier.weight(1.15f), Btn.Primary)
        }
    }
}

private val PHOTO = 208.dp
/** How many photos the health check tries a look on. */
private const val TRIED = 24

private suspend fun measure(i: ImageBitmap) = withContext(Dispatchers.Default) {
    val b = i.asAndroidBitmap(); val px = IntArray(b.width * b.height); b.getPixels(px, 0, b.width, 0, 0, b.width, b.height); Health.measure(px)
}

/** Hides what scrolls up behind the pinned photo. [past] is how far the page has gone since the photo stopped moving. */
@Composable
private fun Modifier.underPhoto(pin: Dp, past: Density.() -> Float): Modifier {
    val g = Awo.c.ground
    return drawWithContent {
        drawContent()
        val k = (past() / 16.dp.toPx()).coerceIn(0f, 1f); if (k == 0f) return@drawWithContent
        val solid = (pin + PHOTO).toPx(); val end = solid + 20.dp.toPx()
        drawRect(Brush.verticalGradient(0f to g.copy(alpha = k), solid / end to g.copy(alpha = k), 1f to g.copy(alpha = 0f), endY = end), size = Size(size.width, end))
    }
}

/** The look on a photo, drawn again with every change while a slider moves. Hold it to see the photo without the look. */
@Composable
private fun LookPhoto(look: Look, photo: Photo?, another: Boolean, strength: Int, bend: Int, modifier: Modifier, onPill: () -> Unit, onNext: (() -> Unit)?) {
    val context = LocalContext.current; val h = LocalHaptics.current; val scope = rememberCoroutineScope()
    val now by rememberUpdatedState(Triple(look, strength, bend))
    var image by remember { mutableStateOf<ImageBitmap?>(null) }
    var pre by remember { mutableStateOf(Pre()) }
    var plain by remember(photo?.id) { mutableStateOf<ImageBitmap?>(null) }
    var before by remember { mutableStateOf(false) }
    LaunchedEffect(photo?.id) {
        val p = photo ?: return@LaunchedEffect
        // Only the newest value is drawn; the ones a fast finger leaves behind are skipped
        snapshotFlow { now }.conflate().collect { (l, s, b) ->
            val r = Styler.recipe(context, p, l.copy(adaptive = l.adaptive.copy(strength = b)), s)
            // The first time, the colours at once; the blur follows when the photo's depth is known
            if (image == null && !r.portrait.isOff) Previews.live(context, p, r.copy(portrait = Portrait()), 1280)?.let { image = it; pre = r.pre }
            Previews.live(context, p, r, 1280)?.let { image = it; pre = r.pre }
        }
    }
    val shape = RoundedCornerShape(AwoRadius.xl); val shown = if (before) plain ?: image else image
    Box(modifier.fillMaxWidth().height(PHOTO).clip(shape).pointerInput(photo?.id) {
        detectTapGestures(onPress = {
            // A short wait, so a scroll that starts here doesn't flash the original
            val hold = scope.launch { delay(180); if (plain == null) plain = photo?.let { Previews.render(context, it, Recipe(), 1280) }; before = true; h.mark() }
            tryAwaitRelease(); hold.cancel(); before = false
        })
    }) {
        shown?.let { Image(it, if (another) "${look.name} on another photo" else "${look.name} on its reference photo", Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } ?: Box(Modifier.fillMaxSize().skeleton(shape))
        val says = if (before) "Original" else if (!another) "Reference photo" else if (!look.adaptive.enabled) "Another photo, not adapted" else pre.reason.substringAfter(": ").split(", ").take(2).joinToString(", ").replaceFirstChar { it.uppercase() }.ifEmpty { "Another photo, nothing to adapt" }
        Row(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AwoSpace.s3)) {
            Box(Modifier.weight(1f).height(48.dp), contentAlignment = Alignment.CenterStart) {
                Row(
                    Modifier.height(36.dp).glass(kind = GlassKind.Dark).clickable(role = Role.Button, onClickLabel = if (another) "Back to the reference photo" else "Change the reference photo", onClick = onPill).padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AwoSpace.s3),
                ) {
                    AwoIcon(if (before) R.drawable.ic_awo_compare else if (another) R.drawable.ic_awo_adapt else R.drawable.ic_awo_image, 15.dp, AwoNeutral.N100)
                    Text(says, style = AwoType.secondary, color = AwoNeutral.N100, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (onNext != null) Box(Modifier.size(48.dp).clickable(remember { MutableInteractionSource() }, null, onClickLabel = "See the look on another photo", role = Role.Button, onClick = onNext), contentAlignment = Alignment.Center) {
                Box(Modifier.size(36.dp).glass(kind = GlassKind.Dark), contentAlignment = Alignment.Center) { AwoIcon(R.drawable.ic_awo_photos, 16.dp, AwoNeutral.N100) }
            }
        }
    }
}

@Composable
private fun Stats(look: Look, uses: List<Use>, strength: Int) {
    val zone = ZoneId.systemDefault(); val today = LocalDate.now()
    val dated = remember(uses) { uses.map { it to Instant.ofEpochMilli(it.at).atZone(zone).toLocalDate() } }
    val days = dated.map { it.second }
    val monday = today.minusDays(today.dayOfWeek.value - 1L)
    // Photos, like the number above them: a photo saved twice in a week counts once
    val weeks = remember(dated) { (11 downTo 0).map { w -> val from = monday.minusWeeks(w.toLong()); dated.filter { (_, d) -> d >= from && d < from.plusWeeks(1) }.distinctBy { it.first.source }.size } }
    val photos = uses.distinctBy { it.source }; val adapted = photos.count { it.adapted }
    val short = DateTimeFormatter.ofPattern("MMM d", Locale.ENGLISH)
    val none = photos.isEmpty(); val yet = "No photos yet"
    Column(verticalArrangement = Arrangement.spacedBy(AwoSpace.s4)) {
        Row(horizontalArrangement = Arrangement.spacedBy(AwoSpace.s4)) {
            StatCard("Used on", R.drawable.ic_awo_photos, "${photos.size}", if (photos.size == 1) "photo" else "photos", StatChart.Weeks(weeks), if (none) yet else "12 weeks", Modifier.weight(1f), trend = weeks.last().takeIf { it > 0 }?.let { "+$it this week" },
                marks = if (none) emptyList() else weeks.mapIndexed { i, n -> Mark("$n", if (i == 11) "This week" else if (i == 10) "Last week" else "${11 - i} weeks ago") }, quiet = none)
            val start = monday.minusWeeks(1); val now = ChronoUnit.DAYS.between(start, today).toInt()
            val lit = days.map { ChronoUnit.DAYS.between(start, it).toInt() }.filter { it in 0..13 }.toSet()
            StatCard("Last used", R.drawable.ic_awo_calendar, days.maxByOrNull { it.toEpochDay() }?.format(short) ?: "Never", null, StatChart.Days(lit, now), if (days.isEmpty()) "Not used yet" else "2 weeks", Modifier.weight(1f), trend = if (days.isEmpty()) null else "${lit.size} of ${now + 1} days",
                marks = if (none) emptyList() else (0..now).map { i -> Mark(start.plusDays(i.toLong()).format(short), if (i in lit) "Used" else "Not used") }, quiet = none)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(AwoSpace.s4)) {
            StatCard("Strength", R.drawable.ic_awo_tune, "$strength", "%", StatChart.Meter(strength / 100f), "of 100", Modifier.weight(1f))
            StatCard("Adapted", R.drawable.ic_awo_adapt, "$adapted", if (none) "photos" else "of ${photos.size}", StatChart.Units(adapted, photos.size), if (none) yet else "${photos.size - adapted} used as is", Modifier.weight(1f), quiet = none)
        }
    }
}

/** What a group changes, in words and numbers. Empty when it changes nothing. */
internal fun valuesOf(e: Edit, g: Group): List<Pair<String, String>> = when (g) {
    Group.Mixer -> Band.entries.mapNotNull { b -> e.hsl(b).let { v -> if (v.isZero) null else b.label to "H ${signed(v.h)}  S ${signed(v.s)}  B ${signed(v.l)}" } }
    Group.Curve -> listOf("Master" to e.curves.master, "Red" to e.curves.red, "Green" to e.curves.green, "Blue" to e.curves.blue).filter { !it.second.isLine }.map { (n, t) -> n to "${t.points.size} points" }
    else -> Param.entries.filter { it.group == g && e[it] != it.default }.map { it.label to if (it.signed) signed(e[it]) else "${e[it]}" }
}
