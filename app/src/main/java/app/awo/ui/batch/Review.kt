package app.awo.ui.batch

import app.awo.ui.components.topFade
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import app.awo.R
import app.awo.data.Analyzer
import app.awo.data.BatchItem
import app.awo.data.Looks
import app.awo.data.Photo
import app.awo.data.Previews
import app.awo.data.Prefs
import app.awo.data.Ranker
import app.awo.data.Styler
import app.awo.edit.Adapt
import app.awo.edit.Burst
import app.awo.edit.Look
import app.awo.edit.Recipe
import app.awo.edit.Shoot
import app.awo.edit.Target
import app.awo.ui.components.ActionBar
import app.awo.ui.components.AwoButton
import app.awo.ui.components.AwoIcon
import app.awo.ui.components.AwoIconButton
import app.awo.ui.components.AwoMenu
import app.awo.ui.components.AwoProgress
import app.awo.ui.components.AwoSheet
import app.awo.ui.components.BottomFade
import app.awo.ui.components.Btn
import app.awo.ui.components.GlassKind
import app.awo.ui.components.LocalHaptics
import app.awo.ui.components.MenuItem
import app.awo.ui.components.SheetChip
import app.awo.ui.components.FitCard
import app.awo.ui.components.glassInk
import app.awo.ui.editor.HoldPill
import app.awo.ui.components.SheetHost
import app.awo.ui.components.dotGrid
import app.awo.ui.components.glass
import app.awo.ui.components.skeleton
import app.awo.ui.gallery.photoCount
import app.awo.ui.gallery.screenTop
import app.awo.ui.looks.BlurRow
import app.awo.ui.looks.LookChip
import app.awo.ui.looks.StrengthRow
import app.awo.ui.looks.offeredLooks
import app.awo.ui.theme.Awo
import app.awo.ui.theme.AwoDark
import app.awo.ui.theme.AwoDarkScope
import app.awo.ui.theme.AwoDuration
import app.awo.ui.theme.AwoLayout
import app.awo.ui.theme.AwoNeutral
import app.awo.ui.theme.AwoRadius
import app.awo.ui.theme.AwoSpace
import app.awo.ui.theme.AwoType
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.min

/** What one photo in the review gets: a look at a strength, or [own] edit made by hand in the editor. */
/** [suggested]: Best match picked [look]; the user tapping a look makes it theirs. */
/** [blur]: the look's portrait blur turned on or off for this photo; null leaves it to the look. */
/** [aside]: excluded because another shot of its burst is sharper (Burst), not by the user. */
data class Choice(val look: Look?, val intensity: Int, val own: Recipe? = null, val excluded: Boolean = false, val suggested: Boolean = false, val aside: Boolean = false, val blur: Boolean? = null) {
    suspend fun recipe(context: Context, photo: Photo, shoot: Target? = null): Recipe = own ?: look?.let { Styler.recipe(context, photo, it, intensity, shoot, blur) } ?: Recipe()
    /** The look's name; the strength too, when it isn't the look's own. */
    val label get() = when { own != null -> "Edited"; look == null -> "Original"; intensity != look.intensity -> "${look.name} · $intensity%"; else -> look.name }
}

/** The photos about to be saved, and what each one gets. Nothing is written until the user says so. */
@Stable
class Review(val photos: List<Photo>, look: Look?, intensity: Int, each: List<Look?>? = null) {
    val choices = mutableStateListOf<Choice>().apply { photos.indices.forEach { i -> val l = if (each != null) each[i] ?: look else look; add(Choice(l, if (l === look) intensity else l?.intensity ?: 100, suggested = each?.get(i) != null)) } }
    /** The photo whose sheet is open. */
    var open by mutableStateOf<Int?>(null)
    /** The photo shown full screen. */
    var viewing by mutableStateOf<Int?>(null)
    /** How tall the photo's sheet is, so the photo full screen can move up above it. */
    var sheetPx by mutableIntStateOf(0)
    val going get() = choices.count { !it.excluded && (it.own != null || it.look != null) }
    val title: String get() { val names = choices.filter { !it.excluded }.mapNotNull { it.look?.name }.distinct(); return when (names.size) { 0 -> "your edits"; 1 -> names[0]; else -> "${names.size} looks" } }
    suspend fun items(context: Context) = choices.mapIndexedNotNull { i, c -> if (c.excluded || (c.own == null && c.look == null)) null else BatchItem(photos[i].id, recipe(context, i), suggested = c.suggested && c.own == null) }

    /** What each photo's shoot has in common, by photo, for those that belong to one (Shoot); found by [findShoots]. */
    var shoots by mutableStateOf<Map<Long, Target>>(emptyMap())
        private set

    /** Photo [i]'s recipe, evened out with its shoot. */
    suspend fun recipe(context: Context, i: Int) = choices[i].recipe(context, photos[i], shoots[photos[i].id])

    /** How many shots were set aside because another of their burst is better (Burst). */
    var setAside by mutableIntStateOf(0)
        private set

    /** Keeps only the best of each burst: the others are set aside, where a tap brings any of them back. */
    suspend fun findBursts(context: Context) {
        val usable = photos.indices.filter { !photos[it].isRaw && photos[it].takenAt > 0 }
        val near = usable.filter { i -> usable.any { j -> j != i && abs(photos[i].takenAt - photos[j].takenAt) <= Burst.GAP } }.toSet()
        if (near.size < 2) return
        val none = Burst.Shot(0L, FloatArray(Burst.SIDE * Burst.SIDE), 0f, 0f)
        val shots = photos.indices.map { i -> if (i in near) shot(context, photos[i]) ?: none else none }
        var aside = 0
        for (burst in Burst.groups(shots)) {
            val keep = Burst.best(shots, burst)
            for (i in burst) if (i != keep && !choices[i].excluded && choices[i].own == null) { choices[i] = choices[i].copy(excluded = true, aside = true); aside++ }
        }
        setAside = aside
    }

    /** One shot as Burst judges it: the middle of a 1024 px picture, where the subject usually is. */
    private suspend fun shot(context: Context, p: Photo): Burst.Shot? {
        val b = Previews.picture(context, p, 1024)?.bitmap ?: return null
        return withContext(Dispatchers.Default) {
            val side = (min(b.width, b.height) * .6f).toInt().coerceAtLeast(16)
            val px = IntArray(side * side); b.getPixels(px, 0, side, (b.width - side) / 2, (b.height - side) / 2, side, side)
            Burst.judge(p.takenAt, px, side)
        }
    }

    /** Puts the photos taken one after another in the same light together, so each can be evened out with the rest. */
    suspend fun findShoots(context: Context) {
        val groups = Shoot.groups(photos.map { if (it.isRaw) 0L else it.takenAt }); if (groups.isEmpty()) return
        val out = HashMap<Long, Target>()
        for (g in groups) {
            val got = g.mapNotNull { i -> Analyzer.of(context, photos[i])?.let { i to it } }
            if (got.size < 2) continue
            val middle = Shoot.middle(got.map { it.second })
            for ((i, a) in got) if (Shoot.fits(a, middle)) out[photos[i].id] = middle
        }
        shoots = out
    }
}

/** Step one of a batch: which look, and how strong. Shown on the first chosen photo. [best] offers a look per photo. */
@Composable
fun ApplySheet(photos: List<Photo>, best: Boolean, onClose: () -> Unit, onNewLook: () -> Unit, onGo: (Look?, Int, List<Look?>?) -> Unit) {
    val context = LocalContext.current; val h = LocalHaptics.current
    val list = offeredLooks() ?: return
    val sorted = remember(list) { list.sortedByDescending { it.favourite } }
    var matched by remember { mutableStateOf(false) }
    var look by remember { mutableStateOf(sorted.firstOrNull { it.id == app.awo.data.Prefs(context).activeLook } ?: sorted.firstOrNull()) }
    var strength by remember { mutableIntStateOf(look?.intensity ?: 100) }
    val usable = remember(photos) { photos.filter { !it.isRaw } }
    val first = usable.firstOrNull() ?: return
    /** Photos looked at so far, while matching; null when not. */
    var seen by remember { mutableStateOf<Int?>(null) }
    SheetHost(onClose) { close ->
        AwoSheet("Apply a look", "To ${photoCount(photos.size)}", action = { SheetChip(icon = R.drawable.ic_awo_close, description = "Close", onClick = close) }, contentPadding = PaddingValues(top = 14.dp)) {
            if (sorted.isEmpty()) {
                Text("You have no looks yet. Edit one of these photos the way you like it, then save the edit as a look.", style = AwoType.labelS, color = Awo.c.text2, modifier = Modifier.padding(horizontal = 22.dp).padding(bottom = 14.dp))
                AwoButton("Edit the first photo", { onNewLook(); close() }, Modifier.fillMaxWidth().padding(horizontal = 14.dp), Btn.Primary, icon = R.drawable.ic_awo_tune)
            } else {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(AwoSpace.s4), contentPadding = PaddingValues(horizontal = 14.dp)) {
                    if (best && sorted.size > 1) item(key = "best") { MatchChip(matched) { h.mark(); matched = true } }
                    items(sorted, key = { it.id }) { l ->
                        val image by produceState<ImageBitmap?>(null, l) { value = Previews.render(context, first, Styler.recipe(context, first, l, blur = false), 256) }
                        LookChip(l.name, image, !matched && look?.id == l.id, favourite = l.favourite) { h.mark(); matched = false; if (look?.id != l.id) { look = l; strength = l.intensity } }
                    }
                }
                Box(Modifier.padding(horizontal = 14.dp)) {
                    if (matched) Text("Each photo gets the look that fits it best. You can change any of them next.", style = AwoType.labelS, color = Awo.c.text2, modifier = Modifier.padding(horizontal = 8.dp, vertical = 16.dp))
                    else StrengthRow(strength) { strength = it }
                }
                val done = seen
                if (done != null) {
                    LaunchedEffect(Unit) {
                        var n = 0
                        val each = coroutineScope { usable.map { p -> async { Ranker.rank(context, p, sorted).first().first.also { seen = ++n } } }.awaitAll() }
                        onGo(null, 100, each); close()
                    }
                    Column(Modifier.padding(horizontal = 22.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Getting to know your photos · $done/${usable.size}", style = AwoType.secondary, color = Awo.c.text2)
                        AwoProgress(done / usable.size.toFloat())
                    }
                } else AwoButton("Review ${photoCount(photos.size)}", { if (matched) seen = 0 else { onGo(look, strength, null); close() } }, Modifier.fillMaxWidth().padding(horizontal = 14.dp).padding(top = 6.dp), Btn.Primary, enabled = matched || look != null)
            }
        }
    }
}

/** The "a look for each photo" choice, the same size and shape as the looks beside it. */
@Composable
private fun MatchChip(on: Boolean, onTap: () -> Unit) = Box {
    val blank = remember { ImageBitmap(1, 1) }
    LookChip("Best match", blank, on, onTap = onTap)
    Box(Modifier.padding(6.dp).height(58.dp).matchParentSize(), contentAlignment = Alignment.TopCenter) { Box(Modifier.height(58.dp), contentAlignment = Alignment.Center) { AwoIcon(R.drawable.ic_awo_best_match, 26.dp) } }
}

/** Step two: every photo as it will be saved. Tap one to change it or leave it out. */
@Composable
fun ReviewScreen(r: Review, onBack: () -> Unit, onEdit: (Int) -> Unit, onSave: () -> Unit) {
    val context = LocalContext.current; val h = LocalHaptics.current; val c = Awo.c
    LaunchedEffect(r) { r.findBursts(context); r.findShoots(context) }
    val looks = offeredLooks().orEmpty()
    var everything by remember { mutableStateOf(false) }
    val adapts = r.choices.any { !it.excluded && it.own == null && it.look?.adaptive?.enabled == true }
    Box(Modifier.fillMaxSize().background(c.ground).dotGrid()) {
        LazyVerticalGrid(
            GridCells.Fixed(3), Modifier.fillMaxSize().topFade(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = screenTop(), bottom = 130.dp),
            horizontalArrangement = Arrangement.spacedBy(AwoLayout.grid3Gutter), verticalArrangement = Arrangement.spacedBy(AwoLayout.grid3Gutter),
        ) {
            item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(3) }, key = "top") {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AwoSpace.s5)) {
                        AwoIconButton(R.drawable.ic_awo_back, "Back", onBack)
                        Text("Review ${photoCount(r.photos.size)}", style = AwoType.titleL, color = c.text1)
                    }
                    Row(Modifier.fillMaxWidth().padding(top = AwoSpace.s5, bottom = AwoSpace.s2), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(listOfNotNull(r.title.replaceFirstChar { it.uppercase() }, if (adapts) "adapted per photo" else if (r.shoots.isNotEmpty()) "evened as one shoot" else null, if (r.choices.any { it.aside }) "best of each burst" else null).joinToString(" · "), style = AwoType.labelS, color = c.text2, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(end = AwoSpace.s4))
                        Text(buildAnnotatedString { append("${r.going} "); withStyle(SpanStyle(color = c.text3)) { append("of ${r.photos.size}") } }, style = AwoType.numXs, color = c.text1)
                    }
                }
            }
            itemsIndexed(r.photos, key = { _, p -> p.id }) { i, p ->
                val choice = r.choices[i]
                val recipe by produceState<Recipe?>(null, choice.look, choice.intensity, choice.own, choice.blur, r.shoots) { value = r.recipe(context, i) }
                val image by produceState<ImageBitmap?>(null, recipe) { recipe?.let { rec -> Previews.show(context, p, rec, 512) { value = it } } }
                ReviewTile(image, choice, recipe?.pre?.takeIf { !it.isZero }?.let { if (it.reason.startsWith(Adapt.EVENED)) "Evened" else "Adapted" }, i) { h.mark(); if (choice.excluded) r.choices[i] = choice.copy(excluded = false, aside = false) else r.viewing = i }
            }
        }
        BottomFade()
        Box(Modifier.align(Alignment.BottomCenter).padding(bottom = AwoLayout.dockBottom)) {
            ActionBar("${r.going}", "to save") {
                AwoButton(if (r.going == 1) "Save 1 copy" else "Save ${r.going} copies", onSave, Modifier.weight(1f), Btn.Primary, compact = true, enabled = r.going > 0)
                AwoMenu(listOfNotNull(
                    MenuItem("Change look for all", R.drawable.ic_awo_looks) { everything = true },
                    if (r.choices.any { it.excluded }) MenuItem("Include all", R.drawable.ic_awo_eye) { r.choices.indices.forEach { r.choices[it] = r.choices[it].copy(excluded = false, aside = false) } } else null,
                )) { open -> AwoIconButton(R.drawable.ic_awo_more, "More", open, kind = Btn.Text) }
            }
        }
        // Over the grid and its bar; the sheets below open over it
        ReviewPhotos(r)
    }
    if (everything) ApplySheet(r.photos, false, { everything = false }, {}) { l, s, _ -> r.choices.indices.forEach { i -> if (r.choices[i].own == null) r.choices[i] = r.choices[i].copy(look = l, intensity = s, suggested = false) } }
    r.open?.let { i -> TileSheet(r, i, looks, onEdit) }
}

/** The review's photos full screen, each as it will be saved: swipe for the next, hold to see the original, and the look's
 *  card says how it was fitted to the photo. The tiles are too small to judge a look on.
 *  Tap the photo to hide everything over it, as in the viewer. */
@Composable
private fun ReviewPhotos(r: Review) {
    var last by remember { mutableIntStateOf(0) }
    r.viewing?.let { last = it }
    AnimatedVisibility(r.viewing != null, enter = fadeIn(tween(AwoDuration.standard)), exit = fadeOut(tween(AwoDuration.standard))) { AwoDarkScope { ReviewPhotosOpen(r, last) } }
}

@Composable
private fun ReviewPhotosOpen(r: Review, start: Int) {
    val context = LocalContext.current; val h = LocalHaptics.current
    val pager = rememberPagerState(start) { r.photos.size }
    var chrome by remember { mutableStateOf(true) }
    // With the sheet up, the photo moves into the room above it, as in the viewer, and what the sheet repeats steps aside
    val sheet = r.open != null
    val room by animateDpAsState(if (sheet) with(LocalDensity.current) { r.sheetPx.toDp() } + 16.dp else 0.dp, tween(AwoDuration.emphasised), label = "room")
    val roomTop by animateDpAsState(if (sheet) AwoLayout.topBarTop else 0.dp, tween(AwoDuration.emphasised), label = "roomTop")
    var held by remember { mutableStateOf(false) }
    fun hold(on: Boolean) { if (on == held) return; held = on; if (on) h.compareStart() else h.compareEnd() }
    BackHandler { r.viewing = null }
    // Coming back from the editor or the sheet, it is on the photo it was on
    LaunchedEffect(pager) { snapshotFlow { pager.currentPage }.collect { if (r.viewing != null) r.viewing = it } }
    Box(Modifier.fillMaxSize()) {
        // Nothing under it answers a touch. Beside the photo, not around it: around it, it would take the finger's
        // small moves and a hold on the photo would never last long enough to show the original.
        Box(Modifier.fillMaxSize().background(AwoNeutral.N0).pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } } })
        HorizontalPager(pager, Modifier.fillMaxSize(), key = { r.photos[it].id }, pageSpacing = AwoSpace.s4) { page ->
            val p = r.photos[page]; val choice = r.choices[page]
            val recipe by produceState<Recipe?>(null, choice.look, choice.intensity, choice.own, choice.blur, r.shoots) { value = r.recipe(context, page) }
            // The tile's picture at once, then one sharp enough for the screen
            val image by produceState<ImageBitmap?>(null, recipe) { recipe?.let { rec -> Previews.cached(p, rec, 512)?.let { value = it }; Previews.show(context, p, rec, 1280) { value = it } } }
            val original by produceState<ImageBitmap?>(null, p.id, image != null) { if (image != null) value = Previews.render(context, p, Recipe(), 1280) }
            val shown = if (held && page == pager.currentPage) original ?: image else image
            Box(
                Modifier.fillMaxSize().padding(top = roomTop, bottom = room).pointerInput(p.id) {
                    detectTapGestures(onTap = { chrome = !chrome }, onLongPress = { hold(true) }, onPress = { tryAwaitRelease(); hold(false) })
                },
                contentAlignment = Alignment.Center,
            ) {
                if (shown == null) Box(Modifier.fillMaxWidth().height(360.dp).skeleton(RoundedCornerShape(0.dp), page))
                else Image(shown, if (held) "Photo ${page + 1}, the original" else "Photo ${page + 1}, ${choice.label}", Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            }
        }
        val i = pager.currentPage; val choice = r.choices[i]
        val recipe by produceState<Recipe?>(null, i, choice.look, choice.intensity, choice.own, choice.blur, r.shoots) { value = r.recipe(context, i) }
        // While the original shows, what covers the photo steps aside; Hold to compare stays, so it hears the finger lift
        AnimatedVisibility(chrome && !held && !sheet, enter = fadeIn(tween(AwoDuration.standard)), exit = fadeOut(tween(AwoDuration.standard))) {
            Box(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxWidth().height(120.dp).background(AwoDark.scrimTop))
                Row(Modifier.fillMaxWidth().padding(top = AwoLayout.topBarTop, start = 14.dp, end = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    AwoIconButton(R.drawable.ic_awo_back, "Back", { r.viewing = null }, kind = Btn.Glass)
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        val state = if (choice.aside) " · less sharp" else if (choice.excluded) " · excluded" else ""
                        Box(Modifier.height(48.dp).glass().padding(horizontal = 18.dp), contentAlignment = Alignment.Center) {
                            Text("Photo ${i + 1} of ${r.photos.size}$state", style = AwoType.secondary, color = glassInk, maxLines = 1)
                        }
                    }
                    Box(Modifier.size(48.dp))
                }
            }
        }
        AnimatedVisibility(chrome && !sheet, Modifier.align(Alignment.BottomCenter), enter = fadeIn(tween(AwoDuration.standard)), exit = fadeOut(tween(AwoDuration.standard))) {
            Column(Modifier.padding(bottom = AwoLayout.dockBottom)) {
                // How the look was fitted to this photo: the same card as in the viewer, low on the photo and easy to put away
                val look = choice.look; val prefs = Prefs(context); prefs.changes.collectAsState().value
                if (look != null && choice.own == null && !choice.excluded && !held && prefs.fitCard) {
                    val pre = recipe?.pre?.takeIf { !it.isZero }
                    val title = when { pre == null -> look.name; pre.reason.startsWith(Adapt.EVENED) -> "${look.name} · evened"; else -> "${look.name} · adapted" }
                    FitCard(title, pre?.reason?.removePrefix(Adapt.EVENED)?.trim(), "${choice.intensity}%", "strength", { prefs.fitCard = false }, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 2.dp))
                }
                HoldPill(Modifier.padding(start = 16.dp, bottom = 10.dp)) { hold(it) }
                // The top pill says which photo this is; the bar, as on the grid, how many will be saved
                ActionBar("${r.going}", "to save") {
                    if (choice.excluded) AwoButton("Include", { h.mark(); r.choices[i] = choice.copy(excluded = false, aside = false) }, Modifier.weight(1f), Btn.Primary, compact = true, icon = R.drawable.ic_awo_eye)
                    else {
                        AwoButton("Exclude", { h.mark(); r.choices[i] = choice.copy(excluded = true) }, Modifier.weight(1f), compact = true, icon = R.drawable.ic_awo_eye_off)
                        AwoButton("Change look", { r.open = i }, Modifier.weight(1.3f), Btn.Primary, compact = true, icon = R.drawable.ic_awo_looks)
                    }
                }
            }
        }
    }
}

@Composable
/** [adapted]: how the photo was bent before the look went on ("Adapted", or "Evened" with its shoot), or null. */
private fun ReviewTile(image: ImageBitmap?, choice: Choice, adapted: String?, index: Int, onTap: () -> Unit) {
    val shape = RoundedCornerShape(AwoRadius.m)
    Box(
        Modifier.fillMaxWidth().height(150.dp).clip(shape).clickable(role = Role.Button, onClick = onTap)
            .semantics(mergeDescendants = true) { contentDescription = if (choice.excluded) "Photo ${index + 1}, ${if (choice.aside) "set aside: another shot of the burst is sharper" else "excluded"}. Tap to include it" else "Photo ${index + 1}, ${choice.label}${adapted?.let { ", ${it.lowercase()}" }.orEmpty()}. Tap to change it" },
    ) {
        if (image == null) Box(Modifier.fillMaxSize().skeleton(shape, index))
        else Image(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alpha = if (choice.excluded) .3f else 1f, colorFilter = if (choice.excluded) ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) }) else null)
        if (choice.excluded) Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(AwoSpace.s2)) {
            AwoIcon(R.drawable.ic_awo_eye, 22.dp); Text(if (choice.aside) "Less sharp" else "Excluded", style = AwoType.secondary, color = Awo.c.text1)
        } else Row(
            Modifier.align(Alignment.BottomStart).padding(8.dp).height(26.dp).glass(kind = GlassKind.Dark).padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (adapted != null) AwoIcon(R.drawable.ic_awo_adapt_f, 11.dp, AwoNeutral.N100)
            Text(if (adapted != null && choice.label == choice.look?.name) adapted else choice.label, style = AwoType.caption, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** One photo in the batch: its strength, its look, its own edit, or out. */
@Composable
private fun TileSheet(r: Review, i: Int, looks: List<Look>, onEdit: (Int) -> Unit) {
    val context = LocalContext.current; val h = LocalHaptics.current
    val photo = r.photos[i]; val choice = r.choices[i]
    val sorted = remember(looks) { looks.sortedByDescending { it.favourite } }
    // Over the photo full screen, nothing dims it: a new look or strength is judged on it
    SheetHost({ r.open = null }, scrim = r.viewing == null) { close ->
        Column(Modifier.onSizeChanged { r.sheetPx = it.height }) {
            AwoSheet("Photo ${i + 1} of ${r.photos.size}", choice.label, action = { SheetChip(icon = R.drawable.ic_awo_close, description = "Close", onClick = close) }, contentPadding = PaddingValues(top = 14.dp)) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(AwoSpace.s4), contentPadding = PaddingValues(horizontal = 14.dp)) {
                    if (choice.own != null) item(key = "own") {
                        val image by produceState<ImageBitmap?>(null, choice.own) { value = Previews.render(context, photo, choice.own, 256) }
                        LookChip("Edited", image, true) {}
                    }
                    items(sorted, key = { it.id }) { l ->
                        val image by produceState<ImageBitmap?>(null, l, photo.id) { value = Previews.render(context, photo, Styler.recipe(context, photo, l, blur = false), 256) }
                        LookChip(l.name, image, choice.own == null && choice.look?.id == l.id, favourite = l.favourite) {
                            h.mark()
                            // The look it already has: its card comes back, as in the viewer
                            if (choice.own == null && choice.look?.id == l.id) Prefs(context).fitCard = true else r.choices[i] = Choice(l, l.intensity)
                        }
                    }
                }
                Box(Modifier.padding(horizontal = 14.dp)) { StrengthRow(choice.intensity, enabled = choice.own == null) { r.choices[i] = r.choices[i].copy(intensity = it) } }
                choice.look?.takeIf { !it.portrait.isOff && choice.own == null }?.let { l ->
                    val on by produceState(false, l, choice.blur, choice.intensity) { value = !r.recipe(context, i).portrait.isOff }
                    BlurRow("Portrait blur", if (on) "From ${l.name}, on this photo's subject" else if (choice.blur == null && choice.intensity > 0) "Off here: no face found" else "Off on this photo", on, Modifier.padding(horizontal = 14.dp), enabled = choice.intensity > 0) { r.choices[i] = r.choices[i].copy(blur = it) }
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp).padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(AwoSpace.s4)) {
                    AwoButton("Exclude", { h.mark(); r.choices[i] = choice.copy(excluded = true); close() }, Modifier.weight(1f), icon = R.drawable.ic_awo_eye_off)
                    AwoButton("Open in editor", { r.open = null; onEdit(i) }, Modifier.weight(1.4f), icon = R.drawable.ic_awo_tune)
                }
            }
        }
    }
}
