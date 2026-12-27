package app.awo.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.selection.selectable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.awo.ui.theme.Awo
import kotlinx.coroutines.delay

internal fun Modifier.selectableCompat(on: Boolean, source: MutableInteractionSource, onClick: () -> Unit) =
    selectable(on, source, null, role = Role.Tab, onClick = onClick)

internal fun Modifier.semanticsLabel(label: String) = semantics { contentDescription = label }

/** One sweep of light across an unlit shape: 1.8 s, each tile 70 ms after the one before. */
@Composable
fun Modifier.skeleton(shape: Shape, index: Int = 0): Modifier {
    val c = Awo.c
    val base = this.clip(shape).background(c.skeleton)
    if (Awo.still) return base
    val t by rememberInfiniteTransition(label = "skeleton").animateFloat(
        0f, 1f, infiniteRepeatable(tween(1800, easing = LinearEasing), RepeatMode.Restart), label = "sweep",
    )
    return base.drawWithContent {
        drawContent()
        val p = ((t - (index % 12) * .039f + 1f) % 1f) * 1.8f - .4f
        val x = size.width * p; val w = size.width * .5f
        drawRect(Brush.linearGradient(listOf(Color.Transparent, if (c.isLight) Color.White.copy(.75f) else Color.White.copy(.07f), Color.Transparent), Offset(x - w, 0f), Offset(x + w, size.height * .3f)))
    }
}

/** True once something has been loading for 300 ms, so quick loads never flash a skeleton. */
@Composable
fun rememberSlow(loading: Boolean): Boolean {
    var slow by remember { mutableStateOf(false) }
    LaunchedEffect(loading) { slow = false; if (loading) { delay(300); slow = true } }
    return slow && loading
}

// ---------------------------------------------------------------- snackbar

data class Snack(val text: String, val action: String? = null, val error: Boolean = false, val onAction: () -> Unit = {}, val second: String? = null, val onSecond: () -> Unit = {}, val id: Long = System.nanoTime())

val LocalSnack = compositionLocalOf<(Snack) -> Unit> { {} }
