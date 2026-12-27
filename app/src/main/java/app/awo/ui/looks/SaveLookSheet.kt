package app.awo.ui.looks

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import app.awo.R
import app.awo.edit.Edit
import app.awo.edit.Group
import app.awo.edit.Portrait
import app.awo.edit.Scene
import app.awo.ui.components.AwoButton
import app.awo.ui.components.AwoField
import app.awo.ui.components.AwoSheet
import app.awo.ui.components.AwoSwitch
import app.awo.ui.components.Btn
import app.awo.ui.components.LocalHaptics
import app.awo.ui.components.SheetChip
import app.awo.ui.components.SheetHost
import app.awo.ui.theme.Awo
import app.awo.ui.theme.AwoSpace
import app.awo.ui.theme.AwoType

/** What the user chose in the Save look sheet. */
data class LookDraft(val name: String, val groups: Set<Group>, val scenes: Set<Scene>, val blur: Boolean = false, val everywhere: Boolean = false)

/**
 * Names a look: a name, which tools it carries, and what it is good for. Only groups that were
 * changed are offered, all of them on, so a name and one tap is enough.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SaveLookSheet(edit: Edit, title: String, start: LookDraft, taken: (String) -> Boolean, onClose: () -> Unit, scrim: Boolean = true, replace: String? = null, onReplace: (blur: Boolean) -> Unit = {}, groupsToo: Boolean = true, portrait: Portrait = Portrait(), parts: Boolean = false, onSave: (LookDraft) -> Unit) {
    val h = LocalHaptics.current
    val c = Awo.c
    var name by rememberSaveable { mutableStateOf(start.name) }
    var tried by remember { mutableStateOf(false) }
    var groups by remember { mutableStateOf(start.groups) }
    var scenes by remember { mutableStateOf(start.scenes) }
    var blur by remember { mutableStateOf(start.blur) }
    var everywhere by remember { mutableStateOf(start.everywhere) }
    // A look needs something in it; when only its name and tags are asked for, it has that already
    val something = groups.isNotEmpty() || blur || !groupsToo
    val offered = remember(edit) { Group.entries.filter { edit.changed(it) > 0 } }
    val clean = name.trim()
    val error = when { !tried -> null; clean.isEmpty() -> "Give it a name first."; taken(clean) -> "You already have a look called $clean."; else -> null }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(350); runCatching { if (start.name.isEmpty()) focus.requestFocus() } }

    SheetHost(onClose, scrim) { close ->
        fun save() { tried = true; if (clean.isEmpty() || taken(clean) || !something) { h.refused(); return }; h.confirm(); onSave(LookDraft(clean, groups, scenes, blur, everywhere)); close() }
        AwoSheet(title, if (groupsToo) "Use it on any photo in one tap" else "Photos already saved keep their look", action = { SheetChip(icon = R.drawable.ic_awo_close, description = "Close", onClick = close) }) {
            androidx.compose.foundation.layout.Column(Modifier.verticalScroll(rememberScrollState())) {
                AwoField(name, { name = it.take(40) }, "Name", Modifier.focusRequester(focus), placeholder = "Warm film", error = error, onDone = ::save)
                if (groupsToo) {
                if (offered.isNotEmpty()) Text("What it changes", style = AwoType.secondary, color = c.text2, modifier = Modifier.padding(top = AwoSpace.s5, bottom = AwoSpace.s2))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(AwoSpace.s3)) {
                    offered.forEach { g -> SheetChip(g.label, selected = g in groups, description = "${g.label}, ${if (g in groups) "included" else "left out"}") { h.mark(); groups = if (g in groups) groups - g else groups + g } }
                }
                if (!something) Text("Keep at least one.", style = AwoType.secondary, color = c.errorText)
                if (!portrait.isOff) {
                    BlurRow("Portrait blur", if (blur) "Blur ${portrait.blur}, on each photo's own subject" else "Left out of this look", blur, Modifier.padding(top = AwoSpace.s3)) { blur = it }
                    if (blur) BlurWhere(everywhere) { everywhere = it }
                }
                if (parts) Text("What you did to the subject or background alone stays with this photo.", style = AwoType.secondary, color = c.text2, modifier = Modifier.padding(top = AwoSpace.s3))
                }
                Text("Good for", style = AwoType.secondary, color = c.text2, modifier = Modifier.padding(top = AwoSpace.s4, bottom = AwoSpace.s2))
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(AwoSpace.s3)) {
                    Scene.entries.filter { it != Scene.Other }.forEach { s -> SheetChip(s.label, sceneIcon(s), selected = s in scenes, description = "Good for ${s.label.lowercase()}" + if (s in scenes) ", on" else ", off") { h.mark(); scenes = if (s in scenes) scenes - s else scenes + s } }
                }
                Spacer(Modifier.height(AwoSpace.s5))
                AwoButton(if (groupsToo) "Save look" else "Save", ::save, Modifier.fillMaxWidth(), Btn.Primary, enabled = something)
                if (replace != null) AwoButton("Update $replace instead", { h.confirm(); onReplace(blur); close() }, Modifier.fillMaxWidth().padding(top = AwoSpace.s4), Btn.Secondary)
            }
        }
    }
}

/** A look's portrait blur, with its switch: when a look is saved, and wherever a look that has one goes on a photo. */
@Composable
fun BlurRow(title: String, detail: String, on: Boolean, modifier: Modifier = Modifier, enabled: Boolean = true, onChange: (Boolean) -> Unit) = Row(
    modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AwoSpace.s4),
) {
    androidx.compose.foundation.layout.Column(Modifier.weight(1f)) {
        Text(title, style = AwoType.labelS, color = Awo.c.text1)
        Text(detail, style = AwoType.secondary, color = Awo.c.text2)
    }
    AwoSwitch(on, onChange, title, enabled)
}

/** Which photos a look's portrait blur goes on by itself. */
@Composable
fun BlurWhere(everywhere: Boolean, modifier: Modifier = Modifier, onPick: (Boolean) -> Unit) {
    val h = LocalHaptics.current
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(AwoSpace.s3)) {
        SheetChip("Photos of people", R.drawable.ic_awo_person, selected = !everywhere, description = "Blur photos of people" + if (!everywhere) ", on" else ", off") { h.mark(); onPick(false) }
        SheetChip("Every photo", R.drawable.ic_awo_photos, selected = everywhere, description = "Blur every photo" + if (everywhere) ", on" else ", off") { h.mark(); onPick(true) }
    }
}

fun sceneIcon(s: Scene) = when (s) {
    Scene.People -> R.drawable.ic_awo_person; Scene.Landscape -> R.drawable.ic_awo_landscape; Scene.Food -> R.drawable.ic_awo_food; Scene.Night -> R.drawable.ic_awo_night
    Scene.Indoor -> R.drawable.ic_awo_indoor; Scene.Sky -> R.drawable.ic_awo_sky; Scene.Architecture -> R.drawable.ic_awo_architecture; Scene.Other -> R.drawable.ic_awo_image
}
