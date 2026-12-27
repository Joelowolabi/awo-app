package app.awo.data

import android.content.Context
import app.awo.edit.Edit
import app.awo.edit.Example
import app.awo.edit.Group
import app.awo.edit.Look
import app.awo.edit.Adaptive
import app.awo.edit.Pairing
import app.awo.edit.Param
import app.awo.edit.Recipe
import app.awo.edit.Style
import app.awo.engine.Engine
import app.awo.engine.Picture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.max

/** The user's before-and-after pairs, and the style they add up to. Nothing here leaves the phone. */
class Styles private constructor(private val context: Context) {
    private val store = Store(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1))
    private val _examples = MutableStateFlow<List<Example>>(emptyList())
    /** Newest first. */
    val examples: StateFlow<List<Example>> = _examples.asStateFlow()
    @Volatile var style = Style(emptyList()); private set

    init { scope.launch { show(store.all(Store.PAIR).mapNotNull { d -> runCatching { Example.fromJson(d.id, d.json) }.getOrNull() }) } }

    private fun show(l: List<Example>) { val s = l.sortedByDescending { it.at }; style = Style(s); _examples.value = s }

    /** The style as something that can be picked like any look, once there are enough examples. */
    val look: Look? get() = if (style.on) LOOK else null

    /** A copy the user made by hand is an example. [tweak]: it started from an automatic result, so it corrects one. */
    fun learn(copy: Saved, photo: Photo, recipe: Recipe) {
        val e = Style.flatten(recipe); if (e.isIdentity) return
        scope.launch {
            val a = Analyzer.of(context, photo) ?: return@launch
            put(Example("${copy.id}", photo.id, photo.name, a, e, System.currentTimeMillis(), tweak = recipe.lookId == Style.ID || !recipe.pre.isZero))
        }
    }

    /** Keeps at most the 400 newest, so guessing stays instant. */
    fun put(x: Example) { scope.launch {
        show(_examples.value.filter { it.id != x.id } + x); store.put(Store.PAIR, x.id, x.toJson())
        _examples.value.drop(400).forEach { drop(it.id) }
    } }
    fun remove(id: String) { scope.launch { drop(id) } }
    private fun drop(id: String) { show(_examples.value.filter { it.id != id }); store.delete(Store.PAIR, id) }
    fun reset() { scope.launch { show(emptyList()); store.clear(Store.PAIR) } }
    fun export(): String = JSONObject().put("schema", 1).put("kind", "awo-style").put("examples", JSONArray(_examples.value.map { it.toJson() })).toString(2)

    /** Pairs made elsewhere that could be learned from: edited file to its original. */
    suspend fun candidates(all: List<Photo>): List<Pair<Photo, Photo>> = withContext(Dispatchers.Default) {
        val byId = all.associateBy { it.id }; val done = _examples.value.filter { it.imported }.mapNotNull { it.id.removePrefix("i").toLongOrNull() }.toSet()
        Pairing.find(all.filter { !it.isRaw && !it.isAwoCopy }.map { Pairing.File(it.id, it.baseName, it.path, it.takenAt, it.isCamera) }, done).mapNotNull { (e, o) -> (byId[e] ?: return@mapNotNull null) to (byId[o] ?: return@mapNotNull null) }
    }

    /** Works out what was done to [original] to get [edited], and keeps it. False when the two can't be compared. */
    suspend fun import(edited: Photo, original: Photo): Boolean {
        val a = Analyzer.of(context, original) ?: return false
        val e = Fitter.fit(context, original, edited) ?: return false
        put(Example("i${edited.id}", original.id, original.name, a, e, edited.takenAt.coerceAtLeast(1), imported = true))
        return true
    }

    companion object {
        private val LOOK = Look(id = Style.ID, name = "My style", edit = Edit(), groups = Group.entries.toSet(), adaptive = Adaptive(enabled = false), created = 0)
        @Volatile private var one: Styles? = null
        operator fun invoke(context: Context): Styles = one ?: synchronized(this) { one ?: Styles(context.applicationContext).also { one = it } }
    }
}

/** Finds slider values that turn one photo into another, by trying them in the app's own engine. */
object Fitter {
    private val TRY = listOf(Param.Exposure, Param.Warmth, Param.Contrast, Param.Saturation, Param.Tint, Param.Shadows, Param.Highlights, Param.Blacks, Param.Whites, Param.Fade)

    suspend fun fit(context: Context, from: Photo, to: Photo): Edit? {
        val a = runCatching { decodePicture(context, from.uri, 128) }.getOrNull() ?: return null
        val b = runCatching { decodePicture(context, to.uri, 128) }.getOrNull() ?: return null
        val same = abs(a.fullW.toFloat() / a.fullH - b.fullW.toFloat() / b.fullH) < .02f
        val goal = features(b, if (same) a.bitmap.width to a.bitmap.height else null)
        suspend fun miss(e: Edit): Double { val g = features(Picture(Engine.render(a, Recipe(e), 128)), if (same) a.bitmap.width to a.bitmap.height else null); var s = 0.0; for (i in goal.indices) { val d = (g[i] - goal[i]).toDouble(); s += d * d }; return s / goal.size + e.values.values.sumOf { abs(it) } * 2e-8 }
        var best = Edit(); var err = miss(best)
        // One slider at a time, in steps that halve: slow to describe, but a second or so on the GPU
        for (step in intArrayOf(32, 16, 8, 4, 2)) for (round in 0..1) {
            var moved = false
            for (p in TRY) for (dir in intArrayOf(1, -1)) {
                while (true) { val t = best.with(p, best[p] + dir * step); if (t == best) break; val m = miss(t); if (m >= err) break; best = t; err = m; moved = true }
            }
            if (!moved) break
        }
        Engine.forget(a)
        return best
    }

    /** Pixel by pixel when the two line up; otherwise only how bright and how coloured the whole is. */
    private fun features(p: Picture, size: Pair<Int, Int>?): FloatArray {
        val b = if (size != null && (p.bitmap.width != size.first || p.bitmap.height != size.second)) android.graphics.Bitmap.createScaledBitmap(p.bitmap, size.first, size.second, true) else p.bitmap
        val px = IntArray(b.width * b.height); b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
        val out = FloatArray(px.size * 3)
        for (i in px.indices) { val r = (px[i] shr 16 and 255) / 255f; val g = (px[i] shr 8 and 255) / 255f; val u = (px[i] and 255) / 255f; out[i] = (r * .3f + g * .6f + u * .1f) * 1.4f; out[px.size + i] = r - g; out[px.size * 2 + i] = u - g }
        if (size != null) return out
        return FloatArray(96 * 3).also { q -> for (c in 0..2) { val part = out.copyOfRange(px.size * c, px.size * (c + 1)); part.sort(); for (k in 0 until 96) q[c * 96 + k] = part[max(0, (part.size - 1) * k / 95)] } }
    }
}
