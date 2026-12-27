package app.awo.ui.gallery

import androidx.compose.ui.graphics.graphicsLayer
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.compose.ui.unit.round
import androidx.compose.ui.unit.toIntRect
import app.awo.R
import app.awo.data.AutoStyle
import app.awo.data.Photo
import app.awo.data.PhotoFilter
import app.awo.data.Thumbnails
import app.awo.ui.components.AwoButton
import app.awo.ui.components.AwoIcon
import app.awo.ui.components.AwoIconButton
import app.awo.ui.components.Btn
import app.awo.ui.components.FilterChip
import app.awo.ui.components.FolderKind
import app.awo.ui.components.LocalHaptics
import app.awo.ui.components.LocalSnack
import app.awo.ui.components.Pill
import app.awo.ui.components.ScreenTitle
import app.awo.ui.components.Snack
import app.awo.ui.components.StateMessage
import app.awo.ui.components.awoSurface
import app.awo.ui.components.rememberSlow
import app.awo.ui.components.skeleton
import app.awo.ui.components.topFade
import app.awo.ui.theme.AWO_NAME
import app.awo.ui.theme.Awo
import app.awo.ui.theme.AwoDuration
import app.awo.ui.theme.AwoLayout
import app.awo.ui.theme.AwoNeutral
import app.awo.ui.theme.AwoRadius
import app.awo.ui.theme.AwoSpace
import app.awo.ui.theme.AwoType
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt

/** An item in the grid: a day's header, one photo, or the rest of a row left empty so what follows starts a new one. */
internal sealed interface Entry {
    val key: Any
    val day: LocalDate
    /** [span] 0: the date runs across the width. Otherwise the day shares a row, its date over its own [span] photos. */
    data class Header(override val day: LocalDate, val label: String, val count: Int, val span: Int = 0) : Entry { override val key get() = "d$day" }
    data class Tile(val photo: Photo, val index: Int) : Entry { override val key get() = photo.id; override val day get() = photo.day }
    data class Gap(override val day: LocalDate, val span: Int, val tag: Char) : Entry { override val key get() = "g$day$tag" }
}

internal fun dayLabel(day: LocalDate, today: LocalDate = LocalDate.now()): String = when {
    day == today -> "Today"
    day == today.minusDays(1) -> "Yesterday"
    day.year == today.year -> day.format(DateTimeFormatter.ofPattern("EEE, d MMM", Locale.getDefault()))
    else -> day.format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.getDefault()))
}

/**
 * The grid's items for [columns] across. Small days share a row ([dayRows]); [fits] says if a day's photos are wide
 * enough for its date. Days in [own] keep a row of their own, as their header says more than the date.
 */
internal fun entriesOf(photos: List<Photo>, columns: Int = 3, own: Set<LocalDate> = emptySet(), fits: (photos: Int) -> Boolean = { true }): List<Entry> {
    val today = LocalDate.now()
    val days = ArrayList<IntRange>()
    var i = 0
    while (i < photos.size) {
        var j = i
        while (j < photos.size && photos[j].day == photos[i].day) j++
        days += i until j; i = j
    }
    val out = ArrayList<Entry>(photos.size + days.size * 2)
    var fill = 0                                                          // photos on the grid's current row
    fun endRow(day: LocalDate, tag: Char) { if (fill in 1 until columns) out += Entry.Gap(day, columns - fill, tag); fill = 0 }
    for (run in dayRows(days.map { it.count() }, columns) { d -> fits(days[d].count()) && photos[days[d].first].day !in own }) {
        if (run.count() == 1) {
            val r = days[run.first]; val day = photos[r.first].day
            out += Entry.Header(day, dayLabel(day, today), r.count())
            for (k in r) out += Entry.Tile(photos[k], k)
            fill = r.count() % columns
        } else {
            // A row of small days: their dates side by side, then their photos under them
            val first = photos[days[run.first].first].day
            endRow(first, 'a')
            for (d in run) { val r = days[d]; val day = photos[r.first].day; out += Entry.Header(day, dayLabel(day, today), r.count(), r.count()) }
            fill = run.sumOf { days[it].count() }; endRow(first, 'b')
            for (d in run) for (k in days[d]) out += Entry.Tile(photos[k], k)
            fill = run.sumOf { days[it].count() }
        }
    }
    return out
}

fun number(n: Int): String = NumberFormat.getIntegerInstance().format(n)
fun photoCount(n: Int) = if (n == 1) "1 photo" else "${number(n)} photos"

/** Content starts here: clear of the camera hole, at least the design's 50 dp. */
@Composable
fun screenTop(): Dp = max(WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 8.dp, 50.dp)

private fun gutter(columns: Int) = when (columns) { 3 -> AwoLayout.grid3Gutter; 4 -> AwoLayout.grid4Gutter; else -> AwoLayout.grid6Gutter }
internal fun tileRadius(columns: Int) = when (columns) { 3 -> AwoRadius.m; 4 -> AwoRadius.s; else -> AwoRadius.xs }

/** [stack] is the look stack that leads the screen; it steps aside while selecting. */
@Composable
fun GalleryScreen(
    model: GalleryModel, partialAccess: Boolean, onManageAccess: () -> Unit, onOpen: (Int) -> Unit,
    titleActions: (@Composable () -> Unit)? = null, stack: (@Composable () -> Unit)? = null,
) {
    val shown by model.shown.collectAsState()
    val filter by model.filter.collectAsState()
    val columns by model.columns.collectAsState()
    val selected by model.selected.collectAsState()
    val selecting by model.selecting.collectAsState()
    val failed by model.loadFailed.collectAsState()
    val context = LocalContext.current
    val photos = shown
    val slow = rememberSlow(photos == null)

    val header: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth().padding(top = screenTop())) {
            ScreenTitle(if (selecting) "Select photos" else "Photos") {
                if (!selecting) {
                    titleActions?.invoke()
                    if (!photos.isNullOrEmpty()) AwoIconButton(R.drawable.ic_awo_select, "Select photos", model::startSelecting)
                    AwoIconButton(R.drawable.ic_awo_camera, "Open camera", { openCamera(context) }, kind = Btn.Primary, iconSize = 22.dp)
                }
            }
            if (stack != null && filter != PhotoFilter.Edited && photos?.isEmpty() != true) Box {
                stack()
                // Stays in place while selecting, so no photo moves from under the finger; it just can't be used
                if (selecting) Box(Modifier.matchParentSize().pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() } } })
            } else Spacer(Modifier.height(AwoSpace.s6))
            Chips(model, filter)
            if (partialAccess) PartialAccessRow(onManageAccess)
        }
    }

    when {
        photos == null -> Column(Modifier.fillMaxSize().padding(horizontal = AwoLayout.margin)) { header(); if (slow) SkeletonGrid(columns) }
        photos.isEmpty() -> Column(Modifier.fillMaxSize().padding(horizontal = AwoLayout.margin)) {
            header()
            Box(Modifier.fillMaxWidth().weight(1f).padding(bottom = 92.dp), contentAlignment = androidx.compose.ui.BiasAlignment(0f, -.35f)) {
                if (failed) StateMessage("Couldn't read your photos", "The photo library didn't answer. Your photos are safe.", folder = FolderKind.Error, folderLabel = "Photos", action = "Try again", onAction = model::reload)
                else EmptyState(filter, model::setFilter) { openCamera(context) }
            }
        }
        else -> PhotoGrid(photos, columns, selected, selecting, model, onOpen, header)
    }
}

@Composable
private fun Chips(model: GalleryModel, filter: PhotoFilter) {
    val counts by model.counts.collectAsState()
    val loaded by model.all.collectAsState()
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(AwoSpace.s4)) {
        PhotoFilter.entries.forEach { f ->
            FilterChip(f.label, if (loaded == null) "–" else number(counts.of(f)), f == filter) { model.setFilter(f) }
        }
    }
}

/** Shown while the user has shared only some photos: says so, and offers to change it. */
@Composable
private fun PartialAccessRow(onManageAccess: () -> Unit) {
    Row(
        Modifier.padding(top = AwoSpace.s5).fillMaxWidth().awoSurface(RoundedCornerShape(AwoRadius.m)).padding(start = AwoSpace.s6, end = AwoSpace.s2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("$AWO_NAME sees only the photos you chose", style = AwoType.secondary, color = Awo.c.text2, modifier = Modifier.weight(1f))
        AwoButton("Change", onManageAccess, kind = Btn.Text)
    }
}

@Composable
private fun EmptyState(filter: PhotoFilter, onFilter: (PhotoFilter) -> Unit, onCamera: () -> Unit) = when (filter) {
    PhotoFilter.Camera -> StateMessage("No camera photos yet", "Take one with the Pixel camera and it shows up here right away.", folder = FolderKind.Photos, action = "Open camera", primary = true, onAction = onCamera)
    PhotoFilter.All -> StateMessage("No photos on this phone", "Take one with the Pixel camera and it shows up here right away.", folder = FolderKind.Photos, action = "Open camera", primary = true, onAction = onCamera)
    PhotoFilter.Edited -> StateMessage("No edited copies yet", "Copies you save land in Pictures/Awo, next to their originals.", folder = FolderKind.Copies, action = "Show Camera") { onFilter(PhotoFilter.Camera) }
}

/** Loading: the real layout with the lights off, one sweep of light running across it. */
@Composable
private fun SkeletonGrid(columns: Int) {
    val g = gutter(columns); val shape = RoundedCornerShape(tileRadius(columns))
    Column(Modifier.fillMaxSize().padding(top = AwoSpace.s7).semantics { contentDescription = "Loading photos" }, verticalArrangement = Arrangement.spacedBy(g)) {
        Box(Modifier.width(72.dp).height(18.dp).skeleton(Pill))
        Spacer(Modifier.height(AwoSpace.s1))
        repeat(18 / columns + 2) { r ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(g)) {
                repeat(columns) { c -> Box(Modifier.weight(1f).aspectRatio(1f).skeleton(shape, r * columns + c)) }
            }
        }
    }
}

private class DragRange { var from: Int? = null; var to: Int? = null; var before: Set<Long> = emptySet(); var full = false; var at = Offset.Zero }

@Composable
private fun PhotoGrid(
    photos: List<Photo>, columns: Int, selected: Set<Long>, selecting: Boolean, model: GalleryModel, onOpen: (Int) -> Unit, header: @Composable () -> Unit,
) {
    val g = gutter(columns)
    val width = LocalConfiguration.current.screenWidthDp.dp
    // A day whose header says Auto-style has new copies waiting keeps its own row, where there is room to say so
    val fresh by AutoStyle(LocalContext.current).shots.collectAsState()
    val news = remember(fresh, photos) { val ids = fresh.map { it.photo }.toSet(); if (ids.isEmpty()) emptySet() else photos.filter { it.id in ids }.map { it.day }.toSet() }
    // A day can share a row when its photos are wide enough for its date and, in choosing, its circle
    val entries = remember(photos, columns, width, news) {
        val tile = (width - AwoLayout.margin * 2 - g * (columns - 1)) / columns
        entriesOf(photos, columns, news) { n -> tile * n + g * (n - 1) >= 112.dp }
    }
    val indexOfId = remember(photos) { HashMap<Long, Int>(photos.size * 2).apply { photos.forEachIndexed { i, p -> put(p.id, i) } } }
    val state = rememberLazyGridState()
    val h = LocalHaptics.current
    val snack = LocalSnack.current
    val styled by model.styledNames.collectAsState()
    val filter by model.filter.collectAsState()
    val autoScroll = remember { mutableFloatStateOf(0f) }
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val marginPx = with(density) { AwoLayout.margin.toPx() }
    val thumbPx = remember(columns) { with(density) { (400.dp / columns).roundToPx() }.coerceIn(128, 512) }
    val currentSelected by rememberUpdatedState(selected)
    val ruler by model.scrubbing.collectAsState()
    val dayTop = with(density) { (screenTop() - 19.dp).roundToPx() }
    DisposableEffect(Unit) { onDispose { model.scrubbing.value = false } }
    val refuse = { h.refused(); snack(Snack("200 photos at most in one go")) }

    var lastFilter by remember { mutableStateOf(filter) }
    LaunchedEffect(filter) { if (filter != lastFilter) { lastFilter = filter; state.scrollToItem(0) } }

    // A range being dragged out: where it started, where it reaches, and what was chosen before it.
    val drag = remember { DragRange() }
    fun keyAt(hit: Offset): Long? = state.layoutInfo.visibleItemsInfo.find { it.size.toIntRect().contains(Offset(hit.x - marginPx, hit.y).round() - it.offset) }?.key as? Long
    fun reach() {
        val a = drag.from ?: return; val i = keyAt(drag.at)?.let { indexOfId[it] } ?: return
        if (i == drag.to) return
        drag.to = i
        val range = if (i >= a) a..i else i..a
        val ok = model.setSelection(LinkedHashSet(drag.before).apply { range.forEach { add(photos[it].id) } })
        if (ok) { h.dragTile(); drag.full = false } else if (!drag.full) { drag.full = true; refuse() }
    }
    // Keep scrolling while the finger sits near the top or bottom edge, and take what comes by under it.
    LaunchedEffect(autoScroll.floatValue) {
        if (autoScroll.floatValue != 0f) while (isActive) { state.scrollBy(autoScroll.floatValue); reach(); delay(10) }
    }

    // Pinch to change density: 3, 4 or 6 columns. Only two-finger gestures are taken; one finger still scrolls.
    val pinch = Modifier.pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false)
            var z = 1f
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.changes.count { it.pressed } >= 2) {
                    z *= event.calculateZoom()
                    event.changes.forEach { it.consume() }
                    if (z > 1.3f) { if (model.zoomColumns(bigger = true)) h.zero(); z = 1f }
                    if (z < .77f) { if (model.zoomColumns(bigger = false)) h.zero(); z = 1f }
                }
            } while (event.changes.any { it.pressed })
        }
    }

    // Long-press starts selecting; dragging across tiles takes the whole range.
    val dragSelect = Modifier.pointerInput(entries) {
        fun end() { drag.from = null; autoScroll.floatValue = 0f }
        detectDragGesturesAfterLongPress(
            onDragStart = { offset ->
                keyAt(offset)?.let { key ->
                    val i = indexOfId[key] ?: return@let
                    h.selectStart()
                    drag.before = currentSelected; drag.from = i; drag.to = i; drag.full = false; drag.at = offset
                    model.setSelection(drag.before + key)
                }
            },
            onDragEnd = ::end, onDragCancel = ::end,
            onDrag = { change, _ ->
                if (drag.from == null) return@detectDragGesturesAfterLongPress
                change.consume(); drag.at = change.position
                val edge = with(density) { 96.dp.toPx() }
                val y = change.position.y; val height = size.height
                autoScroll.floatValue = when { y > height - edge -> (y - (height - edge)) / 5f; y < edge -> -(edge - y) / 5f; else -> 0f }
                reach()
            },
        )
    }

    Box(Modifier.fillMaxSize()) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns), state = state,
            horizontalArrangement = Arrangement.spacedBy(gutter(columns)),
            verticalArrangement = Arrangement.spacedBy(gutter(columns)),
            contentPadding = PaddingValues(start = AwoLayout.margin, end = AwoLayout.margin, bottom = 128.dp),
            modifier = Modifier.fillMaxSize().topFade().then(pinch).then(dragSelect),
        ) {
            item(key = "top", span = { GridItemSpan(maxLineSpan) }, contentType = "top") { header() }
            items(
                count = entries.size, key = { entries[it].key },
                span = {
                    when (val e = entries[it]) {
                        is Entry.Header -> if (e.span > 0) GridItemSpan(e.span) else GridItemSpan(maxLineSpan)
                        is Entry.Gap -> GridItemSpan(e.span)
                        is Entry.Tile -> GridItemSpan(1)
                    }
                },
                contentType = { when (entries[it]) { is Entry.Header -> "day"; is Entry.Gap -> "gap"; is Entry.Tile -> "photo" } },
            ) { i ->
                when (val e = entries[i]) {
                    is Entry.Header -> DayHeader(e, columns, selecting, photos, selected, model, refuse) { model.scrubbing.value = true }
                    is Entry.Gap -> Spacer(Modifier.fillMaxWidth())
                    is Entry.Tile -> PhotoTile(
                        photo = e.photo, px = thumbPx, columns = columns, selected = e.photo.id in selected, selecting = selecting,
                        styled = !e.photo.isAwoCopy && e.photo.baseName in styled, model = model, onOpen = { onOpen(e.index) },
                        onToggle = { if (!model.toggle(e.photo.id)) refuse() else h.zero() },
                        // no fade out: when the filter changes and the grid jumps to its top, tiles fading out stayed for good
                        modifier = Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null, placementSpec = tween(AwoDuration.standard)),
                    )
                }
            }
            item(key = "footer", span = { GridItemSpan(maxLineSpan) }, contentType = "footer") {
                Text(photoCount(photos.size), style = AwoType.caption, color = Awo.c.text3, modifier = Modifier.fillMaxWidth().padding(vertical = AwoSpace.s6), textAlign = TextAlign.Center)
            }
        }

        StickyDay(state, entries, columns) { model.scrubbing.value = true }
        if (entries.size > 60 && !ruler) {
            ScrollThumb(state, entries, Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(top = 120.dp, bottom = 120.dp)) { i -> scope.launch { state.scrollToItem(i) } }
        }
        if (ruler) DateRuler(photos, entries, styled, state, dayTop) { model.scrubbing.value = false }
    }
}

/** The day you're in stays at the top while its photos scroll under it. */
@Composable
private fun StickyDay(state: LazyGridState, entries: List<Entry>, columns: Int, onTap: () -> Unit) {
    // Item 0 is the header block, so entry n is item n + 1. The row under the sticky bar is what it should name.
    val pin = with(LocalDensity.current) { (screenTop() - 14.dp).roundToPx() }
    val index by remember(entries, pin) {
        derivedStateOf {
            val items = state.layoutInfo.visibleItemsInfo
            val bar = items.firstOrNull { it.index > 0 && it.offset.y + it.size.height > 150 }
            // Before the grid's first layout there is nothing under the bar: hidden, so it never flashes over the title
            if (items.isEmpty() || items.any { it.index == 0 && it.offset.y + it.size.height > pin }) -1 else (bar?.index ?: 1) - 1
        }
    }
    val a by animateFloatAsState(if (index >= 0) 1f else 0f, tween(AwoDuration.quick), label = "sticky")
    if (a == 0f) return
    val heads = remember(index, entries) { pinnedDays(entries, index) }
    if (heads.isEmpty()) return
    val g = Awo.c.ground
    Box(
        Modifier.fillMaxWidth().alpha(a).drawBehind {
            // Solid behind the words, then a short fade, so photos never show through the date.
            val solid = (size.height - 22.dp.toPx()) / size.height
            drawRect(Brush.verticalGradient(0f to g, solid to g, 1f to g.copy(alpha = 0f)))
        }.padding(top = screenTop() - 12.dp, bottom = 12.dp),
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val width = maxWidth
            Row(
                Modifier.fillMaxWidth().clickable(onClickLabel = "Pick a date", onClick = onTap).heightIn(min = 48.dp).padding(horizontal = AwoLayout.margin),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val head = heads[0]
                if (head.span == 0) {
                    Text(head.label, style = AwoType.body, color = Awo.c.text1, modifier = Modifier.weight(1f))
                    Text(photoCount(head.count), style = AwoType.secondary, color = Awo.c.text3)
                } else {
                    // Small days sharing the row: each date over its own photos, as in the row itself
                    val gap = gutter(columns); val tile = (width - AwoLayout.margin * 2 - gap * (columns - 1)) / columns
                    heads.forEachIndexed { n, h ->
                        if (n > 0) Spacer(Modifier.width(gap))
                        Text(h.label, style = AwoType.body, color = Awo.c.text1, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(tile * h.span + gap * (h.span - 1)))
                    }
                }
            }
        }
    }
}

private fun Entry.packed() = this is Entry.Header && span > 0

/** The day or days whose row is under the pinned bar: one day, or the small days that share that row. */
internal fun pinnedDays(entries: List<Entry>, index: Int): List<Entry.Header> {
    if (entries.isEmpty()) return emptyList()
    var i = index.coerceIn(0, entries.size - 1)
    while (i > 0 && entries[i] !is Entry.Header) i--
    while (i > 0 && entries[i].packed() && entries[i - 1].packed()) i--
    val first = entries[i] as? Entry.Header ?: return emptyList()
    if (first.span == 0) return listOf(first)
    val out = ArrayList<Entry.Header>()
    while (i < entries.size && entries[i].packed()) { out += entries[i] as Entry.Header; i++ }
    return out
}

@Composable
private fun DayHeader(h: Entry.Header, columns: Int, selecting: Boolean, photos: List<Photo>, selected: Set<Long>, model: GalleryModel, refuse: () -> Unit, onDate: () -> Unit) {
    val c = Awo.c
    if (h.span > 0) {
        // A small day beside others: its date over its own photos. In choosing, a day of two or more takes or
        // leaves all of them from its header, with a circle like the photos' own over theirs; a day of one is its photo.
        val ids = remember(photos, h.day) { photos.filter { it.day == h.day }.map { it.id } }
        val all = selecting && ids.all { it in selected }
        val whole = selecting && h.count > 1
        Row(
            Modifier.fillMaxWidth()
                .then(
                    if (whole) Modifier.toggleable(all, role = Role.Checkbox, onValueChange = { if (!model.setSelection(if (all) selected - ids.toSet() else selected + ids)) refuse() })
                    else if (selecting) Modifier
                    else Modifier.clickable(onClickLabel = "Pick a date", onClick = onDate),
                )
                .heightIn(min = 52.dp).padding(top = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(h.label, style = AwoType.body, color = c.text1, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).semantics { heading() })
            // The same circle as on the photos below, at the same size and the same distance from the edge
            if (whole) SelectCircle(all, small = columns == 6, modifier = Modifier.padding(start = AwoSpace.s3, end = if (columns == 6) AwoSpace.s2 else AwoSpace.s4))
        }
        return
    }
    Row(
        Modifier.fillMaxWidth().then(if (selecting) Modifier else Modifier.clickable(onClickLabel = "Pick a date", onClick = onDate)).heightIn(min = 52.dp).padding(top = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(h.label, style = AwoType.body, color = c.text1, modifier = Modifier.weight(1f).semantics { heading() })
        if (selecting) {
            // Take or leave a whole day in one tap.
            val ids = remember(photos, h.day) { photos.filter { it.day == h.day }.map { it.id } }
            val all = ids.all { it in selected }
            AwoButton(if (all) "Deselect day" else "Select day", { if (!model.setSelection(if (all) selected - ids.toSet() else selected + ids)) refuse() }, kind = Btn.Text, compact = true, modifier = Modifier.height(42.dp).offset(x = 14.dp))
        } else {
            // The day's header says when Auto-style has new copies waiting
            val fresh by AutoStyle(LocalContext.current).shots.collectAsState()
            val n = remember(fresh, photos, h.day) { val ids = fresh.map { it.photo }.toSet(); if (ids.isEmpty()) 0 else photos.count { it.day == h.day && it.id in ids } }
            Text(if (n > 0) "$n new · styled" else photoCount(h.count), style = AwoType.secondary, color = c.text3)
        }
    }
}

@Composable
private fun PhotoTile(
    photo: Photo, px: Int, columns: Int, selected: Boolean, selecting: Boolean, styled: Boolean,
    model: GalleryModel, onOpen: () -> Unit, onToggle: () -> Unit, modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val c = Awo.c
    var missing by remember(photo.uri) { mutableStateOf(false) }
    val bitmap by produceState(Thumbnails.cached(photo.uri, px), photo.uri, px) {
        if (value == null) { value = Thumbnails.thumbnail(context, photo.uri, px); missing = value == null }
    }
    DisposableEffect(photo.id) { onDispose { model.tileBounds.remove(photo.id) } }
    val shrink by animateFloatAsState(if (selected) .88f else 1f, tween(AwoDuration.quick), label = "select")
    val inner by animateDpAsState(if (selected && columns == 3) AwoRadius.s else tileRadius(columns), tween(AwoDuration.quick), label = "corner")
    val shape = RoundedCornerShape(tileRadius(columns))
    val description = "Photo, ${photo.day.dayOfMonth} ${photo.day.month.getDisplayName(TextStyle.FULL, Locale.getDefault())}" +
        (if (photo.isRaw) ", RAW" else "") + (if (styled) ", has an edited copy" else "")
    Box(
        modifier
            .aspectRatio(1f)
            .onGloballyPositioned { model.tileBounds[photo.id] = it.boundsInRoot() }
            .clip(shape)
            .background(if (missing) c.skeleton else c.skeletonGlow)
            .then(
                if (selecting) Modifier.toggleable(selected, role = Role.Checkbox, onValueChange = { onToggle() })
                else Modifier.clickable(role = Role.Image, onClickLabel = "Open", onClick = onOpen),
            )
            .semantics { contentDescription = description; if (selecting) stateDescription = if (selected) "Selected" else "Not selected" },
    ) {
        bitmap?.let { Image(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().scale(shrink).clip(RoundedCornerShape(inner))) }
        if (missing) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { AwoIcon(R.drawable.ic_awo_image, 24.dp, c.text3) }
        if (columns < 6) {
            if (styled) TileBadge(AWO_NAME, false, Modifier.align(Alignment.BottomStart).padding(AwoSpace.s4))
            if (photo.isRaw) TileBadge("RAW", true, Modifier.align(Alignment.BottomEnd).padding(AwoSpace.s4))
        }
        if (selected) Box(Modifier.fillMaxSize().border(3.dp, c.selected, shape))
        if (selecting) SelectCircle(selected, columns == 6, Modifier.align(Alignment.TopEnd).padding(if (columns == 6) AwoSpace.s2 else AwoSpace.s4))
    }
}

/** The circle that shows something is chosen: on a photo, and on a small day's date. */
@Composable
private fun SelectCircle(selected: Boolean, small: Boolean, modifier: Modifier = Modifier) {
    val c = Awo.c
    Box(
        modifier.size(if (small) 18.dp else 24.dp).clip(CircleShape)
            .then(if (selected) Modifier.background(c.selected) else Modifier.background(Color.Black.copy(.2f)).border(2.dp, Color.White.copy(.85f), CircleShape)),
        contentAlignment = Alignment.Center,
    ) { if (selected) AwoIcon(R.drawable.ic_awo_check, if (small) 12.dp else 15.dp, c.onSelected) }
}

/** Frosted pill on a tile: the name for styled photos, RAW for DNGs. */
@Composable
internal fun TileBadge(text: String, number: Boolean, modifier: Modifier = Modifier) {
    Box(
        modifier.height(22.dp).clip(Pill).background(Color.Black.copy(if (number) .45f else .28f)).background(Color.White.copy(if (number) 0f else .16f))
            .border(1.dp, Color.White.copy(if (number) 0f else .3f), Pill).padding(horizontal = AwoSpace.s4),
        contentAlignment = Alignment.Center,
    ) { Text(text, style = if (number) AwoType.caption.copy(fontFamily = AwoType.numXs.fontFamily) else AwoType.caption, color = AwoNeutral.N100) }
}

/** Fast scrolling: a handle on the right edge while the list moves; drag it and a label says where you are. */
@Composable
private fun ScrollThumb(state: LazyGridState, entries: List<Entry>, modifier: Modifier, onJump: (Int) -> Unit) {
    var dragging by remember { mutableStateOf(false) }
    var fraction by remember { mutableFloatStateOf(0f) }
    val h = LocalHaptics.current
    val shown by remember(entries) { derivedStateOf { if (dragging) fraction else (state.firstVisibleItemIndex.toFloat() / entries.size).coerceIn(0f, 1f) } }
    var lingering by remember { mutableStateOf(false) }
    LaunchedEffect(state.isScrollInProgress, dragging) { if (state.isScrollInProgress || dragging) lingering = true else { delay(900); lingering = false } }
    val visible by animateFloatAsState(if (lingering) 1f else 0f, tween(AwoDuration.standard), label = "thumb")
    if (visible == 0f && !dragging) return
    fun dayAt(f: Float): LocalDate = entries[(f * (entries.size - 1)).roundToInt()].day
    BoxWithConstraints(
        modifier.width(48.dp).alpha(visible).pointerInput(entries) {
            fun at(y: Float) {
                val old = dayAt(fraction)
                fraction = (y / size.height).coerceIn(0f, 1f)
                val new = dayAt(fraction)
                if (old.month != new.month || old.year != new.year) h.mark()
                onJump((fraction * (entries.size - 1)).roundToInt() + 1)
            }
            detectVerticalDragGestures(onDragStart = { dragging = true; at(it.y) }, onDragEnd = { dragging = false }, onDragCancel = { dragging = false }) { change, _ -> change.consume(); at(change.position.y) }
        },
    ) {
        val y = (maxHeight - 48.dp) * shown
        Box(Modifier.align(Alignment.TopEnd).offset(y = y).padding(end = AwoSpace.s2).size(32.dp, 48.dp).awoSurface(Pill), contentAlignment = Alignment.Center) { AwoIcon(R.drawable.ic_awo_sort, 18.dp) }
        if (dragging) Box(
            Modifier.align(Alignment.TopEnd).offset { IntOffset(-44.dp.roundToPx(), (y + 4.dp).roundToPx()) }.height(40.dp).awoSurface(Pill).padding(horizontal = 15.dp),
            contentAlignment = Alignment.Center,
        ) { Text(dayAt(shown).format(DateTimeFormatter.ofPattern("MMM yyyy", Locale.getDefault())), style = AwoType.labelS, color = Awo.c.text1, maxLines = 1, softWrap = false) }
    }
}

fun openCamera(context: Context) { runCatching { context.startActivity(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)) } }

/** Share through the system share sheet. */
fun shareMany(context: Context, uris: List<Uri>) {
    if (uris.isEmpty()) return
    val send = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
    else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
    send.type = "image/*"
    send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    try { context.startActivity(Intent.createChooser(send, null)) } catch (_: ActivityNotFoundException) {}
}
