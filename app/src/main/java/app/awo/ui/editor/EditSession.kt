package app.awo.ui.editor

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import app.awo.data.DepthMaps
import app.awo.data.Outlines
import app.awo.data.Photo
import app.awo.data.Thumbnails
import app.awo.data.decodePicture
import app.awo.edit.Area
import app.awo.edit.Crop
import app.awo.edit.DepthMap
import app.awo.edit.Edit
import app.awo.edit.Geometry
import app.awo.edit.Group
import app.awo.edit.Outline
import app.awo.edit.Param
import app.awo.edit.Parts
import app.awo.edit.Portrait
import app.awo.edit.Subject
import app.awo.edit.Recipe
import app.awo.edit.Spot
import app.awo.engine.Engine
import app.awo.engine.Picture
import app.awo.engine.Skins
import app.awo.ui.components.signed
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One thing you did: what the photo looked like after it, and what to call it. Steps with the same [tool] in a row become one. */
data class Step(val recipe: Recipe, val label: String, val tool: String? = null)

/**
 * One photo being edited. Lives in the app's ViewModel, so turning the phone doesn't lose the work.
 * Every change goes through [change] (live, while a finger moves) and [commit] (when it lifts), which
 * adds one step to the history.
 */
@Stable
class EditSession(
    private val context: Context, parent: CoroutineScope,
    /** The untouched original that everything is rendered from. */
    val photo: Photo,
    start: Recipe = Recipe(),
    /** The look this edit began from, for "+7 vs look". */
    val look: Edit? = null,
) {
    private val job = Job(parent.coroutineContext[Job])
    private val scope = CoroutineScope(parent.coroutineContext + job)

    var recipe by mutableStateOf(start)
        private set
    val steps = mutableStateListOf(Step(start, "Original".takeIf { start.isIdentity } ?: start.lookName ?: "Where you left it"))
    var at by mutableIntStateOf(0)
        private set

    var group by mutableStateOf<Group?>(Group.Light)                 // null = Geometry, unless [portrait]
    /** The Portrait tool is open: taps on the photo move the focus. */
    var portrait by mutableStateOf(false)
    var tool by mutableStateOf(Param.Exposure)
    /** What the tools work on: the whole photo, or only its subject or its background (edit/Parts.kt). */
    var area by mutableStateOf(Area.Photo)
        private set

    fun work(on: Area) { area = on; circling = false; tools(tool.group).let { t -> if (tool !in t) t.firstOrNull()?.let { tool = it } } }
    /** The tools of [g] that can work on [area]: grain or a vignette belong to the whole picture. */
    fun tools(g: Group) = Param.entries.filter { it.group == g && (area == Area.Photo || !it.whole) }
    /** The tools are on show and work on one part of the photo. */
    val onPart get() = area != Area.Photo && group != null && !portrait
    /** A tap on the photo, or a loop, says which subject is meant. */
    val choosing get() = if (portrait) depth != null else onPart
    var fine by mutableStateOf(false)
    var history by mutableStateOf(false)

    var picture by mutableStateOf<Picture?>(null)
        private set
    var failed by mutableStateOf(false)
        private set
    /**
     * The photo's depth, which portrait blur needs: the camera's, or worked out on the phone once Portrait opens on a
     * photo saved without one. Null until then, and when the model can't run.
     */
    var depth by mutableStateOf<DepthMap?>(null)
    /** True while the depth model works the photo's depth out. */
    var estimating by mutableStateOf(false)
    /** True when it couldn't. */
    var noDepth by mutableStateOf(false)
    /** True while the people in the photo are looked for, once Portrait opens. */
    var finding by mutableStateOf(false)
    /** The people in the photo, whole, once Portrait has looked for them (data/Subjects.kt). */
    var subject by mutableStateOf<Subject?>(null)
        private set
    /** True once the file has been looked at for depth. */
    var depthRead by mutableStateOf(false)
        private set
    /** A light slider is held: the preview stripes what is pure white or black (Engine.render's zebra). */
    var zebra by mutableStateOf(false)

    /** How many faces Skin tone can work on (engine/Skins.kt), or null while they're being looked for. */
    var faces by mutableStateOf<Int?>(null)
        private set
    var preview by mutableStateOf<ImageBitmap?>(null)
        private set
    var original by mutableStateOf<ImageBitmap?>(null)
        private set
    /** Nine luminance bars, 0–1. */
    var bars by mutableStateOf(FloatArray(9))
        private set
    /** The longest side the photo is being shown at, in pixels. */
    var showEdge by mutableIntStateOf(1080)

    /** Width and height of the photo, upright. */
    val size: Pair<Int, Int> get() = picture?.let { it.fullW to it.fullH } ?: if (photo.turned) photo.height to photo.width else photo.width to photo.height

    val canUndo by derivedStateOf { at > 0 }
    val canRedo by derivedStateOf { at < steps.size - 1 }
    /** The photo differs from how the editor opened it. */
    val changed by derivedStateOf { recipe.seen != steps[0].recipe.seen }
    /** What is kept somewhere already: the photo as the editor opened it, or as it was last saved as a look. */
    private var kept by mutableStateOf(start.seen)
    /** Closing asks first only when there is something here that isn't kept anywhere. */
    val dirty by derivedStateOf { recipe.seen != kept }
    /**
     * The photo as it is now has been saved as a look; [blurToo] false when its portrait blur was left out of it. What was
     * done to one part of the photo isn't in a look, so it is still to be kept.
     */
    fun keep(blurToo: Boolean = true) { kept = recipe.copy(parts = Parts()).let { if (blurToo) it.seen else it.copy(portrait = Portrait()) } }
    /** There is something here that a look could keep: a tool on the whole photo, or the blur. */
    val lookable get() = !recipe.edit.isIdentity || !recipe.portrait.isOff
    /** The values on show: the whole photo's, or its subject's or background's own. */
    val edit get() = recipe.edit(area)

    private var barsAt = 0L

    init {
        scope.launch {
            preview = Thumbnails.thumbnail(context, photo.uri, 512)
            picture = runCatching { decodePicture(context, photo.uri, 2400) }.onFailure { failed = true }.getOrNull()
            // The model's depth only when the photo already has blur; otherwise when Portrait opens
            picture?.let { depth = DepthMaps.attach(context, photo.uri, it, estimate = !recipe.portrait.isOff) }
            depthRead = true
            picture?.let { p ->
                val n = Skins.attach(p).tones.size; faces = n
                // Portrait takes a few seconds to understand a photo. One with a face in it gets a head start, unless it is left at once
                if (n > 0) { delay(1500); Outlines.ahead(context, photo.uri, p) }
            }
        }
        // Whatever changes which subject stays sharp (a tap, a loop, undo, a look), that subject is found before it is drawn
        scope.launch {
            snapshotFlow { picture?.takeIf { area != Area.Photo || !recipe.parts.isOff || depth != null && !recipe.portrait.isOff }?.let { it to recipe.portrait } }.distinctUntilChanged { a, b -> a?.first === b?.first && a?.second?.pick == b?.second?.pick }.collectLatest { a -> if (a != null) seek(a.first, a.second) }
        }
        // Always draws the newest state and skips the ones in between, so the preview never falls behind the finger.
        scope.launch {
            snapshotFlow { picture?.let { Ask(it, shownRecipe(), showEdge, depth != null, outline, zebra) } }.filterNotNull().conflate().collect { a ->
                val b = runCatching { Engine.render(a.picture, a.recipe, a.edge, zebra = a.zebra) }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; android.util.Log.e("Awo", "preview", it) }.getOrNull() ?: return@collect
                preview = b.asImageBitmap()
                a.outline?.let { o -> if (veil?.first !== o) Engine.veil(a.picture, a.recipe.portrait.pick, o)?.let { veil = o to it } }
                val now = System.nanoTime()
                if (!a.zebra && now - barsAt > 100_000_000) { barsAt = now; bars = withContext(Dispatchers.Default) { luminance(b) } }
            }
        }
    }

    private data class Ask(val picture: Picture, val recipe: Recipe, val edge: Int, val depth: Boolean, val outline: Outline?, val zebra: Boolean)

    /** While cropping, the whole photo is drawn and the frame sits on top of it. */
    private fun shownRecipe(): Recipe = if (group != null || history || portrait) sought() else sought().copy(
        geometry = recipe.geometry.copy(angle = 0f, crop = Crop.FULL), edit = recipe.edit.with(Param.Vignette, 0),
    )

    /** While a new subject is looked for, the one before it stays cut out. */
    private fun sought(): Recipe = when {
        !recipe.cuts || settled?.pick == recipe.portrait.pick -> recipe
        else -> recipe.copy(portrait = settled?.let { recipe.portrait.copy(focus = it.focus, loop = it.loop) } ?: Portrait())
    }

    /** The untouched photo in the same frame, for hold to compare. */
    fun compare() {
        val p = picture ?: return
        scope.launch { original = runCatching { Engine.render(p, Recipe(geometry = shownRecipe().geometry), showEdge) }.getOrNull()?.asImageBitmap() }
    }

    fun change(r: Recipe) { recipe = r }
    /** The tools' values for the part they work on ([area]). */
    fun change(e: Edit) { recipe = recipe.with(area, e) }
    fun change(g: Geometry) { recipe = recipe.copy(geometry = g) }
    fun change(p: Portrait) { recipe = recipe.copy(portrait = p) }

    private var started = false

    /** The subject that stays sharp, whole, once it has been found (data/Outlines.kt); null when there is none there. */
    var outline by mutableStateOf<Outline?>(null)
        private set
    /** All but the subject, as the blur itself cut it, with the subject it belongs to: darkened for a moment when it is found. */
    var veil by mutableStateOf<Pair<Outline, android.graphics.Bitmap>?>(null)
        private set
    /** The portrait whose subject has been looked for: what the preview shows. */
    private var settled by mutableStateOf<Portrait?>(null)
    /** The subject asked for has been looked for, found or not. */
    val sure get() = settled?.pick == recipe.portrait.pick
    /** The next stroke on the photo is a loop round the subject. */
    var circling by mutableStateOf(false)

    private suspend fun seek(p: Picture, want: Portrait) {
        finding = true
        try {
            val o = Outlines.attach(context, photo.uri, p, want.pick)
            subject = p.subject; outline = o; settled = want
        } finally { finding = false }
    }

    /**
     * The first time Portrait opens: the depth worked out if the camera saved none, and on a photo
     * with no blur yet, Blur 50 round the subject the app finds, whatever it is, or, where nothing stands out, on the
     * nearest large area. One step in the history.
     */
    fun startPortrait() {
        if (started || !depthRead) return
        val p = picture ?: return
        started = true
        scope.launch {
            if (depth == null) {
                estimating = true
                depth = try { DepthMaps.attach(context, photo.uri, p) } finally { estimating = false }
            }
            if (depth == null) { noDepth = true; return@launch }
            if (!recipe.portrait.isOff) return@launch
            change(recipe.portrait.copy(blur = Portrait.START)); commit(portraitLabel(), "portrait")
        }
    }

    /** Back to the subject the app finds by itself. */
    fun autoFocus() = pick(null, null, "Subject found")

    /** The subject is what is at [spot], a point of the upright photo, 0–1 each way. In Portrait it turns the blur on if it was off. */
    fun focus(spot: Spot) = pick(spot, null, "Subject tapped")

    /** The subject is what [drawn] goes round: a finger's line on the upright photo, 0–1 each way. */
    fun circle(drawn: List<Spot>) {
        // A stroke that goes round nothing is no answer yet: the next one counts
        val loop = Portrait.loop(drawn); if (Portrait.enclosed(loop) < .0008f) return
        pick(null, loop, "Subject circled")
    }

    private fun pick(focus: Spot?, loop: List<Spot>?, label: String) {
        if (!choosing) return
        circling = false
        change(recipe.portrait.copy(blur = recipe.portrait.blur.takeIf { it > 0 || !portrait } ?: Portrait.START, focus = focus, loop = loop)); commit(label, "portrait focus")
    }

    /** Where the blur is focused now, in the upright photo; null without depth. */
    val focusAt: Spot? get() = depth?.let { settled?.focus ?: outline?.middle ?: it.auto }

    fun portraitLabel() = if (recipe.portrait.isOff) "Portrait off" else "Portrait blur ${recipe.portrait.blur}"

    /** Adds what just happened to the history. Nothing is ever dropped: changing course after an undo keeps the steps ahead. */
    fun commit(label: String, tool: String? = null) {
        if (recipe == steps[at].recipe) return
        if (at < steps.size - 1) steps.add(Step(steps[at].recipe, "Back to step ${at + 1}"))
        if (tool != null && steps.last().tool == tool && steps.size > 1) steps[steps.size - 1] = Step(recipe, label, tool) else steps.add(Step(recipe, label, tool))
        at = steps.size - 1
    }
    fun set(p: Param, v: Int) = change(edit.with(p, v))
    fun commit(p: Param) = did("${p.label} ${if (p.signed) signed(edit[p]) else "${edit[p]}"}", p.key)
    /** [commit] for what a tool did, with the part it did it to. */
    fun did(label: String, tool: String) = if (area == Area.Photo) commit(label, tool) else commit("${area.label}: ${label.replaceFirstChar { it.lowercase() }}", "$tool ${area.name}")
    fun resetPart() { change(Edit()); commit("${area.label}: reset") }

    fun goTo(i: Int) { at = i.coerceIn(0, steps.size - 1); recipe = steps[at].recipe }
    fun undo() = goTo(at - 1)
    fun redo() = goTo(at + 1)
    fun resetAll() { change(Recipe()); commit("Reset all") }

    fun close() { job.cancel(); picture?.let { p -> CoroutineScope(Dispatchers.Default).launch { Engine.forget(p) } } }

    private fun luminance(b: Bitmap): FloatArray {
        val w = b.width; val step = maxOf(1, b.height / 160); val row = IntArray(w); val n = FloatArray(9)
        var y = 0
        while (y < b.height) {
            b.getPixels(row, 0, w, 0, y, w, 1)
            var x = 0
            while (x < w) { val c = row[x]; n[(((c shr 16 and 255) * 54 + (c shr 8 and 255) * 183 + (c and 255) * 19) / 256 * 9 / 256).coerceIn(0, 8)]++; x += step }
            y += step
        }
        // The fullest bar is the full height; the square root keeps small ones visible.
        val top = n.max().coerceAtLeast(1f)
        return FloatArray(9) { kotlin.math.sqrt(n[it] / top) }
    }
}
