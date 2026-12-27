package app.awo.ui.components

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.awo.R
import app.awo.ui.theme.AwoNeutral
import app.awo.ui.theme.AwoRadius
import app.awo.ui.theme.AwoSpace
import app.awo.ui.theme.AwoType

/** The round light at the corner of a glass card: a white dot with a dark centre and a soft halo. */
@Composable
fun GlassDot(modifier: Modifier = Modifier) = Box(modifier.size(34.dp).drawBehind {
    val d = density
    drawCircle(Brush.radialGradient(listOf(Color.White.copy(.35f), Color.Transparent), center, 26 * d), 26 * d)
    drawCircle(Color.White.copy(.28f), 17 * d); drawCircle(AwoNeutral.N96, 11 * d); drawCircle(AwoNeutral.N5, 3.5f * d)
})

/**
 * How a look was fitted to the photo, in one low strip of glass at the foot of the photo, where it hides little of it.
 * A tap shows all of [detail]; the cross, or
 * a swipe down, puts it away.
 */
@Composable
fun FitCard(title: String, detail: String?, number: String, unit: String, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val ink = glassInk; val close by rememberUpdatedState(onClose)
    var all by remember(title, detail) { mutableStateOf(false) }
    Row(
        modifier.fillMaxWidth().rim(RimKind.Card, AwoRadius.m).glass(RoundedCornerShape(AwoRadius.m))
            .pointerInput(Unit) { var sum = 0f; detectVerticalDragGestures(onDragStart = { sum = 0f }, onDragEnd = { if (sum > 60) close() }) { ch, d -> sum += d; ch.consume() } }
            .clickable(role = Role.Button, onClickLabel = if (all) "Show less" else "Show all of it") { all = !all }
            .padding(start = 16.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(vertical = 4.dp).animateContentSize()) {
            Text(title, style = AwoType.labelS, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!detail.isNullOrEmpty()) Text(detail, style = AwoType.secondary, color = ink.copy(alpha = .78f), maxLines = if (all) 6 else 1, overflow = TextOverflow.Ellipsis)
        }
        Column(Modifier.padding(start = AwoSpace.s4), horizontalAlignment = Alignment.End) {
            Text(number, style = AwoType.numXs, color = ink, maxLines = 1)
            Text(unit, style = AwoType.caption, color = ink.copy(alpha = .78f), maxLines = 1)
        }
        Box(Modifier.size(48.dp).clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Put it away", role = Role.Button, onClick = onClose).semantics { contentDescription = "Close" }, contentAlignment = Alignment.Center) {
            AwoIcon(R.drawable.ic_awo_close, 18.dp, ink)
        }
    }
}

/** A glass card over a photo: a title, why, and one big thin number with its [unit]. */
@Composable
fun GlassCard(
    title: String, detail: String?, number: String, unit: String, modifier: Modifier = Modifier, small: String? = null, end: String? = null, rim: RimState = RimState.Rest,
    corner: (@Composable () -> Unit)? = null, onClick: (() -> Unit)? = null, detailLines: Int = 2,
) {
    val shape = RoundedCornerShape(AwoRadius.m); val ink = glassInk
    Column(
        modifier.fillMaxWidth().rim(RimKind.Card, AwoRadius.m, state = rim).glass(shape)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier.semantics(mergeDescendants = true) {})
            .padding(horizontal = 18.dp, vertical = 16.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text(title, style = AwoType.glassTitle, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (detail != null) Text(detail, style = AwoType.secondary.copy(fontFamily = AwoType.glassTitle.fontFamily), color = ink.copy(alpha = .78f), maxLines = detailLines, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
            }
            corner?.invoke()
        }
        Row(Modifier.fillMaxWidth().padding(top = AwoSpace.s4), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                buildAnnotatedString {
                    append(number); withStyle(SpanStyle(fontSize = 22.sp, color = ink.copy(alpha = .5f))) { append(unit) }
                    if (small != null) withStyle(SpanStyle(fontSize = 14.sp, letterSpacing = 0.sp, color = ink.copy(alpha = .7f))) { append("  $small") }
                }, style = AwoType.numL, color = ink,
            )
            if (end != null) Text(end, style = AwoType.secondary.copy(fontFamily = AwoType.glassTitle.fontFamily), color = ink.copy(alpha = .78f)) else GlassDot()
        }
    }
}
