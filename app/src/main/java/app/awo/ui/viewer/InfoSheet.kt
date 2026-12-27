package app.awo.ui.viewer

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.awo.R
import app.awo.data.Photo
import app.awo.data.PhotoInfo
import app.awo.data.readInfo
import app.awo.ui.components.AwoIcon
import app.awo.ui.components.SheetChip
import app.awo.ui.components.SheetShape
import app.awo.ui.components.awoSurface
import app.awo.ui.components.glow
import app.awo.ui.components.sheetBottomInset
import app.awo.ui.gallery.dayLabel
import app.awo.ui.theme.Awo
import app.awo.ui.theme.AwoRadius
import app.awo.ui.theme.AwoSpace
import app.awo.ui.theme.AwoType
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

val Photo.taken: ZonedDateTime get() = Instant.ofEpochMilli(takenAt).atZone(ZoneId.systemDefault())
fun Photo.shortWhen(): String = dayLabel(day) + taken.format(DateTimeFormatter.ofPattern(", HH:mm", Locale.getDefault()))
val Photo.megapixels: String? get() = (width.toLong() * height / 1e6).takeIf { it >= .1 }?.let { if (it >= 10) "${Math.round(it)} MP" else String.format(Locale.US, "%.1f MP", it) }

/** Camera data, read like the camera's own screen. Dot-matrix, because you only ever read it. */
@Composable
fun InfoSheet(photo: Photo, onClose: () -> Unit, onGooglePhotos: () -> Unit) {
    val c = Awo.c
    val context = LocalContext.current
    val info by produceState<PhotoInfo?>(null, photo.id) { value = readInfo(context, photo) }
    Column(
        Modifier.padding(8.dp).fillMaxWidth().glow(Color.Black.copy(.6f), 50.dp, (-14).dp, AwoRadius.xl).clip(SheetShape).background(c.sheet1)
            .clickable(remember { MutableInteractionSource() }, null) {}
            .pointerInput(Unit) { var sum = 0f; detectVerticalDragGestures(onDragStart = { sum = 0f }, onDragEnd = { if (sum > 120) onClose() }) { ch, d -> sum += d; ch.consume() } }
            .padding(bottom = sheetBottomInset() + AwoSpace.s4),
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 22.dp, end = 14.dp, top = 14.dp).height(64.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = AwoSpace.s5)) {
                Text("Info", style = AwoType.titleM, color = c.text1)
                Text(photo.name, style = AwoType.secondary, color = c.text2, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            SheetChip("Google Photos", R.drawable.ic_awo_external, onClick = onGooglePhotos)
        }
        val i = info
        Column(Modifier.padding(horizontal = 14.dp).padding(top = 14.dp), verticalArrangement = Arrangement.spacedBy(AwoSpace.s4)) {
            // Only what the file really says: screenshots and downloads have none of this.
            listOf("Shutter" to i?.shutter, "Aperture" to i?.aperture, "ISO" to i?.iso?.toString(), "Focal length" to i?.focal).filter { it.second != null }.chunked(2).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(AwoSpace.s4)) { row.forEach { (k, v) -> DataCard(k, v!!, Modifier.weight(1f)) } }
            }
        }
        Spacer(Modifier.height(AwoSpace.s5))
        Fact(R.drawable.ic_awo_calendar, photo.taken.format(DateTimeFormatter.ofPattern("MMM d · HH:mm", Locale.ENGLISH)).uppercase(), dayLabel(photo.day).takeIf { it == "Today" || it == "Yesterday" } ?: photo.day.year.toString(), dot = true)
        Fact(R.drawable.ic_awo_dimensions, listOfNotNull(photo.megapixels, "${photo.width} × ${photo.height}", String.format(Locale.US, "%.1f MB", photo.bytes / 1e6)).joinToString(" · "))
        i?.camera?.let { Fact(R.drawable.ic_awo_camera, it) }
        i?.location?.let { (lat, lon) -> Fact(R.drawable.ic_awo_location, String.format(Locale.US, "%.4f, %.4f", lat, lon)) }
    }
}

@Composable
private fun DataCard(label: String, value: String, modifier: Modifier) {
    val c = Awo.c
    Column(
        modifier.height(104.dp).awoSurface(RoundedCornerShape(AwoRadius.l)).padding(horizontal = 16.dp, vertical = 14.dp).semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, style = AwoType.secondary, color = c.text2)
        Text(value.uppercase(), style = AwoType.numDotM.copy(fontSize = 30.sp), color = c.text1, maxLines = 1)
    }
}

@Composable
private fun Fact(icon: Int, text: String, trailing: String? = null, dot: Boolean = false) {
    val c = Awo.c
    Row(Modifier.fillMaxWidth().padding(horizontal = 22.dp).heightIn(min = 34.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AwoSpace.s5)) {
        AwoIcon(icon, 18.dp)
        Text(text, style = if (dot) AwoType.numDotS else AwoType.labelS, color = c.text1, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (trailing != null) Text(trailing, style = AwoType.secondary, color = c.text2)
    }
}
