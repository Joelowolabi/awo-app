package app.awo.ui.editor

import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.runtime.mutableStateListOf
import kotlinx.coroutines.delay
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.unit.IntSize
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.abs
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import app.awo.R
import app.awo.edit.Area
import app.awo.edit.Group
import app.awo.edit.Outline
import app.awo.edit.Spot
import app.awo.ui.components.AwoButton
import app.awo.ui.components.AwoDialog
import app.awo.ui.components.AwoIcon
import app.awo.ui.components.AwoIconButton
import app.awo.ui.components.Btn
import app.awo.ui.components.FolderKind
import app.awo.ui.components.LocalBackdrop
import app.awo.ui.components.LocalHaptics
import app.awo.ui.components.LocalMilky
import app.awo.ui.components.Pill
import app.awo.ui.components.RimState
import app.awo.ui.components.StateMessage
import app.awo.ui.components.ToolChip
import app.awo.ui.components.backdropSource
import app.awo.ui.components.glass
import app.awo.ui.components.glassInk
import app.awo.ui.components.rememberBackdrop
import app.awo.ui.theme.Awo
import app.awo.ui.theme.AwoDark
import app.awo.ui.theme.AwoDarkScope
import app.awo.ui.theme.AwoDuration
import app.awo.ui.theme.AwoEasing
import app.awo.ui.theme.AwoLayout
import app.awo.ui.theme.AwoNeutral
import app.awo.ui.theme.AwoRadius
import app.awo.ui.theme.AwoSpace
import app.awo.ui.theme.AwoState
import app.awo.ui.theme.AwoType
import app.awo.ui.viewer.fitted
import app.awo.ui.viewer.topLightness
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private enum class Ask { Leave, Reset }
private enum class Face { Tools, Fine, Crop, Portrait, History }

/**
 * The editor: photo on top, one row of tool groups, and one sheet with the tools in it.
 * Every slider works on the live photo; nothing is written until Save copy.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EditorScreen(
    s: EditSession, histogram: Boolean, saving: Boolean, onClose: () -> Unit, onSave: () -> Unit, onSaveLook: (leaving: Boolean) -> Unit, saveLabel: String = "Save copy",
    /** Saving makes a new copy, so a look the photo opened with can be saved as it is. */
    fresh: Boolean = false,
    /** The subject and the background can be worked on alone. Not where a look's own values are edited: a look has no parts. */
    parts: Boolean = true,
    /** Sits at the foot of the photo in fine-tune: which look this is and how it adapted. */
    card: @Composable () -> Unit = {},
) = AwoDarkScope {
    val h = LocalHaptics.current
    val density = LocalDensity.current
    val still = Awo.still
    var asking by remember { mutableStateOf<Ask?>(null) }
    var held by remember { mutableStateOf(false) }
    val backdrop = rememberBackdrop()
    val light by produceState(.35f, s.preview, s.group) { delay(120); s.preview?.let { value = withContext(Dispatchers.Default) { topLightness(it) } } }
    fun leave() { if (saving) return; if (s.dirty) asking = Ask.Leave else onClose() }
    fun hold(on: Boolean) { if (on == held) return; if (on) { s.compare(); h.compareStart() } else h.compareEnd(); held = on }
    BackHandler { when { s.history -> s.history = false; s.fine -> s.fine = false; else -> leave() } }
    // Opening Portrait turns it on the first time, once the photo's depth is known
    LaunchedEffect(s.portrait, s.depth, s.depthRead) { if (s.portrait) s.startPortrait() }
    LaunchedEffect(s.portrait, s.group) { s.circling = false }

    BoxWithConstraints(Modifier.fillMaxSize().background(AwoNeutral.N0)) {
        val fullPx = constraints.maxHeight.toFloat(); val widthPx = constraints.maxWidth.toFloat()
        val cropping = s.group == null && !s.history && !s.portrait
        val bare = s.fine || s.history                                    // no chip row: the photo gets its space
        var sheetPx by remember { mutableIntStateOf(with(density) { 478.dp.roundToPx() }) }
        val sheetTop = maxHeight - with(density) { sheetPx.toDp() } - 8.dp
        val hero by animateDpAsState(if (bare) sheetTop + 12.dp else sheetTop - 66.dp, tween(if (still) 0 else AwoDuration.standard, easing = AwoEasing.standard), label = "hero")
        // Drawn once at the largest size the photo is shown, so opening a sheet doesn't redraw it.
        LaunchedEffect(widthPx, s.size, s.recipe.geometry.quarter) {
            val (w, ht) = s.recipe.geometry.frame(s.size.first, s.size.second)
            val r = fitted(w.toFloat() / ht.coerceAtLeast(1), widthPx, fullPx * .62f); val k = filling(r, widthPx, fullPx * .62f)
            s.showEdge = (maxOf(r.width, r.height) * k).toInt().coerceIn(480, 2000)
        }
        val geo = s.recipe.geometry
        val (gw, gh) = if (cropping) geo.frame(s.size.first, s.size.second) else geo.outputSize(s.size.first, s.size.second)
        val photoTop = if (cropping) Float.MAX_VALUE else with(density) { hero.toPx() }.let { box -> fitted(gw.toFloat() / gh.coerceAtLeast(1), widthPx, box).let { r -> if (filling(r, widthPx, box) > 1f) 0f else r.top } }
        val covered = ((with(density) { (AwoLayout.topBarTop + 48.dp).toPx() } - photoTop) / with(density) { 48.dp.toPx() }).coerceIn(0f, 1f)
        val lit = if (covered > .6f) light else light * covered * .5f
        backdrop.lightness = lit

        Box(Modifier.fillMaxWidth().height(hero).clip(RoundedCornerShape(0.dp, 0.dp, AwoRadius.xl, AwoRadius.xl)).backdropSource(backdrop)) {
            when {
                s.failed -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { StateMessage("Can't open this photo", "It may have been deleted or moved by another app.", folder = FolderKind.Error, folderLabel = "Missing") }
                cropping -> CropStage(s, Modifier.fillMaxSize().padding(top = AwoLayout.topBarTop + 60.dp, bottom = AwoSpace.s5))
                else -> Stage(s, held, ::hold)
            }
            if (covered > .2f) Box(Modifier.fillMaxWidth().height(120.dp).background(AwoDark.scrimTop))
        }

        CompositionLocalProvider(LocalBackdrop provides backdrop, LocalMilky provides (lit > .5f)) {
            if (!held) Row(
                Modifier.fillMaxWidth().padding(top = AwoLayout.topBarTop, start = 14.dp, end = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically,
            ) {
                AwoIconButton(R.drawable.ic_awo_close, "Close editor", ::leave, kind = Btn.Glass)
                Row(horizontalArrangement = Arrangement.spacedBy(AwoSpace.s3), verticalAlignment = Alignment.CenterVertically) {
                    UndoRedo(s)
                    AwoButton(if (saving) "Saving" else saveLabel, onSave, Modifier.widthIn(min = if (saveLabel == "Save copy") 108.dp else 0.dp), kind = Btn.Primary, compact = true, enabled = (s.changed || fresh && !s.recipe.isIdentity) && s.picture != null, loading = saving)
                }
            } else Box(Modifier.fillMaxWidth().padding(top = AwoLayout.topBarTop + 8.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.height(32.dp).glass().padding(horizontal = 14.dp), contentAlignment = Alignment.Center) { Text("Original", style = AwoType.caption, color = glassInk) }
            }
        }
        // The lower part of the photo has its own brightness, so the glass there always stays dark.
        CompositionLocalProvider(LocalBackdrop provides backdrop, LocalMilky provides false) {
            if (!cropping && !s.history && !s.failed) Box(Modifier.fillMaxWidth().height(hero)) {
                val lift = if (bare) 30.dp else 18.dp
                // Stays in place while held, or the finger would lose what it is holding.
                HoldPill(Modifier.align(Alignment.BottomStart).padding(start = 16.dp, bottom = lift).graphicsLayer { alpha = if (held) 0f else 1f }, ::hold)
                if (histogram && !held) Histogram(s.bars, Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = lift + 4.dp))
                // While a value is typed the keyboard leaves the photo too short for the card above Hold to compare
                if (s.fine && !held && !WindowInsets.isImeVisible) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = lift + if (histogram) 68.dp else 54.dp)) { card() }
            }
        }

        CompositionLocalProvider(LocalBackdrop provides backdrop, LocalMilky provides false) {
            if (s.history && !s.failed) Box(Modifier.fillMaxWidth().height(hero)) { HistoryCard(s, Modifier.align(Alignment.BottomCenter).padding(start = 16.dp, end = 16.dp, bottom = 54.dp)) }
        }

        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
            val chips = rememberScrollState(); val places = remember { HashMap<Group?, IntRange>() }; var portraitAt by remember { mutableStateOf(0..0) }
            LaunchedEffect(s.group, s.portrait, bare) { (if (s.portrait) portraitAt else places[s.group])?.let { at -> val m = with(density) { 16.dp.roundToPx() }; val w = widthPx.toInt(); if (at.first - m < chips.value) chips.animateScrollTo(at.first - m) else if (at.last + m > chips.value + w) chips.animateScrollTo(at.last + m - w) } }
            if (!bare) Row(
                Modifier.fillMaxWidth().horizontalScroll(chips).padding(horizontal = 16.dp).padding(bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(AwoSpace.s3),
            ) {
                Group.entries.forEach { g ->
                    Box(Modifier.onPlaced { places[g] = it.positionInParent().x.toInt().let { x -> x..x + it.size.width } }) { ToolChip(g.label, s.edit.changed(g), s.group == g && !s.portrait) {
                        h.mark(); s.group = g; s.portrait = false
                        if (s.tool.group != g) s.tools(g).firstOrNull()?.let { s.tool = it }
                    } }
                }
                Box(Modifier.onPlaced { portraitAt = it.positionInParent().x.toInt().let { x -> x..x + it.size.width } }) {
                    ToolChip("Portrait", s.recipe.portrait.changed, s.portrait) { h.mark(); s.portrait = true }
                }
                Box(Modifier.onPlaced { places[null] = it.positionInParent().x.toInt().let { x -> x..x + it.size.width } }) { ToolChip("Crop", geo.changed, s.group == null && !s.portrait) { h.mark(); s.group = null; s.portrait = false } }
            }
            Box(Modifier.padding(start = 8.dp, end = 8.dp, bottom = 8.dp).onSizeChanged { if (it.height > 0) sheetPx = it.height }) {
                val rim = if (saving) RimState.Work else RimState.Rest
                AnimatedContent(
                    when { s.history -> Face.History; s.fine -> Face.Fine; s.portrait -> Face.Portrait; s.group == null -> Face.Crop; else -> Face.Tools },
                    transitionSpec = { fadeIn(tween(AwoDuration.standard)) togetherWith fadeOut(tween(AwoDuration.quick)) }, contentAlignment = Alignment.BottomCenter, label = "face",
                ) { face ->
                    when (face) {
                        Face.History -> HistorySheet(s)
                        Face.Fine -> FineSheet(s, rim)
                        Face.Crop -> CropSheet(s, rim)
                        Face.Portrait -> PortraitSheet(s, rim)
                        Face.Tools -> ToolSheet(s, rim, parts, { onSaveLook(false) }) { asking = Ask.Reset }
                    }
                }
            }
        }
    }

    when (asking) {
        Ask.Leave -> AwoDialog("Keep your changes?", "The original photo stays as it is either way." + if (s.recipe.parts.isOff || !s.lookable) "" else " A look leaves out what you did to the subject or background alone.", { asking = null }) {
            AwoButton(saveLabel, { asking = null; onSave() }, Modifier.fillMaxWidth(), Btn.Primary)
            if (s.lookable) { Spacer(Modifier.height(AwoSpace.s4)); AwoButton("Save as look", { asking = null; onSaveLook(true) }, Modifier.fillMaxWidth()) }
            Spacer(Modifier.height(AwoSpace.s4))
            AwoButton("Discard", { asking = null; onClose() }, Modifier.fillMaxWidth(), Btn.Danger)
            AwoButton("Keep editing", { asking = null }, Modifier.fillMaxWidth(), Btn.Text)
        }
        Ask.Reset -> AwoDialog("Reset everything?", "Every tool goes back to its start. You can still undo this.", { asking = null }) {
            AwoButton("Reset all", { asking = null; s.resetAll() }, Modifier.fillMaxWidth(), Btn.Primary)
            AwoButton("Cancel", { asking = null }, Modifier.fillMaxWidth(), Btn.Text)
        }
        null -> {}
    }
}

/** The photo being edited: pinch or double-tap to look closer, hold to see the original. */
@Composable
private fun Stage(s: EditSession, held: Boolean, onHold: (Boolean) -> Unit) {
    val img: ImageBitmap = (if (held) s.original ?: s.preview else s.preview) ?: return
    var box by remember { mutableStateOf(IntSize.Zero) }
    val r = if (box.width == 0) null else fitted(img.width.toFloat() / img.height, box.width.toFloat(), box.height.toFloat())
    val fill = if (r == null) 1f else filling(r, box.width.toFloat(), box.height.toFloat())
    // At rest the photo fills its place; a double tap shows all of it, and another one looks closely.
    var zoom by remember { mutableStateOf<Float?>(null) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    fun rest() = Offset(0f, if (r == null) 0f else (r.height * fill - box.height).coerceAtLeast(0f) * .18f)
    val shown by rememberUpdatedState(r)
    // Asks for the photo's size each time: the gestures below are set up once, before there is one. Held to the size of
    // that moment, none, a photo seen closer couldn't be moved about
    fun kept(o: Offset, z: Float): Offset {
        val mx = ((shown?.width ?: 0f) * z - box.width).coerceAtLeast(0f) / 2; val my = ((shown?.height ?: 0f) * z - box.height).coerceAtLeast(0f) / 2
        return Offset(o.x.coerceIn(-mx, mx), o.y.coerceIn(-my, my))
    }
    val scale = zoom ?: fill; val at = if (zoom == null) rest() else kept(offset, scale)     // the box changes with the sheet
    val now by rememberUpdatedState(scale to at); val full by rememberUpdatedState(fill)
    // Where a point of the shown photo sits on screen, 0–1 each way, and back
    fun onScreen(u: Float, v: Float, z: Float, o: Offset) = shown?.let { Offset(box.width / 2f + o.x + (u - .5f) * it.width * z, box.height / 2f + o.y + (v - .5f) * it.height * z) }
    fun onPhoto(p: Offset): Offset? {
        val rr = shown ?: return null; val (z, o) = now
        val u = (p.x - box.width / 2f - o.x) / (rr.width * z) + .5f; val v = (p.y - box.height / 2f - o.y) / (rr.height * z) + .5f
        return Offset(u, v).takeIf { u in 0f..1f && v in 0f..1f }
    }
    val (fw, fh) = s.size
    LaunchedEffect(scale > fill * 1.05f) { if (scale > fill * 1.05f) s.showEdge = 2000 }
    Box(
        Modifier.fillMaxSize().clipToBounds().onSizeChanged { box = it }
            .pointerInput(Unit) {
                var on = false
                detectTapGestures(
                    onLongPress = { on = true; onHold(true) }, onPress = { tryAwaitRelease(); if (on) { on = false; onHold(false) } },
                    // In Portrait, or on one part of the photo, a tap says which subject is meant
                    onTap = { p -> if (s.choosing) onPhoto(p)?.let { uv -> val (w, ht) = s.size; s.focus(toSource(s.recipe.geometry.matrix(w, ht), uv)) } },
                    onDoubleTap = { p ->
                        val (z, o) = now
                        when {
                            z > 1.02f && z <= full * 1.02f -> { zoom = 1f; offset = Offset.Zero }
                            // Closer to where the finger is: that point stays under it
                            z <= 1.02f -> { val to = full * 2.2f; val k = to / z; offset = kept((Offset(size.width / 2f, size.height / 2f) - p) * (k - 1) + o * k, to); zoom = to }
                            else -> zoom = null
                        }
                    },
                )
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val start = awaitFirstDown(requireUnconsumed = false).position; var moved = false
                    // One finger draws the loop then, and the photo must keep still under it: it used to slide along, and the loop landed beside the subject
                    val drawing = s.circling
                    do {
                        val e = awaitPointerEvent()
                        val n = e.changes.count { it.pressed }; val (was, from) = now
                        // A finger that has moved is no tap: it must not choose another subject, or show the original, when it lifts
                        if (n > 1 || e.changes.any { (it.position - start).getDistance() > viewConfiguration.touchSlop }) moved = true
                        if (n >= 2 || (n == 1 && was > 1.01f && !drawing)) {
                            val move = e.calculatePan()
                            if (n == 1 && move == Offset.Zero) continue
                            val z = (was * e.calculateZoom()).coerceIn(1f, 8f)
                            val c = e.calculateCentroid() - Offset(size.width / 2f, size.height / 2f)
                            offset = kept((from - c) * (z / was) + c + move, z); zoom = z
                        }
                        if (moved) e.changes.forEach { it.consume() }
                    } while (e.changes.any { it.pressed })
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        val d = LocalDensity.current
        if (r != null) Image(
            img, if (held) "Original photo" else "Edited photo", contentScale = ContentScale.FillBounds,
            modifier = Modifier.requiredSize(with(d) { r.width.toDp() }, with(d) { r.height.toDp() }).graphicsLayer { scaleX = scale; scaleY = scale; translationX = at.x; translationY = at.y },
        )
        val m = s.recipe.geometry.matrix(fw, fh)
        fun put(p: Spot) = fromSource(m, p).let { onScreen(it.x, it.y, scale, at) }
        if (s.onPart || s.portrait && !s.recipe.portrait.isOff) {
            // Each time a subject is found, or a part chosen, all but it darkens for a moment, so what was understood is plain to see
            val a = onScreen(0f, 0f, scale, at); val b = onScreen(1f, 1f, scale, at)
            s.veil?.takeIf { it.first === s.outline }?.second?.let { o -> if (a != null && b != null) Found(o, Rect(a, b), put(Spot(0f, 0f)), put(Spot(1f, 0f)), put(Spot(0f, 1f)), s.onPart && s.area == Area.Background, held) }
            // The ring marks what stays sharp, so only while something is blurred
            val spot = s.focusAt.takeIf { s.portrait && !held }
            if (spot != null && !s.circling) put(spot)?.let { FocusRing(it, spot) }
        }
        if (s.choosing && s.circling) Loop { line ->
            val (z, o) = now
            s.circle(line.mapNotNull { p -> shown?.let { rr -> toSource(m, Offset(((p.x - box.width / 2f - o.x) / (rr.width * z) + .5f).coerceIn(0f, 1f), ((p.y - box.height / 2f - o.y) / (rr.height * z) + .5f).coerceIn(0f, 1f))) } })
        }
    }
}

/** From a point of the shown photo (0–1) to the same point of the upright original, through the crop and turns. */
private fun toSource(m: FloatArray, uv: Offset) = Spot((m[0] * uv.x + m[3] * uv.y + m[6]).coerceIn(0f, 1f), (m[1] * uv.x + m[4] * uv.y + m[7]).coerceIn(0f, 1f))

/** The other way: where a point of the original is in the shown photo. */
private fun fromSource(m: FloatArray, s: Spot): Offset {
    val a = m[0]; val b = m[1]; val c = m[3]; val d = m[4]; val x = s.x - m[6]; val y = s.y - m[7]
    val det = (a * d - b * c).takeIf { abs(it) > 1e-9f } ?: return Offset(.5f, .5f)
    return Offset((d * x - c * y) / det, (a * y - b * x) / det)
}

/**
 * The focus ring: where Portrait blur is focused. A thin silver ring with a faint dark edge, so it reads on light
 * and dark photos alike. It settles in from a little larger each time the focus moves.
 */
@Composable
private fun BoxScope.FocusRing(at: Offset, key: Any) {
    val still = Awo.still
    val pop = remember { Animatable(1f) }
    LaunchedEffect(key) { if (!still) { pop.snapTo(0f); pop.animateTo(1f, tween(AwoDuration.standard, easing = AwoEasing.standard)) } }
    Canvas(Modifier.matchParentSize().semantics { contentDescription = "Focus point" }) {
        val k = pop.value; val r = 13.dp.toPx() * (1.35f - .35f * k); val c = at
        val a = k.coerceIn(0f, 1f)
        // The silver of the primary button, top to bottom across the ring
        val silver = Brush.verticalGradient(listOf(AwoNeutral.N96, AwoNeutral.N81), c.y - r, c.y + r)
        drawCircle(AwoNeutral.N0.copy(alpha = .30f * a), r, c, style = Stroke(3.5.dp.toPx()))
        drawCircle(silver, r, c, alpha = a, style = Stroke(1.5.dp.toPx()))
        drawCircle(silver, 1.5.dp.toPx(), c, alpha = a)
    }
}

/**
 * The subject, shown for a moment when it is found: everything else in the photo ([veil], cut exactly as the blur cuts it)
 * goes darker, then comes back. [photo] is
 * where the photo sits; [tl], [tr] and [bl] are where the corners of the uncropped photo would. [flip] darkens the subject
 * instead, when it is the rest that was chosen. [hidden] while the original is shown: letting go doesn't start it again.
 */
@Composable
private fun BoxScope.Found(veil: android.graphics.Bitmap, photo: Rect, tl: Offset?, tr: Offset?, bl: Offset?, flip: Boolean, hidden: Boolean) {
    if (tl == null || tr == null || bl == null) return
    val still = Awo.still
    val show = remember(veil, flip) { Animatable(0f) }
    LaunchedEffect(veil, flip) {
        if (still) { show.snapTo(1f); delay(900); show.snapTo(0f) }
        else { show.animateTo(1f, tween(AwoDuration.quick)); delay(700); show.animateTo(0f, tween(AwoDuration.emphasised)) }
    }
    if (show.value > 0f && !hidden) Canvas(Modifier.matchParentSize()) {
        val to = android.graphics.Matrix().apply {
            setPolyToPoly(floatArrayOf(0f, 0f, veil.width.toFloat(), 0f, 0f, veil.height.toFloat()), 0, floatArrayOf(tl.x, tl.y, tr.x, tr.y, bl.x, bl.y), 0, 3)
        }
        clipRect(photo.left, photo.top, photo.right, photo.bottom) {
            drawContext.canvas.nativeCanvas.drawBitmap(veil, to, android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG).apply {
                val k = show.value * .62f
                colorFilter = android.graphics.ColorMatrixColorFilter(FloatArray(15) + floatArrayOf(0f, 0f, 0f, if (flip) -k else k, if (flip) 255 * k else 0f))
            })
        }
    }
}

/** A finger draws a loop round the subject: the focus ring's silver line with its dark edge, over the whole photo. */
@Composable
private fun BoxScope.Loop(onDrawn: (List<Offset>) -> Unit) {
    val line = remember { mutableStateListOf<Offset>() }
    val done by rememberUpdatedState(onDrawn)
    Canvas(
        Modifier.matchParentSize().semantics { contentDescription = "Draw a loop around the subject" }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val first = awaitFirstDown(requireUnconsumed = false); first.consume(); line.clear(); line += first.position; var alone = true
                    do {
                        val e = awaitPointerEvent(); val c = e.changes.firstOrNull { it.id == first.id } ?: break
                        // Two fingers look closer, as they do anywhere on the photo: that is no loop
                        if (e.changes.count { it.pressed } > 1) { alone = false; line.clear() }
                        if (alone && (c.position - line.last()).getDistance() > 3.dp.toPx()) line += c.position
                        e.changes.forEach { it.consume() }
                    } while (c.pressed)
                    // A touch without a loop is no answer yet: the line goes, and the next one counts
                    if (line.size >= 6) {
                        val w = line.maxOf { it.x } - line.minOf { it.x }; val h = line.maxOf { it.y } - line.minOf { it.y }
                        if (w > 16.dp.toPx() && h > 16.dp.toPx()) done(line.toList())
                    }
                    line.clear()
                }
            },
    ) {
        if (line.size < 2) return@Canvas
        val path = androidx.compose.ui.graphics.Path().apply { moveTo(line[0].x, line[0].y); for (i in 1 until line.size) { val a = line[i - 1]; val b = line[i]; quadraticTo(a.x, a.y, (a.x + b.x) / 2, (a.y + b.y) / 2) } }
        fun pen(w: androidx.compose.ui.unit.Dp) = Stroke(w.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round)
        drawPath(path, AwoNeutral.N0.copy(alpha = .35f), style = pen(5.5.dp)); drawPath(path, AwoNeutral.N96, style = pen(2.5.dp))
        // How the loop will close
        drawLine(AwoNeutral.N96.copy(alpha = .45f), line.last(), line.first(), 1.5.dp.toPx(), pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 6.dp.toPx())))
    }
}

/** How much bigger than fitting the photo is shown, so that it fills the box. Very long shapes stay whole instead. */
private fun filling(r: Rect, w: Float, h: Float): Float { val k = maxOf(w / r.width, h / r.height); return if (k <= 2.3f) k else 1f }

/** Undo and redo in one glass pill. Holding either opens the history. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun UndoRedo(s: EditSession) {
    val h = LocalHaptics.current
    Row(Modifier.height(48.dp).glass()) {
        for ((icon, label, on) in listOf(Triple(R.drawable.ic_awo_undo, "Undo", s.canUndo), Triple(R.drawable.ic_awo_redo, "Redo", s.canRedo))) {
            val source = remember { MutableInteractionSource() }
            Box(
                Modifier.size(50.dp, 48.dp).clip(Pill)
                    .combinedClickable(
                        source, null, enabled = on || s.steps.size > 1, onClickLabel = label, role = Role.Button, onLongClickLabel = "Show history",
                        onLongClick = { h.confirm(); s.fine = false; s.history = true }, onClick = { if (on) { h.mark(); if (label == "Undo") s.undo() else s.redo() } },
                    )
                    .semantics { contentDescription = label; if (!on) stateDescription = "Nothing to ${label.lowercase()}" },
                contentAlignment = Alignment.Center,
            ) { AwoIcon(icon, 20.dp, glassInk.copy(alpha = if (on) 1f else AwoState.disabledOpacity)) }
        }
    }
}

/** "Hold to compare": the original shows for as long as a finger is on it. */
@Composable
fun HoldPill(modifier: Modifier = Modifier, onHold: (Boolean) -> Unit) {
    Row(
        modifier.height(48.dp).pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown().consume(); onHold(true)
                do { val e = awaitPointerEvent(); e.changes.forEach { it.consume() } } while (e.changes.any { it.pressed })
                onHold(false)
            }
        }.semantics(mergeDescendants = true) { contentDescription = "Hold to compare with the original" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.height(40.dp).glass().padding(horizontal = 15.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AwoSpace.s4)) {
            AwoIcon(R.drawable.ic_awo_compare, 16.dp, glassInk); Text("Hold to compare", style = AwoType.secondary, color = glassInk)
        }
    }
}

/** Nine bars of brightness, dark to light. */
@Composable
private fun Histogram(bars: FloatArray, modifier: Modifier) {
    Box(modifier.size(104.dp, 56.dp).glass(RoundedCornerShape(AwoRadius.m)).semantics { contentDescription = "Histogram" }.drawBehind {
        val d = density; val x0 = 10 * d; val w = size.width - 20 * d; val top = 10 * d; val ht = size.height - 18 * d; val gap = 2 * d
        val bw = (w - gap * (bars.size - 1)) / bars.size
        bars.forEachIndexed { i, v -> val b = (v * ht).coerceAtLeast(2 * d); drawRoundRect(Color.White.copy(.6f), Offset(x0 + i * (bw + gap), top + ht - b), Size(bw, b), CornerRadius(2 * d)) }
    })
}
