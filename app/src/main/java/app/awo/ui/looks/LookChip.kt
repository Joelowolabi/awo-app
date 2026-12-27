package app.awo.ui.looks

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.awo.R
import app.awo.ui.components.AwoIcon
import app.awo.ui.components.Pill
import app.awo.ui.components.RulerSlider
import app.awo.ui.components.awoPress
import app.awo.ui.components.skeleton
import app.awo.ui.theme.Awo
import app.awo.ui.theme.AwoDuration
import app.awo.ui.theme.AwoNeutral
import app.awo.ui.theme.AwoSpace
import app.awo.ui.theme.AwoType

/** One look in a strip, shown on the photo itself. [percent] is its match, or null when there's nothing to say. */
@Composable
fun LookChip(
    name: String, image: ImageBitmap?, selected: Boolean, modifier: Modifier = Modifier, percent: Int? = null, best: Boolean = false, favourite: Boolean = false, adapted: Boolean = false,
    index: Int = 0, onTap: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val c = Awo.c
    val shape = RoundedCornerShape(22.dp); val inner = RoundedCornerShape(16.dp)
    val shown by animateFloatAsState(if (image == null) 0f else 1f, tween(AwoDuration.quick), label = "preview")
    Column(
        modifier.width(84.dp).awoPress(source, true, shape).clip(shape)
            .then(
                if (selected) Modifier.background(if (c.isLight) Brush.verticalGradient(listOf(AwoNeutral.N100, AwoNeutral.N100)) else Brush.verticalGradient(listOf(AwoNeutral.N31, AwoNeutral.N23)))
                    .border(if (c.isLight) 2.dp else 1.5.dp, if (c.isLight) Brush.verticalGradient(listOf(c.selected, c.selected)) else Brush.verticalGradient(listOf(Color.White.copy(.85f), Color.White.copy(.25f))), shape)
                else Modifier.background(c.surface).border(1.dp, c.edge, shape),
            )
            .selectable(selected, source, null, role = Role.Tab, onClick = onTap)
            .semantics(mergeDescendants = true) { contentDescription = listOfNotNull(name, if (best) "best match" else null, percent?.let { "$it percent match" }, if (favourite) "favourite" else null, if (adapted) "adapted to this photo" else null).joinToString(", ") }
            .padding(start = 6.dp, end = 6.dp, top = 6.dp, bottom = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.fillMaxWidth().height(58.dp).clip(inner)) {
            if (image == null) Box(Modifier.fillMaxSize().skeleton(inner, index))
            else Image(image, null, contentScale = ContentScale.Crop, alpha = shown, modifier = Modifier.fillMaxSize())
            if (best) Row(
                Modifier.align(Alignment.TopStart).padding(4.dp).height(20.dp).clip(Pill).background(AwoNeutral.N96).padding(horizontal = 7.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) { AwoIcon(R.drawable.ic_awo_adapt_f, 9.dp, AwoNeutral.N5); Text("Best", style = AwoType.caption, color = AwoNeutral.N5) }
            if (favourite) Box(Modifier.align(Alignment.TopEnd).padding(4.dp).size(20.dp).clip(CircleShape).background(Color.Black.copy(.45f)), contentAlignment = Alignment.Center) { AwoIcon(R.drawable.ic_awo_star_f, 10.dp, AwoNeutral.N100) }
            if (adapted) Box(Modifier.align(Alignment.BottomStart).padding(4.dp).size(18.dp).clip(CircleShape).background(Color.Black.copy(.45f)), contentAlignment = Alignment.Center) { AwoIcon(R.drawable.ic_awo_adapt_f, 9.dp, AwoNeutral.N100) }
        }
        Text(name, style = AwoType.caption, color = c.text1, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = AwoSpace.s3))
        if (percent != null) Text(if (percent < 0) "—" else "$percent%", style = AwoType.caption, color = if (selected) c.text1 else c.text3)
    }
}

/** "Strength", a filled slider and its number. */
@Composable
fun StrengthRow(value: Int, label: String = "Strength", enabled: Boolean = true, onDone: () -> Unit = {}, onChange: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = AwoSpace.s4), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AwoSpace.s4)) {
        Text(label, style = AwoType.secondary, color = Awo.c.text2)
        RulerSlider(value, onChange, label, Modifier.weight(1f).height(48.dp), 0..100, 100, enabled = enabled, onDone = onDone)
        Text("$value", style = AwoType.numS, color = if (enabled) Awo.c.text1 else Awo.c.textDisabled, modifier = Modifier.width(44.dp), textAlign = androidx.compose.ui.text.style.TextAlign.End)
    }
}
