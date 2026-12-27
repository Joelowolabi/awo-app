package app.awo.data

import android.content.Context
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import app.awo.edit.Adapt
import app.awo.edit.Analysis
import app.awo.edit.Edit
import app.awo.edit.Style
import app.awo.edit.Look
import app.awo.edit.Match
import app.awo.edit.Parts
import app.awo.edit.Portrait
import app.awo.edit.Pre
import app.awo.edit.Recipe
import app.awo.edit.Target
import app.awo.engine.Engine
import app.awo.engine.Picture
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Photos with looks on them, small and quick: look chips, the look screens, the batch grid. */
object Previews {
    private data class Key(val photo: Long, val recipe: Recipe, val px: Int)
    private val done = object : LruCache<Key, ImageBitmap>(48 * 1024) { override fun sizeOf(k: Key, v: ImageBitmap) = v.width * v.height * 4 / 1024 }
    private val small = LinkedHashMap<Pair<Long, Int>, Picture>(16, .75f, true)
    private val lock = Mutex()

    /** A decoded photo [edge] pixels on its long side, kept for a while because looks come in groups. */
    suspend fun picture(context: Context, photo: Photo, edge: Int = 512): Picture? = lock.withLock {
        small[photo.id to edge] ?: runCatching { decodePicture(context, photo.uri, edge) }.onFailure { if (it is CancellationException) throw it }.getOrNull()?.also {
            small[photo.id to edge] = it
            while (small.size > 14) { val k = small.keys.first(); small.remove(k)?.let { old -> Engine.forget(old) } }
        }
    }

    fun cached(photo: Photo, recipe: Recipe, px: Int): ImageBitmap? = done.get(Key(photo.id, recipe, px))

    /** [photo] with [recipe] on it, at most [px] on its long side. Null if the photo can't be opened. */
    suspend fun render(context: Context, photo: Photo, recipe: Recipe, px: Int): ImageBitmap? {
        val k = Key(photo.id, recipe, px)
        done.get(k)?.let { return it }
        val p = picture(context, photo, if (px <= 512) 512 else 1280) ?: return null
        Outlines.ready(context, photo.uri, p, recipe)
        return runCatching { Engine.render(p, recipe, px) }.onFailure { if (it is CancellationException) throw it }.getOrNull()?.asImageBitmap()?.also { done.put(k, it) }
    }

    /**
     * [render], given to [show] as it comes: a recipe with portrait blur, or with an edit of one part, is shown without it first, because the depth of
     * a photo the app hasn't seen takes a few seconds to work out.
     */
    suspend fun show(context: Context, photo: Photo, recipe: Recipe, px: Int, show: (ImageBitmap) -> Unit) {
        if (recipe.cuts && cached(photo, recipe, px) == null) render(context, photo, recipe.copy(portrait = Portrait(), parts = Parts()), px)?.let(show)
        render(context, photo, recipe, px)?.let(show)
    }

    /** The same, for a value that is being dragged: made fresh each time and not kept, or one drag would push every other preview out. */
    suspend fun live(context: Context, photo: Photo, recipe: Recipe, px: Int): ImageBitmap? {
        val p = picture(context, photo, if (px <= 512) 512 else 1280) ?: return null
        Outlines.ready(context, photo.uri, p, recipe)
        return runCatching { Engine.render(p, recipe, px) }.onFailure { if (it is CancellationException) throw it }.getOrNull()?.asImageBitmap()
    }

    /** Memory the previews hold, for Settings. */
    fun bytes(): Long = done.size() * 1024L
    fun clear() { done.evictAll() }
}

/** Decides how a look goes onto one particular photo. */
object Styler {
    /**
     * [look] on [photo] at [intensity], bent to fit the photo when the look allows it. [shoot] is what the photo's own
     * shoot has in common, in a batch: a look that doesn't adapt evens the photo out towards it first (Shoot).
     * [blur] turns the look's portrait blur on or off for this photo; null leaves it to the look.
     */
    suspend fun recipe(context: Context, photo: Photo, look: Look, intensity: Int = look.intensity, shoot: Target? = null, blur: Boolean? = null): Recipe {
        val r = colours(context, photo, look, intensity, shoot)
        return if (intensity == 0) r else r.copy(portrait = portrait(context, photo, look, blur))
    }

    /**
     * The look's portrait blur on [photo]: as strong and as deep as the look says, round this photo's own subject, which
     * is found when it is drawn (data/Outlines.kt).
     * Left to the look, it goes only on photos with someone in them, unless the look is for every photo.
     */
    suspend fun portrait(context: Context, photo: Photo, look: Look, blur: Boolean? = null): Portrait {
        if (look.portrait.isOff || blur == false || photo.isRaw) return Portrait()
        val made = photo.id == look.photoId
        if (blur == null && !made && !look.everywhere && (Analyzer.of(context, photo)?.faces ?: 0) == 0) return Portrait()
        return if (made) look.portrait else look.portrait.anywhere
    }

    private suspend fun colours(context: Context, photo: Photo, look: Look, intensity: Int, shoot: Target?): Recipe {
        // My style has no values of its own: it works them out for each photo
        if (look.id == Style.ID) return Recipe(Analyzer.of(context, photo)?.let { a -> withContext(Dispatchers.Default) { Styles(context).style.predict(a) } } ?: Edit(), intensity, lookId = Style.ID, lookName = look.name)
        val own = pre(context, photo, look)
        if (shoot == null || !own.isZero || adapts(look)) return look.recipe(intensity, own)
        return look.recipe(intensity, Analyzer.of(context, photo)?.let { Adapt.pre(it, shoot, 100, shoot = true) } ?: Pre())
    }

    private fun adapts(look: Look) = look.adaptive.enabled && look.adaptive.strength > 0 && look.adaptive.target != null

    /** The correction before the look. Nothing at all when the look doesn't adapt, so it's then exactly the plain look. */
    private suspend fun pre(context: Context, photo: Photo, look: Look): Pre {
        val t = look.adaptive.target
        if (!look.adaptive.enabled || look.adaptive.strength == 0 || t == null || photo.id == look.photoId) return Pre()
        return Analyzer.of(context, photo)?.let { Adapt.pre(it, t, look.adaptive.strength) } ?: Pre()
    }
}

/** Puts looks in order for one photo. */
object Ranker {
    /** Each look with how well it fits, 0–100, best first; null everywhere when there is nothing to go by yet. */
    suspend fun rank(context: Context, photo: Photo, looks: List<Look>, deep: Boolean = false): List<Pair<Look, Int?>> = rankWhy(context, photo, looks, deep).first

    /** Like [rank], with one line on why the first look fits, when one can be said (Match.why). */
    suspend fun rankWhy(context: Context, photo: Photo, looks: List<Look>, deep: Boolean = false): Pair<List<Pair<Look, Int?>>, String?> {
        val plain = looks.sortedByDescending { it.favourite }.map { it to null as Int? }
        val a = (if (deep) Analyzer.deeper(context, photo) else Analyzer.of(context, photo)) ?: return plain to null
        val store = Store(context)
        fun seen(id: Long) = store.get(Store.ANALYSIS, "$id")?.let { d -> runCatching { Analysis.fromJson(d.json) }.getOrNull() }
        val past = withContext(Dispatchers.IO) {
            // Only what the user chose counts: a look Best match or Auto-style picked would otherwise vote for itself
            // and a photo saved twice is one choice, its latest (uses come newest first)
            Looks(context).uses.value.filter { it.chosen && it.source != photo.id }.distinctBy { it.source }.take(400).mapNotNull { u -> seen(u.source)?.let { Match.Choice(u.lookId, it) } } +
                // Each look was made on a photo of its own, which says what kind of photo it is for
                looks.filter { it.photoId != 0L && it.photoId != photo.id }.mapNotNull { l -> seen(l.photoId)?.let { Match.Choice(l.id, it, Match.MADE) } }
        }
        val madeHere = looks.filter { it.photoId == photo.id }.map { it.id }.toSet()
        // My style is as good a match as it is sure of photos like this one
        val mine = looks.firstOrNull { it.id == Style.ID }; val rest = looks - listOfNotNull(mine).toSet()
        val own = mine?.let { withContext(Dispatchers.Default) { Styles(context).style.confidence()[a.scene] } ?: 5 }
        val s = Match.score(a, rest, past, madeHere)
        if (s == null) return (listOfNotNull(mine) + plain.map { it.first }.filter { it.id != Style.ID }).map { it to null as Int? } to null
        val order = (rest.zip(s) + listOfNotNull(mine?.let { it to own!! })).sortedWith(compareByDescending<Pair<Look, Int>> { it.second }.thenByDescending { it.first.favourite })
        val top = order.first().first
        return order.map { it.first to it.second as Int? } to (if (top.id == Style.ID) null else Match.why(a, top, past, madeHere))
    }
}
