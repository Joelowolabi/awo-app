package app.awo.ui.looks

import app.awo.ui.components.topFade
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import app.awo.R
import app.awo.data.Looks
import app.awo.data.Photo
import app.awo.data.Prefs
import app.awo.data.Previews
import app.awo.edit.Look
import app.awo.edit.Recipe
import app.awo.ui.components.AwoIconButton
import app.awo.ui.components.AwoMenu
import app.awo.ui.components.Btn
import app.awo.ui.components.FolderKind
import app.awo.ui.components.LocalHaptics
import app.awo.ui.components.MenuItem
import app.awo.ui.components.ScreenTitle
import app.awo.ui.components.StateMessage
import app.awo.ui.gallery.photoCount
import app.awo.ui.gallery.screenTop
import app.awo.ui.theme.Awo
import app.awo.ui.theme.AwoSpace
import app.awo.ui.theme.AwoType
import kotlinx.coroutines.launch

/** How the looks are listed. Dragging works in the first two. */
enum class LookSort(val label: String, val says: String) {
    Favourites("Favourites first", "favourites first"), Mine("My order", "in your order"), Used("Most used", "most used first"), Name("Name", "by name");
    fun sort(l: List<Look>, used: Map<String, Int>) = when (this) { Favourites -> l.sortedByDescending { it.favourite }; Mine -> l; Used -> l.sortedByDescending { used[it.id] ?: 0 }; Name -> l.sortedBy { it.name.lowercase() } }
    val draggable get() = this == Favourites || this == Mine
}

/** The photo a look is shown on: the one the user chose, or the newest photo if that one is gone. */
fun referencePhoto(look: Look, photos: List<Photo>): Photo? = photos.firstOrNull { it.id == look.photoId && !it.isRaw } ?: photos.firstOrNull { it.isCamera && !it.isRaw } ?: photos.firstOrNull { !it.isRaw }

/** Every look on its reference photo. Tap opens it; hold and drag to reorder. */
@Composable
fun LooksScreen(photos: List<Photo>, onOpen: (Look) -> Unit, onNew: () -> Unit, onImport: () -> Unit, onBorrow: () -> Unit) {
    val context = LocalContext.current
    val h = LocalHaptics.current
    val looks = Looks(context)
    val prefs = Prefs(context)
    val all by looks.list.collectAsState()
    val uses by looks.uses.collectAsState()
    val used = remember(uses) { uses.groupBy { it.lookId }.mapValues { (_, l) -> l.distinctBy { it.source }.size } }
    var sort by remember { mutableStateOf(LookSort.entries.firstOrNull { it.name == prefs.string("lookSort") } ?: LookSort.Favourites) }
    val list = all ?: return
    val sorted = remember(list, sort, used) { sort.sort(list, used) }
    var order by remember { mutableStateOf(sorted) }
    LaunchedEffect(sorted) { order = sorted }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val state = rememberLazyListState()
        val scope = rememberCoroutineScope()
        var held by remember { mutableStateOf<String?>(null) }
        var dy by remember { mutableFloatStateOf(0f) }
        fun move(id: String, to: Int) {
            val from = order.indexOfFirst { it.id == id }; if (from < 0 || to !in order.indices || to == from) return
            if (sort == LookSort.Favourites && order[from].favourite != order[to].favourite) return
            order = order.toMutableList().apply { add(to, removeAt(from)) }
        }
        LazyColumn(
            // While a look is held the list must not take the movement for a scroll, or it would drop the look
            state = state, userScrollEnabled = held == null, modifier = Modifier.fillMaxSize().topFade().pointerInput(sort) {
                if (!sort.draggable) return@pointerInput
                detectDragGesturesAfterLongPress(
                    onDragStart = { o -> state.layoutInfo.visibleItemsInfo.firstOrNull { o.y.toInt() in it.offset + state.layoutInfo.beforeContentPadding..it.offset + it.size + state.layoutInfo.beforeContentPadding && it.key is String && it.key != "title" }?.let { held = it.key as String; dy = 0f; h.selectStart() } },
                    onDragEnd = { if (held != null) looks.reorder(order.map { it.id }); held = null }, onDragCancel = { held = null; looks.reorder(order.map { it.id }) },
                ) { ch, d ->
                    val id = held ?: return@detectDragGesturesAfterLongPress
                    ch.consume(); dy += d.y
                    val info = state.layoutInfo.visibleItemsInfo; val me = info.firstOrNull { it.key == id } ?: return@detectDragGesturesAfterLongPress
                    val mid = me.offset + dy + me.size / 2
                    info.firstOrNull { it.key != id && it.key != "title" && mid.toInt() in it.offset..it.offset + it.size }?.let { over ->
                        val before = order; move(id, before.indexOfFirst { it.id == over.key })
                        if (before !== order) { dy -= over.offset - me.offset; h.dragTile() }
                    }
                    val edge = 90 * density
                    if (ch.position.y > size.height - edge) scope.launch { dy += state.scrollBy(12f) } else if (ch.position.y < edge) scope.launch { dy += state.scrollBy(-12f) }
                }
            },
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = screenTop(), bottom = 130.dp), verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(key = "title") {
                Column(Modifier.padding(bottom = AwoSpace.s2)) {
                    ScreenTitle("Looks") {
                        if (list.size > 1) AwoMenu(LookSort.entries.map { s -> MenuItem(s.label, checked = s == sort) { sort = s; prefs.set("lookSort", s.name) } }) { open -> AwoIconButton(R.drawable.ic_awo_sort, "Sort, ${sort.label}", open) }
                        AwoMenu(listOf(MenuItem("New look from a photo", R.drawable.ic_awo_image, onPick = onNew), MenuItem("Look from any picture", R.drawable.ic_awo_colour, onPick = onBorrow), MenuItem("Bring in a look file", R.drawable.ic_awo_file_import, onPick = onImport))) { open -> AwoIconButton(R.drawable.ic_awo_plus, "Add a look", open, kind = Btn.Primary) }
                    }
                    if (list.isNotEmpty()) Text("Each look on its reference photo · ${sort.says}", style = AwoType.secondary, color = Awo.c.text2, modifier = Modifier.padding(top = AwoSpace.s3))
                }
            }
            itemsIndexed(order, key = { _, l -> l.id }) { i, l ->
                val ref = remember(l.photoId, photos) { referencePhoto(l, photos) }
                val image by produceState<ImageBitmap?>(null, ref?.id, l.edit, l.groups, l.intensity) { value = ref?.let { Previews.render(context, it, Recipe(l.applied, l.intensity), 1280) } }
                val n = used[l.id] ?: 0; val mine = held == l.id
                LookSlab(
                    l.name, if (n == 0) "Not used yet" else photoCount(n), l.intensity, l.favourite, image,
                    Modifier.then(if (mine) Modifier else Modifier.animateItem()).zIndex(if (mine) 1f else 0f).graphicsLayer { if (mine) { translationY = dy; scaleX = 1.02f; scaleY = 1.02f } }
                        .clickable(remember { MutableInteractionSource() }, null) { onOpen(l) }
                        .semantics(mergeDescendants = true) {
                            contentDescription = "${l.name}, ${if (n == 0) "not used yet" else "used on ${photoCount(n)}"}, strength ${l.intensity} percent" + if (l.favourite) ", favourite" else ""
                            if (sort.draggable) customActions = listOf(CustomAccessibilityAction("Move up") { move(l.id, i - 1); looks.reorder(order.map { it.id }); true }, CustomAccessibilityAction("Move down") { move(l.id, i + 1); looks.reorder(order.map { it.id }); true })
                        }, i,
                )
            }
        }
        if (list.isEmpty()) Box(Modifier.fillMaxSize(), contentAlignment = BiasAlignment(0f, -.12f)) {
            StateMessage("No looks yet", "Edit a photo you love, then save it as a look. You'll apply it to others in one tap.", folder = FolderKind.Looks, action = "Pick a photo", primary = true, second = "Bring in a look file", onSecond = onImport, onAction = onNew)
        }
    }
    LaunchedEffect(Unit) { looks.refresh() }
}
