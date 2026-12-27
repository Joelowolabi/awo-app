package app.awo.ui.viewer

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.awo.R
import app.awo.data.Photo
import app.awo.data.Previews
import app.awo.data.Styler
import app.awo.edit.Look
import app.awo.edit.Recipe
import app.awo.ui.components.AwoIconButton
import app.awo.ui.components.LocalHaptics
import app.awo.ui.components.LocalMilky
import app.awo.ui.components.dotGrid
import app.awo.ui.components.glass
import app.awo.ui.components.glassInk
import app.awo.ui.components.skeleton
import app.awo.ui.gallery.screenTop
import app.awo.ui.theme.Awo
import app.awo.ui.theme.AwoLayout
import app.awo.ui.theme.AwoRadius
import app.awo.ui.theme.AwoSpace
import app.awo.ui.theme.AwoType

/**
 * Looks side by side on the same photo, before choosing one: the photo as it is first, then
 * the best three by match. A tap chooses that look, or none, and goes back to the photo.
 */
@Composable
fun CompareLooks(photo: Photo, looks: List<Look>, matches: Map<String, Int>, onClose: () -> Unit, onPick: (Look?) -> Unit) {
    val context = LocalContext.current; val h = LocalHaptics.current; val shape = RoundedCornerShape(AwoRadius.m)
    BackHandler { onClose() }
    val shown: List<Look?> = remember(looks, matches) {
        listOf<Look?>(null) + looks.sortedWith(compareByDescending<Look> { matches[it.id] ?: -1 }.thenByDescending { it.favourite }).take(3)
    }
    // A wide photo reads better one above the other when there are only two
    val columns = if (shown.size == 2 && photo.width > photo.height) 1 else 2
    val aspect = if (photo.width > 0 && photo.height > 0) photo.width.toFloat() / photo.height else 1f
    LazyVerticalGrid(
        GridCells.Fixed(columns), Modifier.fillMaxSize().background(Awo.c.ground).dotGrid(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = screenTop(), bottom = 40.dp),
        horizontalArrangement = Arrangement.spacedBy(AwoLayout.grid3Gutter), verticalArrangement = Arrangement.spacedBy(AwoLayout.grid3Gutter),
    ) {
        item(span = { GridItemSpan(columns) }, key = "top") {
            Row(Modifier.padding(bottom = AwoSpace.s4), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AwoSpace.s5)) {
                AwoIconButton(R.drawable.ic_awo_back, "Back", onClose); Text("Compare looks", style = AwoType.titleL, color = Awo.c.text1)
            }
        }
        items(shown, key = { it?.id ?: "original" }) { l ->
            val image by produceState<ImageBitmap?>(null, photo.id, l?.id) { Previews.show(context, photo, l?.let { Styler.recipe(context, photo, it) } ?: Recipe(), 768) { value = it } }
            val name = l?.name ?: "Original"; val match = l?.let { matches[it.id] }
            Box(Modifier.aspectRatio(aspect).clip(shape).clickable(role = Role.Button, onClickLabel = "Choose $name") { h.mark(); onPick(l) }) {
                image?.let { Image(it, name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } ?: Box(Modifier.fillMaxSize().skeleton(shape))
                // The one dark glass over photos, as on the viewer's own labels
                CompositionLocalProvider(LocalMilky provides false) {
                    Row(Modifier.align(Alignment.BottomStart).padding(8.dp).height(28.dp).glass().padding(horizontal = 11.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AwoSpace.s3)) {
                        Text(name, style = AwoType.secondary, color = glassInk, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        if (match != null) Text("$match%", style = AwoType.caption, color = glassInk.copy(alpha = .7f), maxLines = 1)
                    }
                }
            }
        }
    }
}
