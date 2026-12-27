package app.awo.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import app.awo.R
import app.awo.ui.theme.Awo
import app.awo.ui.theme.AwoNeutral
import app.awo.ui.theme.AwoRadius
import app.awo.ui.theme.AwoType

/** One line of a menu. [danger] ones go last, below a line. [checked] marks the current choice. */
data class MenuItem(val label: String, @DrawableRes val icon: Int? = null, val danger: Boolean = false, val checked: Boolean? = null, val onPick: () -> Unit)

/** Anything that opens a menu under itself: [anchor] gets the function that opens it. */
@Composable
fun AwoMenu(items: List<MenuItem>, anchor: @Composable (open: () -> Unit) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val c = Awo.c
    Box {
        anchor { open = true }
        DropdownMenu(
            open, { open = false }, offset = DpOffset(0.dp, 8.dp), shape = RoundedCornerShape(AwoRadius.l), containerColor = if (c.isLight) AwoNeutral.N100 else AwoNeutral.N15,
            tonalElevation = 0.dp, shadowElevation = 12.dp, border = BorderStroke(1.dp, if (c.isLight) c.line else Color.White.copy(.10f)),
        ) {
            items.forEachIndexed { i, it ->
                if (it.danger && i > 0) Box(Modifier.padding(vertical = 4.dp).fillMaxWidth().height(1.dp).background(c.line))
                Row(
                    Modifier.widthIn(min = 220.dp).height(48.dp).clickable(role = Role.Button) { open = false; it.onPick() }.padding(horizontal = 18.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    val ink = if (it.danger) c.errorText else c.text1
                    if (it.icon != null) AwoIcon(it.icon, 19.dp, ink)
                    Text(it.label, style = AwoType.body, color = ink)
                    if (it.checked == true) { Spacer(Modifier.weight(1f)); AwoIcon(R.drawable.ic_awo_check, 18.dp, ink) }
                }
            }
        }
    }
}
