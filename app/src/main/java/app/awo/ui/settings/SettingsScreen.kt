package app.awo.ui.settings

import app.awo.ui.components.topFade
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.background
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.awo.BuildConfig
import app.awo.R
import app.awo.data.Looks
import app.awo.data.PhotoFilter
import app.awo.data.Prefs
import app.awo.data.Previews
import app.awo.data.Thumbnails
import app.awo.ui.components.AwoSheet
import app.awo.ui.components.AwoSwitch
import app.awo.ui.components.Chevron
import app.awo.ui.components.LocalHaptics
import app.awo.ui.components.LocalSnack
import app.awo.ui.components.Pill
import app.awo.ui.components.RowGroup
import app.awo.ui.components.RulerSlider
import app.awo.ui.components.ScreenTitle
import app.awo.ui.components.SettingRow
import app.awo.ui.components.SheetChip
import app.awo.ui.components.SheetHost
import app.awo.ui.components.Snack
import app.awo.ui.components.awoPress
import app.awo.ui.gallery.screenTop
import app.awo.ui.theme.AWO_NAME
import app.awo.ui.theme.Awo
import app.awo.ui.theme.AwoSpace
import app.awo.ui.theme.AwoType
import app.awo.ui.theme.ThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The settings. [more] holds the groups of the smart features. */
@Composable
fun SettingsScreen(prefs: Prefs, onBackUp: () -> Unit, onRestore: () -> Unit, onCopies: () -> Unit, more: @Composable () -> Unit = {}) {
    val context = LocalContext.current; val h = LocalHaptics.current; val c = Awo.c; val snack = LocalSnack.current; val scope = rememberCoroutineScope()
    prefs.changes.collectAsState().value
    val looks = Looks(context).list.collectAsState().value.orEmpty().size
    var quality by remember { mutableStateOf(false) }
    var cache by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(Unit) { cache = withContext(Dispatchers.IO) { size(context.cacheDir) } + Previews.bytes() + Thumbnails.bytes() }
    Column(Modifier.fillMaxSize().topFade().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = screenTop(), bottom = 130.dp), verticalArrangement = Arrangement.spacedBy(26.dp)) {
        ScreenTitle("Settings")
        RowGroup("Editing") {
            SettingRow(R.drawable.ic_awo_looks, "Keep look while swiping", "The look stays on the next photo") { AwoSwitch(prefs.keepLook, { h.toggle(it); prefs.keepLook = it }, "Keep look while swiping") }
            SettingRow(R.drawable.ic_awo_histogram, "Show histogram", "Over the photo in the editor") { AwoSwitch(prefs.histogram, { h.toggle(it); prefs.histogram = it }, "Show histogram") }
            SettingRow(R.drawable.ic_awo_vibrate, "Haptics", "Ticks on sliders and selection", last = true) { AwoSwitch(prefs.haptics, { prefs.haptics = it; if (it) h.toggle(true) }, "Haptics") }
        }
        more()
        RowGroup("Saving") {
            SettingRow(R.drawable.ic_awo_save, "Export quality", "JPEG, full resolution", onClick = { quality = true }) { Text("${prefs.quality}", style = AwoType.numXs.copy(fontSize = 20.sp), color = c.text1) }
            SettingRow(R.drawable.ic_awo_folder, "Saved to", "Pictures/Awo", last = true, onClick = onCopies) { Chevron() }
        }
        RowGroup("Looks") {
            SettingRow(R.drawable.ic_awo_file_export, "Back up all looks", when (looks) { 0 -> "You have none yet"; 1 -> "1 look, in one file"; else -> "$looks looks, in one file" }, onClick = if (looks > 0) onBackUp else null) { if (looks > 0) Chevron() }
            SettingRow(R.drawable.ic_awo_file_import, "Restore looks", "From a backup or a single look file", last = true, onClick = onRestore) { Chevron() }
        }
        RowGroup("Gallery opens with") { Choices(PhotoFilter.entries.map { if (it == PhotoFilter.Edited) "Edited" else it.label }, prefs.defaultFilter.ordinal) { h.mark(); prefs.defaultFilter = PhotoFilter.entries[it] } }
        RowGroup("Appearance") { Choices(ThemeMode.entries.map { it.label }, prefs.theme.ordinal) { h.mark(); prefs.theme = ThemeMode.entries[it] } }
        RowGroup("About") {
            SettingRow(R.drawable.ic_awo_storage, "Clear the cache", cache?.let { "Previews that can be made again · ${megabytes(it)}" } ?: "Previews that can be made again", onClick = {
                scope.launch {
                    withContext(Dispatchers.IO) { context.cacheDir.listFiles()?.forEach { it.deleteRecursively() } }
                    Previews.clear(); Thumbnails.clear(); cache = 0; h.confirm(); snack(Snack("Cache cleared"))
                }
            }) { Chevron() }
            SettingRow(R.drawable.ic_awo_info, AWO_NAME, "Version ${BuildConfig.VERSION_NAME} · built ${SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(Date(BuildConfig.BUILT))}", last = true)
        }
    }
    if (quality) SheetHost({ quality = false }) { close ->
        var q by remember { mutableIntStateOf(prefs.quality) }
        AwoSheet("Export quality", "Higher keeps more detail and makes bigger files", action = { SheetChip(icon = R.drawable.ic_awo_close, description = "Close", onClick = close) }) {
            Row(Modifier.fillMaxWidth().padding(horizontal = AwoSpace.s3), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
                Text("$q", style = AwoType.numXl, color = c.text1)
                Text(when { q == 95 -> "The usual choice"; q < 95 -> "Smaller files"; q == 100 -> "Largest files"; else -> "Bigger files" }, style = AwoType.secondary, color = c.text2, modifier = Modifier.padding(bottom = 14.dp))
            }
            RulerSlider(q, { q = it }, "Export quality", Modifier.fillMaxWidth().height(56.dp), 90..100, 95, onDone = { prefs.quality = q })
        }
    }
}

/** Two to four choices side by side in a group, the current one filled. */
@Composable
fun Choices(labels: List<String>, current: Int, onPick: (Int) -> Unit) {
    val c = Awo.c
    Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(AwoSpace.s4)) {
        labels.forEachIndexed { i, l ->
            val on = i == current; val source = remember { MutableInteractionSource() }
            Box(
                Modifier.weight(1f).height(48.dp).awoPress(source).clip(Pill).background(if (on) SolidColor(c.selected) else SolidColor(c.well)).selectable(on, source, null, role = Role.RadioButton) { onPick(i) },
                contentAlignment = Alignment.Center,
            ) { Text(l, style = AwoType.labelS, color = if (on) c.onSelected else c.text1, maxLines = 1) }
        }
    }
}

private fun size(f: File): Long = if (f.isDirectory) f.listFiles().orEmpty().sumOf { size(it) } else f.length()
private fun megabytes(b: Long) = if (b < 1_000_000) "under 1 MB" else "${b / 1_000_000} MB"
