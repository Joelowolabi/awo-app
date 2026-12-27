package app.awo.ui.batch

import app.awo.ui.components.topFade
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.awo.R
import app.awo.data.Batch
import app.awo.data.BatchItem
import app.awo.data.BatchState
import app.awo.data.Batches
import app.awo.data.ItemState
import app.awo.data.Photo
import app.awo.data.Previews
import app.awo.data.Thumbnails
import app.awo.ui.components.AwoButton
import app.awo.ui.components.AwoIcon
import app.awo.ui.components.AwoProgress
import app.awo.ui.components.AwoSheet
import app.awo.ui.components.BottomFade
import app.awo.ui.components.Btn
import app.awo.ui.components.FolderKind
import app.awo.ui.components.GlassFolder
import app.awo.ui.components.LocalHaptics
import app.awo.ui.components.RimState
import app.awo.ui.components.RowGroup
import app.awo.ui.components.ScreenTitle
import app.awo.ui.components.SettingRow
import app.awo.ui.components.StateMessage
import app.awo.ui.components.skeleton
import app.awo.ui.gallery.photoCount
import app.awo.ui.gallery.screenTop
import app.awo.ui.theme.Awo
import app.awo.ui.theme.AwoLayout
import app.awo.ui.theme.AwoNeutral
import app.awo.ui.theme.AwoRadius
import app.awo.ui.theme.AwoSpace
import app.awo.ui.theme.AwoType

/** The batch being saved, how the last one went, or how to start one. */
@Composable
fun BatchScreen(photos: List<Photo>, onSelect: () -> Unit, onView: () -> Unit, onUndo: () -> Unit) {
    val context = LocalContext.current; val batches = Batches(context)
    val b = batches.now.collectAsState().value
    val byId = remember(photos) { photos.associateBy { it.id } }
    when {
        b == null || b.items.isEmpty() -> Box(Modifier.fillMaxSize().padding(top = screenTop()).padding(horizontal = 16.dp)) {
            ScreenTitle("Batch")
            StateMessage("Nothing to save right now", "Select photos, pick a look and check each one, then save them all. Progress shows here.", Modifier.align(BiasAlignment(0f, -.12f)), folder = FolderKind.Copies, action = "Select photos", primary = true, onAction = onSelect)
        }
        b.state == BatchState.Running || b.state == BatchState.Paused -> Saving(b, byId, batches)
        else -> Finished(b, byId, batches, onView, onUndo)
    }
}

@Composable
private fun Saving(b: Batch, photos: Map<Long, Photo>, batches: Batches) {
    val n = b.items.size; val paused = b.state == BatchState.Paused; val h = LocalHaptics.current
    Box(Modifier.fillMaxSize()) {
        val state = rememberLazyGridState()
        // Keeps the photo being saved in view.
        LaunchedEffect(b.finished / 3) { if (b.finished > 6) state.animateScrollToItem((b.finished - 3).coerceIn(0, n)) }
        LazyVerticalGrid(GridCells.Fixed(3), Modifier.fillMaxSize().topFade(), state, PaddingValues(start = 16.dp, end = 16.dp, top = screenTop(), bottom = 360.dp), horizontalArrangement = Arrangement.spacedBy(AwoLayout.grid3Gutter), verticalArrangement = Arrangement.spacedBy(AwoLayout.grid3Gutter)) {
            item(span = { GridItemSpan(3) }, key = "title") { ScreenTitle("Batch", Modifier.padding(bottom = AwoSpace.s4)) }
            items(b.items, key = { it.photo }) { i -> SavingTile(i, photos[i.photo]) }
        }
        BottomFade(380.dp)
        Box(Modifier.align(Alignment.BottomCenter).padding(start = 8.dp, end = 8.dp, bottom = AwoLayout.dockBottom + 66.dp + 12.dp)) {
            AwoSheet(if (paused) "Paused" else "Saving ${photoCount(n)}", if (paused) "${b.finished} of $n done" else "With ${b.title}", rim = if (paused) RimState.Rest else RimState.Work, bottomInset = false) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(buildAnnotatedString { append("${b.finished}"); withStyle(SpanStyle(fontSize = 24.sp, color = Awo.c.text2)) { append("/$n") } }, style = AwoType.numDotL, color = Awo.c.text1)
                    Text(if (paused) "Nothing is lost" else b.timeLeft ?: "Getting started", style = AwoType.secondary, color = Awo.c.text2, modifier = Modifier.padding(bottom = 8.dp))
                }
                AwoProgress(b.finished / n.toFloat(), Modifier.padding(horizontal = 8.dp, vertical = 14.dp).semantics { liveRegion = LiveRegionMode.Polite; contentDescription = "Saving, ${b.finished / 10 * 10} of $n" })
                Row(horizontalArrangement = Arrangement.spacedBy(AwoSpace.s4)) {
                    AwoButton("Cancel", { h.mark(); batches.cancel() }, Modifier.weight(1f))
                    AwoButton(if (paused) "Resume" else "Pause", { h.mark(); if (paused) batches.resume() else batches.pause() }, Modifier.weight(1f), if (paused) Btn.Primary else Btn.Secondary, icon = if (paused) R.drawable.ic_awo_play else R.drawable.ic_awo_pause)
                }
            }
        }
    }
}

@Composable
private fun SavingTile(i: BatchItem, photo: Photo?) {
    val context = LocalContext.current; val shape = RoundedCornerShape(AwoRadius.m)
    val image by produceState<ImageBitmap?>(null, i.photo) { photo?.let { p -> value = Previews.cached(p, i.recipe, 512) ?: Thumbnails.thumbnail(context, p.uri, 512) } }
    Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(shape)) {
        image?.let { Image(it, null, Modifier.fillMaxSize().alpha(if (i.state == ItemState.Waiting) .42f else 1f), contentScale = ContentScale.Crop) } ?: Box(Modifier.fillMaxSize().skeleton(shape))
        if (i.state != ItemState.Waiting) Box(Modifier.align(Alignment.BottomEnd).padding(8.dp).size(24.dp).background(if (i.state == ItemState.Saved) AwoNeutral.N96 else Awo.c.error, CircleShape), contentAlignment = Alignment.Center) {
            AwoIcon(if (i.state == ItemState.Saved) R.drawable.ic_awo_check else R.drawable.ic_awo_warning, 14.dp, if (i.state == ItemState.Saved) AwoNeutral.N5 else Color.White)
        }
    }
}

@Composable
private fun Finished(b: Batch, photos: Map<Long, Photo>, batches: Batches, onView: () -> Unit, onUndo: () -> Unit) {
    val context = LocalContext.current; val h = LocalHaptics.current
    val failed = b.failed; val stopped = b.state == BatchState.Stopped
    LaunchedEffect(b.id, b.state) { if (b.state == BatchState.Done) h.confirm() }
    // The folder holds the real photos that were just saved.
    val pictures by produceState(emptyList<android.graphics.Bitmap>(), b.id, b.state) {
        value = b.items.filter { it.state == ItemState.Saved }.take(3).mapNotNull { i -> photos[i.photo]?.let { p -> Previews.render(context, p, i.recipe, 512)?.asAndroidBitmap()?.let { if (it.config == android.graphics.Bitmap.Config.HARDWARE) it.copy(android.graphics.Bitmap.Config.ARGB_8888, false) else it } } }
    }
    Column(Modifier.fillMaxSize().topFade().verticalScroll(rememberScrollState()).padding(top = screenTop(), bottom = 130.dp).padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        ScreenTitle("Batch")
        GlassFolder(if (b.saved == 0) FolderKind.Error else FolderKind.Saved, count = if (b.saved == 0) "" else "${b.saved}", photos = pictures, modifier = Modifier.padding(top = AwoSpace.s2))
        Text(
            when { stopped -> "Stopped"; failed.isEmpty() -> "${photoCount(b.saved)} saved"; failed.size == 1 -> "1 photo didn't save"; else -> "${failed.size} photos didn't save" },
            style = AwoType.titleL, color = Awo.c.text1,
        )
        Text(
            when {
                stopped -> "${photoCount(b.saved)} saved, ${b.waiting} not started."
                // Photos shared from another app have no original in the gallery to sit beside (their ids are negative)
                failed.isEmpty() && b.items.all { it.photo < 0 } -> if (b.saved == 1) "It's in Pictures/Awo." else "They're in Pictures/Awo."
                failed.isEmpty() -> if (b.saved == 1) "It's in Pictures/Awo, next to its original." else "They're in Pictures/Awo, next to their originals."
                b.saved == 0 -> "Your originals are safe."
                else -> "${b.saved} others saved fine."
            }, style = AwoType.labelS, color = Awo.c.text2, modifier = Modifier.padding(top = 10.dp, bottom = AwoSpace.s7),
        )
        if (failed.isNotEmpty()) {
            RowGroup(modifier = Modifier.padding(bottom = AwoSpace.s5)) {
                failed.forEachIndexed { k, i -> SettingRow(R.drawable.ic_awo_image, photos[i.photo]?.name ?: "Photo", i.reason, last = k == failed.size - 1) }
            }
            AwoButton("Retry ${failed.size}", { batches.retry() }, Modifier.fillMaxWidth(), Btn.Primary, icon = R.drawable.ic_awo_retry)
        }
        if (stopped && b.waiting > 0) AwoButton("Save the other ${b.waiting}", { batches.resume() }, Modifier.fillMaxWidth(), if (b.saved == 0) Btn.Primary else Btn.Secondary)
        if (b.saved > 0) Row(Modifier.padding(top = AwoSpace.s4), horizontalArrangement = Arrangement.spacedBy(AwoSpace.s4)) {
            AwoButton("Undo all", onUndo, Modifier.weight(1f), icon = R.drawable.ic_awo_undo)
            AwoButton("View in gallery", onView, Modifier.weight(1.3f), if (failed.isEmpty()) Btn.Primary else Btn.Secondary)
        }
        AwoButton("Done", { batches.dismiss() }, Modifier.padding(top = AwoSpace.s2), Btn.Text)
    }
}
