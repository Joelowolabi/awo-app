package app.awo.ui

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.awo.R
import app.awo.data.Photo
import app.awo.data.Thumbnails
import app.awo.ui.components.AwoIconButton
import app.awo.ui.components.dotGrid
import app.awo.ui.components.skeleton
import app.awo.ui.gallery.screenTop
import app.awo.ui.theme.Awo
import app.awo.ui.theme.AwoLayout
import app.awo.ui.theme.AwoRadius
import app.awo.ui.theme.AwoSpace
import app.awo.ui.theme.AwoType

/** Pick one photo, for a look to be shown on. */
@Composable
fun PhotoChooser(photos: List<Photo>, onClose: () -> Unit, onPick: (Photo) -> Unit) {
    val context = LocalContext.current; val shape = RoundedCornerShape(AwoRadius.m)
    BackHandler { onClose() }
    LazyVerticalGrid(
        GridCells.Fixed(3), Modifier.fillMaxSize().background(Awo.c.ground).dotGrid(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = screenTop(), bottom = 40.dp),
        horizontalArrangement = Arrangement.spacedBy(AwoLayout.grid3Gutter), verticalArrangement = Arrangement.spacedBy(AwoLayout.grid3Gutter),
    ) {
        item(span = { GridItemSpan(3) }, key = "top") {
            Row(Modifier.padding(bottom = AwoSpace.s4), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AwoSpace.s5)) {
                AwoIconButton(R.drawable.ic_awo_back, "Back", onClose); Text("Choose a reference photo", style = AwoType.titleL, color = Awo.c.text1)
            }
        }
        items(photos, key = { it.id }) { p ->
            val image by produceState(Thumbnails.cached(p.uri, 512), p.id) { if (value == null) value = Thumbnails.thumbnail(context, p.uri, 512) }
            Box(Modifier.aspectRatio(1f).clip(shape).clickable(role = Role.Button, onClickLabel = "Use this photo") { onPick(p) }) {
                image?.let { Image(it, p.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } ?: Box(Modifier.fillMaxSize().skeleton(shape))
            }
        }
    }
}
