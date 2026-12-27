package app.awo.ui.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.awo.edit.Portrait
import app.awo.ui.components.AwoButton
import app.awo.ui.components.AwoSheet
import app.awo.ui.components.Btn
import app.awo.ui.components.LocalHaptics
import app.awo.ui.components.RimState
import app.awo.ui.components.RulerSlider
import app.awo.ui.components.SheetChip
import app.awo.ui.theme.Awo
import app.awo.ui.theme.AwoSpace
import app.awo.ui.theme.AwoState
import app.awo.ui.theme.AwoType
import kotlinx.coroutines.delay

/**
 * Portrait blur: how strong the blur is, how deep the sharp zone is,
 * and what stays sharp: the subject the app finds, whatever is tapped, or what a finger draws a loop around. A photo saved without the camera's
 * depth has it worked out on the phone the first time Portrait opens, which takes a moment.
 */
@Composable
internal fun PortraitSheet(s: EditSession, rim: RimState) {
    val h = LocalHaptics.current
    val p = s.recipe.portrait
    val on = s.depth != null
    val c = Awo.c
    val working = s.estimating || s.finding
    var deepening by remember { mutableStateOf(false) }
    val subtitle = when {
        deepening -> depthSays(p.depth)
        s.circling -> "Draw a loop around what should stay sharp"
        s.finding -> "Finding the subject"
        on && !p.isOff && s.sure && s.outline == null -> if (p.focus == null) "No clear subject. Tap or circle one" else "Nothing clear there. Try circling it"
        on -> "Tap or circle what should stay sharp"
        s.estimating -> "Working out the photo's depth"
        !s.depthRead -> "Looking for the photo's depth"
        s.noDepth -> "This photo's depth couldn't be worked out"
        else -> "Working out the photo's depth"
    }
    val light = workLight(working, rim, on)
    AwoSheet("Portrait", subtitle, rim = light, action = { if (!p.isOff) SheetChip("${p.changed} changed") }) {
        val dim = if (on) 1f else AwoState.disabledOpacity
        Ends("Blur", p.blur, dim)
        RulerSlider(
            p.blur, { s.change(s.recipe.portrait.copy(blur = it)) }, "Blur", Modifier.height(44.dp), 0..100, 0, enabled = on,
            onDone = { s.commit(s.portraitLabel(), "portrait") },
        )
        Spacer(Modifier.height(AwoSpace.s3))
        Ends("Depth", p.depth, dim)
        // While it moves, the line under the title says what it does. Double-tap goes back to the middle
        RulerSlider(
            p.depth, { s.change(s.recipe.portrait.copy(depth = it)) }, "Depth", Modifier.height(44.dp), 0..100, Portrait.DEPTH, enabled = on,
            onStart = { deepening = true }, onDone = { deepening = false; s.commit("Portrait depth ${s.recipe.portrait.depth}", "portrait depth") },
        )
        if (!s.noDepth) Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(AwoSpace.s3)) {
            AwoButton("Find subject", { h.mark(); s.autoFocus() }, Modifier.weight(1.55f), compact = true, enabled = on)
            AwoButton(if (s.circling) "Cancel" else "Circle it", { h.mark(); s.circling = !s.circling }, Modifier.weight(1.08f), compact = true, enabled = on, kind = if (s.circling) Btn.Primary else Btn.Secondary)
            // Off keeps the focus and the depth, so bringing the blur back picks up where it was
            AwoButton("Off", { h.confirm(); s.change(p.copy(blur = 0)); s.commit("Portrait off", "portrait") }, Modifier.weight(.67f), compact = true, enabled = on && !p.isOff)
        } else Text(
            "The depth model couldn't run on this photo, so it can't be blurred. Every other tool still works.",
            style = AwoType.secondary, color = c.text2, modifier = Modifier.fillMaxWidth().padding(top = AwoSpace.s5, bottom = AwoSpace.s3),
        )
    }
}

/** What the photo looks like at Depth [d] (edit/Portrait.kt, Lens), said while the finger is on it. Short enough to be read whole in large text. */
internal fun depthSays(d: Int) = when {
    d < 20 -> "Only the subject is sharp"
    d < 45 -> "Blur starts close behind"
    d <= 55 -> "Blur grows with distance"
    d < 85 -> "What's near is sharp too"
    else -> "Only far away is soft"
}

/** The sheet's rim while the photo is being looked at ([working]): it turns, then settles and flashes once if that came to something ([ok]). */
@Composable
internal fun workLight(working: Boolean, rim: RimState, ok: Boolean): RimState {
    var worked by remember { mutableStateOf(false) }
    LaunchedEffect(working) { if (working) worked = true else if (worked) { delay(2400); worked = false } }
    return when { working -> RimState.Work; rim != RimState.Rest -> rim; worked && ok -> RimState.Done; else -> RimState.Rest }
}

/** A slider's heading: 0 at the left, the name and its value in the middle, 100 at the right, over the slider's ends. */
@Composable
private fun Ends(name: String, value: Int, dim: Float) {
    val c = Awo.c
    val end = AwoType.numXs.copy(fontSize = 13.sp)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("0", style = end, color = c.text2.copy(alpha = dim), modifier = Modifier.width(44.dp))
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(AwoSpace.s4, Alignment.CenterHorizontally)) {
            Text(name, style = AwoType.body, color = c.text1.copy(alpha = dim), modifier = Modifier.alignByBaseline())
            Text("$value", style = AwoType.numXs, color = c.text1.copy(alpha = dim), modifier = Modifier.alignByBaseline())
        }
        Text("100", style = end, color = c.text2.copy(alpha = dim), modifier = Modifier.width(44.dp), textAlign = TextAlign.End)
    }
}
