package app.awo.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.awo.ui.theme.Awo
import app.awo.ui.theme.AwoDark
import app.awo.ui.theme.AwoDuration
import app.awo.ui.theme.AwoEasing
import app.awo.ui.theme.AwoNeutral
import app.awo.ui.theme.AwoRadius
import app.awo.ui.theme.AwoSpace
import app.awo.ui.theme.AwoType
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Space to keep clear above the gesture bar inside a sheet that itself floats 8 dp off the edge. */
@Composable
fun sheetBottomInset(): Dp = (WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() - 8.dp).coerceAtLeast(0.dp) + AwoSpace.s4

/**
 * The one bottom sheet shape: three layers (header, the curved tab, the content tray), one action pocket
 * top right, 34 dp top and 46 dp bottom corners, and the rainbow rim.
 */
@Composable
fun AwoSheet(
    title: String, subtitle: String?, modifier: Modifier = Modifier, rim: RimState = RimState.Rest,
    action: @Composable () -> Unit = {}, contentPadding: PaddingValues = PaddingValues(start = 14.dp, end = 14.dp, top = 14.dp), bottomInset: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = Awo.c
    Box(
        modifier
            .fillMaxWidth()
            .glow(Color.Black.copy(alpha = if (c.isLight) .16f else .7f), 50.dp, (-14).dp, AwoRadius.xl)
            .rim(RimKind.Sheet, AwoRadius.xl, AwoRadius.x2xl, rim)
            .clip(SheetShape)
            .background(c.sheet1)
            .clickable(remember { MutableInteractionSource() }, null) {}          // taps on the sheet never fall through to the photo
            .drawBehind {
                val d = density
                val p = Path().apply {
                    moveTo(0f, 54 * d); quadraticTo(0f, 22 * d, 34 * d, 22 * d); lineTo(150 * d, 22 * d)
                    cubicTo(190 * d, 22 * d, 204 * d, 54 * d, 244 * d, 54 * d)
                    lineTo(size.width, 54 * d); lineTo(size.width, 110 * d); lineTo(0f, 110 * d); close()
                }
                drawPath(p, c.sheet2)
            },
    ) {
        Column(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth().height(96.dp).padding(end = 14.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Column(Modifier.weight(1f).padding(start = 22.dp, top = 38.dp)) {
                    Text(title, style = AwoType.titleM, color = c.text1, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (subtitle != null) Text(subtitle, style = AwoType.secondary, color = c.text2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Box(Modifier.padding(top = 4.dp)) { action() }
            }
            Column(Modifier.fillMaxWidth().background(c.sheet3).padding(contentPadding).padding(bottom = if (bottomInset) sheetBottomInset() else 14.dp), content = content)
        }
    }
}

/** How many sheets are up. The dock is drawn over the four places, so it steps aside while one of them has a sheet open. */
object Sheets {
    var open by mutableIntStateOf(0)
        internal set
}

/**
 * A sheet that comes up over the screen and goes away: scrim, drag down, back and tap outside all close it.
 * It leaves at 70 % of the time it arrived.
 */
@Composable
fun SheetHost(onClose: () -> Unit, scrim: Boolean = true, content: @Composable (close: () -> Unit) -> Unit) {
    val shown = remember { MutableTransitionState(false).apply { targetState = true } }
    val scope = rememberCoroutineScope()
    val drag = remember { Animatable(0f) }
    val close = { shown.targetState = false }
    BackHandler { close() }
    val up = shown.targetState
    DisposableEffect(up) { if (up) Sheets.open++; onDispose { if (up) Sheets.open-- } }
    LaunchedEffect(shown.isIdle, shown.currentState) { if (shown.isIdle && !shown.currentState) onClose() }
    Box(Modifier.fillMaxSize()) {
        AnimatedVisibility(shown, enter = fadeIn(tween(AwoDuration.emphasised)), exit = fadeOut(tween(AwoDuration.standard))) {
            Box(Modifier.fillMaxSize().background(if (scrim) AwoDark.scrimModal else Color.Transparent).clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Close", onClick = close))
        }
        AnimatedVisibility(
            shown, modifier = Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically(tween(AwoDuration.emphasised, easing = AwoEasing.decelerate)) { it },
            exit = slideOutVertically(tween((AwoDuration.emphasised * .7f).toInt(), easing = AwoEasing.accelerate)) { it },
        ) {
            Box(
                Modifier.offset { IntOffset(0, drag.value.roundToInt()) }.imePadding().padding(8.dp).draggable(
                    rememberDraggableState { d -> scope.launch { drag.snapTo((drag.value + d).coerceAtLeast(0f)) } }, Orientation.Vertical,
                    onDragStopped = { v ->
                        if (drag.value > 280f || v > 1400f) close()
                        else scope.launch { drag.animateTo(0f, spring(AwoEasing.springDampingRatio, AwoEasing.springStiffness)) }
                    },
                ),
            ) { content(close) }
        }
    }
}

data class DockItem(val icon: Int, val label: String)

/** The floating dock. The three lights on its rim slip a little each time the section changes, and settle back. */
@Composable
fun Dock(items: List<DockItem>, current: Int, onPick: (Int) -> Unit, modifier: Modifier = Modifier) {
    val c = Awo.c; val h = LocalHaptics.current
    Row(
        modifier
            .glow(Color.Black.copy(if (c.isLight) .16f else .6f), 40.dp, 18.dp)
            .rim(RimKind.Dock, AwoRadius.full, arrives = false, nudge = current)
            .height(66.dp)
            .awoSurface(Pill, androidx.compose.ui.graphics.SolidColor(c.bar), if (c.isLight) c.edge else androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.White.copy(.14f), Color.White.copy(.03f))))
            .padding(horizontal = AwoSpace.s4),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AwoSpace.s2),
    ) {
        items.forEachIndexed { i, item ->
            DockButton(item, i == current) { if (i != current) h.zero(); onPick(i) }
        }
    }
}

@Composable
private fun DockButton(item: DockItem, on: Boolean, onClick: () -> Unit) {
    val c = Awo.c
    val source = remember { MutableInteractionSource() }
    Box(
        Modifier
            .size(54.dp)
            .awoPress(source, shape = androidx.compose.foundation.shape.CircleShape)
            .clip(Pill)
            .then(
                when {
                    !on -> Modifier
                    c.isLight -> Modifier.background(c.selected)
                    else -> Modifier.background(AwoNeutral.N5).then(Modifier.border15(Color.White.copy(.32f)))
                },
            )
            .selectableCompat(on, source, onClick).semanticsLabel(item.label),
        contentAlignment = Alignment.Center,
    ) { AwoIcon(item.icon, 24.dp, if (on) c.onSelected.takeIf { c.isLight } ?: AwoNeutral.N100 else if (c.isLight) c.text3 else AwoNeutral.N59) }
}

private fun Modifier.border15(color: Color) = drawBehind {
    val w = 1.5f * density
    drawCircle(color, size.minDimension / 2 - w / 2, style = androidx.compose.ui.graphics.drawscope.Stroke(w))
}

/** The bar that replaces the dock while something is selected or waiting: a count, then its actions. */
@Composable
fun ActionBar(count: String, unit: String?, modifier: Modifier = Modifier, rim: RimState = RimState.Rest, actions: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    val c = Awo.c
    Row(
        modifier
            .fillMaxWidth().padding(horizontal = AwoSpace.s4)
            .glow(Color.Black.copy(if (c.isLight) .16f else .6f), 40.dp, 18.dp)
            .rim(RimKind.Sheet, AwoRadius.full, state = rim)
            .height(64.dp)
            .awoSurface(Pill, androidx.compose.ui.graphics.SolidColor(c.bar), if (c.isLight) c.edge else androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.White.copy(.18f), Color.White.copy(.03f))))
            .padding(start = AwoSpace.s7, end = AwoSpace.s4),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AwoSpace.s3),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(count, style = AwoType.numS.copy(fontSize = androidx.compose.ui.unit.TextUnit(22f, androidx.compose.ui.unit.TextUnitType.Sp), fontWeight = AwoType.numXs.fontWeight), color = c.text1, maxLines = 1)
            if (unit != null) Text(unit, style = AwoType.secondary, color = c.text2, modifier = Modifier.padding(start = AwoSpace.s3), maxLines = 1)
        }
        actions()
    }
}
