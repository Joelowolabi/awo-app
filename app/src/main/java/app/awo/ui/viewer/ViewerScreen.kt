package app.awo.ui.viewer

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.awo.R
import app.awo.data.Photo
import app.awo.data.PhotoInfo
import app.awo.data.Thumbnails
import app.awo.data.readInfo
import app.awo.ui.components.AwoIconButton
import app.awo.ui.components.Btn
import app.awo.ui.components.FolderKind
import app.awo.ui.components.LocalBackdrop
import app.awo.ui.components.LocalHaptics
import app.awo.ui.components.LocalMilky
import app.awo.ui.components.StateMessage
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
import app.awo.ui.theme.AwoType
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/** What the pieces above the photo need to know about it. */
class ViewerScope(val photo: Photo, val showInfo: () -> Unit, val close: () -> Unit)

/**
 * Full-screen photo: swipe between photos, pinch and double-tap to zoom, swipe down to close.
 * The photo sits above the [sheet]; a tap clears everything away so it has the whole screen.
 *
 * [styled] is the current photo with a look on it, or null for the untouched photo. [onPress] reports a
 * finger resting on the photo, which shows the original.
 */
@Composable
fun ViewerScreen(
    photos: List<Photo>, start: Int, tileBounds: (Long) -> Rect?, onClose: () -> Unit,
    onPage: (Photo) -> Unit = {}, styled: ImageBitmap? = null, styledFor: Long? = null, onPress: (Boolean) -> Unit = {},
    overPhoto: @Composable BoxScope.(ViewerScope) -> Unit = {}, sheet: @Composable (ViewerScope) -> Unit,
) = AwoDarkScope {
    if (photos.isEmpty()) { LaunchedEffect(Unit) { onClose() }; return@AwoDarkScope }
    val pager = rememberPagerState(initialPage = start.coerceIn(0, photos.size - 1)) { photos.size }
    val current = photos[pager.currentPage.coerceAtMost(photos.size - 1)]
    val context = LocalContext.current
    val density = LocalDensity.current
    val still = Awo.still
    val h = LocalHaptics.current
    var chrome by remember { mutableStateOf(true) }
    var info by remember { mutableStateOf(false) }
    val pull = remember { Animatable(0f) }                          // how far the photo has been pulled down, in px
    val open = remember { Animatable(0f) }                          // 0 = still a tile in the grid, 1 = here
    val scope = rememberCoroutineScope()
    var sheetPx by remember { mutableIntStateOf(with(density) { 352.dp.roundToPx() }) }
    val backdrop = rememberBackdrop()

    LaunchedEffect(Unit) { open.animateTo(1f, tween(if (still) AwoDuration.quick else AwoDuration.emphasised, easing = AwoEasing.decelerate)) }
    LaunchedEffect(current.id) { onPage(current) }
    // Leaving always finishes, even if something interrupts the way out; a second Back while it goes changes nothing.
    var leaving by remember { mutableStateOf(false) }
    fun leave() {
        if (leaving) return
        leaving = true
        scope.launch { try { open.animateTo(0f, tween(if (still) AwoDuration.quick else (AwoDuration.emphasised * .7f).toInt(), easing = AwoEasing.standard)) } finally { onClose() } }
    }
    BackHandler { if (info) info = false else leave() }

    val thumb by produceState(Thumbnails.cached(current.uri, 512), current.uri) { value = Thumbnails.thumbnail(context, current.uri, 512) }
    val light by produceState(.35f, thumb) { thumb?.let { value = topLightness(it) } }
    var behind by remember { mutableFloatStateOf(1f) }              // how much of the button row has photo behind it
    val lit = if (behind > .6f) light else light * behind * .5f
    backdrop.lightness = lit
    val top = styled?.takeIf { styledFor == current.id }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val full = maxHeight
        val fullPx = constraints.maxHeight.toFloat(); val widthPx = constraints.maxWidth.toFloat()
        // The photo tucks 12 dp under the sheet, as drawn; alone it takes the whole screen.
        val shown = chrome || info
        val room = if (shown) full - with(density) { sheetPx.toDp() } - 8.dp + 12.dp else full
        val tall = with(density) { (widthPx / (current.aspect ?: 1f)).toDp() }
        val heroTarget = if (shown && (current.aspect ?: 1f) < .85f && tall < room) tall else room
        val hero by animateDpAsState(heroTarget, tween(if (still) 0 else AwoDuration.standard, easing = AwoEasing.standard), label = "hero")
        val corner by animateDpAsState(if (shown) AwoRadius.x2xl else 0.dp, tween(AwoDuration.standard), label = "corner")
        val fade = (open.value * (1f - pull.value / (fullPx * .6f))).coerceIn(0f, 1f)
        // The viewer takes every touch, also while it opens and closes, so nothing underneath is tapped by accident.
        Box(Modifier.fillMaxSize().background(AwoNeutral.N0.copy(alpha = fade)).pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } } })
        val bar = with(density) { AwoLayout.topBarTop.toPx() to 48.dp.toPx() }
        val photoTop = fitted(current.aspect ?: 1f, widthPx, with(density) { hero.toPx() }).top
        LaunchedEffect(photoTop, current.id) { behind = if (current.isRaw) 0f else ((bar.first + bar.second - photoTop) / bar.second).coerceIn(0f, 1f) }

        val arrived = open.value >= 1f
        if (arrived || still) Box(
            Modifier.fillMaxWidth().height(hero)
                .graphicsLayer { alpha = if (still) open.value else 1f; shape = RoundedCornerShape(0.dp, 0.dp, corner, corner); clip = pull.value == 0f }
                .backdropSource(backdrop),
        ) {
            HorizontalPager(pager, beyondViewportPageCount = 1, key = { photos.getOrNull(it)?.id ?: it }, pageSpacing = AwoSpace.s4) { page ->
                val p = photos[page]
                ZoomablePhoto(
                    p, if (styledFor == p.id) styled else null, pulled = if (page == pager.currentPage) pull.value else 0f, screenH = fullPx,
                    onTap = { chrome = !chrome },
                    onPress = { on -> if (on) h.compareStart() else h.compareEnd(); onPress(on) },
                    onPull = { v -> scope.launch { pull.snapTo(v) } },
                    onPullEnd = { go -> if (go) leave() else scope.launch { pull.animateTo(0f, tween(AwoDuration.standard)) } },
                )
            }
            if (shown) Box(Modifier.fillMaxWidth().height(120.dp).background(AwoDark.scrimTop))
        } else (top ?: thumb)?.let { img ->
            // The tile itself grows into the photo, and shrinks back on the way out.
            // With no tile to go back to (another tab, a saved copy), the photo fades where it is instead.
            val tile = tileBounds(current.id)
            val to = fitted(current.aspect ?: (img.width.toFloat() / img.height), widthPx, with(density) { hero.toPx() }).translate(0f, pull.value)
            val from = tile ?: Rect(to.left + to.width * .04f, to.top + to.height * .04f, to.right - to.width * .04f, to.bottom - to.height * .04f)
            val r = lerp(from, to, open.value)
            Image(
                img, null, contentScale = ContentScale.Crop,
                modifier = Modifier.offset { IntOffset(r.left.roundToInt(), r.top.roundToInt()) }
                    .size(with(density) { r.width.toDp() }, with(density) { r.height.toDp() })
                    .graphicsLayer { alpha = if (tile == null) open.value else 1f }
                    .clip(RoundedCornerShape(if (tile == null) 0.dp else AwoRadius.m * (1f - open.value))),
            )
        }

        val here = ViewerScope(current, { info = true }, ::leave)
        CompositionLocalProvider(LocalBackdrop provides backdrop, LocalMilky provides (lit > .5f)) {
            AnimatedVisibility(shown && !leaving && open.value > .4f && pull.value == 0f, Modifier.align(Alignment.TopCenter), enter = fadeIn(), exit = fadeOut()) {
                Row(
                    Modifier.fillMaxWidth().padding(top = AwoLayout.topBarTop, start = 14.dp, end = 14.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    AwoIconButton(R.drawable.ic_awo_back, "Back", ::leave, kind = Btn.Glass)
                    if (!info) CapturePill(current)
                    AwoIconButton(R.drawable.ic_awo_info, "Info", { info = !info }, kind = if (info) Btn.Primary else Btn.Glass)
                }
            }
            if (arrived && chrome && !info && pull.value == 0f) Box(Modifier.fillMaxWidth().height(hero)) { overPhoto(here) }
        }

        AnimatedVisibility(
            chrome && !info && !leaving && open.value > .3f && pull.value == 0f, Modifier.align(Alignment.BottomCenter),
            enter = if (still) fadeIn() else slideInVertically(tween(AwoDuration.emphasised, easing = AwoEasing.decelerate)) { it },
            exit = if (still) fadeOut() else slideOutVertically(tween((AwoDuration.emphasised * .7f).toInt(), easing = AwoEasing.accelerate)) { it },
        ) { Box(Modifier.padding(8.dp).onSizeChanged { if (it.height > 0) sheetPx = it.height }) { sheet(here) } }
        AnimatedVisibility(
            info, Modifier.align(Alignment.BottomCenter),
            enter = if (still) fadeIn() else slideInVertically(tween(AwoDuration.emphasised, easing = AwoEasing.decelerate)) { it },
            exit = if (still) fadeOut() else slideOutVertically(tween((AwoDuration.emphasised * .7f).toInt(), easing = AwoEasing.accelerate)) { it },
        ) { InfoSheet(current, { info = false }) { openInGooglePhotos(context, current) } }
        // On the way out nothing here answers a tap: a late tap on Edit or a look would open a screen for a photo that is leaving.
        if (leaving) Box(Modifier.fillMaxSize().pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } } })
    }
}

/** Where a photo of this [aspect] lands when it fits the box; nearly matching shapes fill it. */
internal fun fitted(aspect: Float, w: Float, h: Float): Rect {
    val fitH = minOf(w / aspect, h)
    val fit = Size(fitH * aspect, fitH)
    val cover = maxOf(w / fit.width, h / fit.height)
    val s = if (cover <= 1.08f) cover else 1f
    val fw = fit.width * s; val fh = fit.height * s
    return Rect(Offset((w - fw) / 2, (h - fh) / 2), Size(fw, fh))
}

/** Mean lightness of the top fifth, where the glass buttons sit. */
internal fun topLightness(img: ImageBitmap): Float {
    val h = (img.height / 5).coerceAtLeast(1)
    val px = IntArray(img.width * h)
    runCatching { img.readPixels(px, 0, 0, img.width, h) }.onFailure { return .35f }
    var sum = 0L; var n = 0
    var i = 0
    while (i < px.size) { val c = px[i]; sum += (c shr 16 and 255) * 3 + (c shr 8 and 255) * 6 + (c and 255); n++; i += 7 }
    return sum / 10f / 255f / n
}

/** "Today, 18:42" over "50 MP · f/1.7 · ISO 640". */
@Composable
private fun CapturePill(photo: Photo) {
    val context = LocalContext.current
    val info by produceState<PhotoInfo?>(null, photo.id) { value = readInfo(context, photo) }
    val facts = listOfNotNull(photo.megapixels, info?.aperture, info?.iso?.let { "ISO $it" }).joinToString(" · ")
    Column(
        Modifier.height(48.dp).glass().padding(horizontal = 18.dp).semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(photo.shortWhen(), style = AwoType.caption, color = glassInk, maxLines = 1)
        Text(facts, style = AwoType.caption.copy(fontSize = AwoType.secondary.fontSize), color = glassInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ZoomablePhoto(
    photo: Photo, styled: ImageBitmap?, pulled: Float, screenH: Float,
    onTap: () -> Unit, onPress: (Boolean) -> Unit, onPull: (Float) -> Unit, onPullEnd: (Boolean) -> Unit,
) {
    if (photo.isRaw) {
        Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { onTap() } }, contentAlignment = Alignment.Center) {
            StateMessage("RAW isn't supported yet", "This photo is RAW only, with no JPEG beside it. Set the Pixel camera to RAW + JPEG and the JPEG opens here.", Modifier.padding(top = 60.dp))
        }
        return
    }
    val context = LocalContext.current
    var scale by remember(photo.id) { mutableFloatStateOf(1f) }
    var offset by remember(photo.id) { mutableStateOf(Offset.Zero) }
    var box by remember { mutableStateOf(IntSize.Zero) }
    var shape by remember(photo.id) { mutableFloatStateOf(photo.aspect ?: 1f) }
    // Enough pixels for the screen first; a larger decode only when you zoom in.
    val edge = if (scale > 1.05f) 4096 else 2400
    var failed by remember(photo.id) { mutableStateOf(false) }
    val image by produceState(Thumbnails.cached(photo.uri, 512), photo.id, edge) {
        if (value == null) value = Thumbnails.thumbnail(context, photo.uri, 512)
        val b = Thumbnails.full(context, photo.uri, edge)
        if (b != null) value = b.asImageBitmap() else failed = true
    }
    val tap by rememberUpdatedState(onTap)
    val press by rememberUpdatedState(onPress)
    val doPull by rememberUpdatedState(onPull)
    val endPull by rememberUpdatedState(onPullEnd)

    fun clamp(o: Offset, s: Float): Offset {
        // As far as the photo itself reaches, so its edge never comes inside the screen
        if (box.width == 0) return Offset.Zero
        val r = fitted(shape, box.width.toFloat(), box.height.toFloat())
        val maxX = (r.width * s - box.width).coerceAtLeast(0f) / 2f; val maxY = (r.height * s - box.height).coerceAtLeast(0f) / 2f
        return Offset(o.x.coerceIn(-maxX, maxX), o.y.coerceIn(-maxY, maxY))
    }

    Box(
        Modifier
            .fillMaxSize()
            .onSizeChanged { box = it; offset = clamp(offset, scale) }
            .pointerInput(photo.id) {
                var held = false
                detectTapGestures(
                    onTap = { tap() },
                    onLongPress = { if (scale < 1.05f) { held = true; press(true) } },
                    onPress = { tryAwaitRelease(); if (held) { held = false; press(false) } },
                    onDoubleTap = { p ->
                        if (scale > 1.05f) { scale = 1f; offset = Offset.Zero }
                        else { scale = 2.5f; offset = clamp((Offset(size.width / 2f, size.height / 2f) - p) * 1.5f, 2.5f) }
                    },
                )
            }
            .pointerInput(photo.id) {
                val slop = viewConfiguration.touchSlop
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var total = Offset.Zero
                    var decided = false; var pulling = false; var pull = 0f; var zoomed = false
                    do {
                        val event = awaitPointerEvent()
                        val fingers = event.changes.count { it.pressed }
                        val pan = event.calculatePan()
                        if (fingers >= 2) {
                            zoomed = true
                            val s = (scale * event.calculateZoom()).coerceIn(1f, 8f)
                            // Zoom around the fingers, not the middle of the photo.
                            val c = event.calculateCentroid() - Offset(size.width / 2f, size.height / 2f)
                            offset = clamp((offset - c) * (s / scale) + c + pan, s); scale = s
                            event.changes.forEach { it.consume() }
                        } else if (scale > 1.01f) {
                            // Zoomed: pan the photo; at the side edge, let the pager take over to change photo.
                            val next = clamp(offset + pan, scale)
                            if (next.x != offset.x || abs(pan.y) > abs(pan.x)) { offset = next; event.changes.forEach { it.consume() } }
                        } else if (!zoomed) {
                            // Not zoomed: a downward drag pulls the photo away to close it.
                            if (!decided) {
                                total += pan
                                if (total.getDistance() > slop) { decided = true; pulling = total.y > 0 && total.y > abs(total.x) * 1.2f }
                            }
                            if (pulling && event.changes.none { it.isConsumed }) {
                                pull = (pull + pan.y).coerceAtLeast(0f); doPull(pull)
                                event.changes.forEach { it.consume() }
                            }
                        }
                    } while (event.changes.any { it.pressed })
                    if (scale < 1.05f) { scale = 1f; offset = Offset.Zero }
                    if (pulling) endPull(pull > screenH * .14f)
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        val img = styled ?: image
        if (img != null) SideEffect { shape = img.width.toFloat() / img.height }
        if (img != null && box.width > 0) {
            val r = fitted(img.width.toFloat() / img.height, box.width.toFloat(), box.height.toFloat())
            val d = LocalDensity.current
            Image(
                img, "Photo, ${photo.shortWhen()}", contentScale = ContentScale.FillBounds,
                modifier = Modifier.requiredSize(with(d) { r.width.toDp() }, with(d) { r.height.toDp() }).graphicsLayer {
                    val s = scale * (1f - pulled / screenH * .25f).coerceIn(.75f, 1f)
                    scaleX = s; scaleY = s
                    translationX = offset.x; translationY = offset.y + pulled
                },
            )
        } else if (failed) StateMessage("Can't open this photo", "It may have been deleted or moved by another app.", folder = FolderKind.Error, folderLabel = "Missing")
    }
}

fun openInGooglePhotos(context: Context, photo: Photo) {
    val view = Intent(Intent.ACTION_VIEW).setDataAndType(photo.uri, photo.mime.ifEmpty { "image/*" }).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    try { context.startActivity(Intent(view).setPackage("com.google.android.apps.photos")) }
    catch (_: ActivityNotFoundException) { runCatching { context.startActivity(Intent.createChooser(view, null)) } }
}
