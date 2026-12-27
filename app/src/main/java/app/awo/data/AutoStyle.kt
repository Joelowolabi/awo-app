package app.awo.data

import android.content.Context
import android.os.PowerManager
import app.awo.edit.Look
import app.awo.edit.Recipe
import app.awo.edit.Style
import app.awo.work.AutoWork
import app.awo.work.Notes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

enum class AutoChoice { Look, Best, Style }

/** A camera photo the app styled by itself, waiting for the user to look at it. */
data class AutoShot(val photo: Long, val copy: Saved, val look: String, val recipe: Recipe, val at: Long)

/** Styles new camera photos by itself. Off until switched on, and only for photos taken after that. */
class AutoStyle private constructor(private val context: Context) {
    private val prefs = Prefs(context); private val store = Store(context)
    private val turn = Mutex()
    private val _shots = MutableStateFlow<List<AutoShot>>(emptyList())
    /** Styled and not looked over yet, newest first. */
    val shots: StateFlow<List<AutoShot>> = _shots.asStateFlow()
    private val _working = MutableStateFlow<Pair<Int, Int>?>(null)
    /** Which photo of how many is being styled right now. */
    val working: StateFlow<Pair<Int, Int>?> = _working.asStateFlow()

    init { _shots.value = store.all(Store.AUTO).mapNotNull { read(it) }.sortedByDescending { it.at } }

    val on get() = prefs.bool("autoOn")
    val always get() = prefs.bool("autoAlways")
    val choice get() = runCatching { AutoChoice.valueOf(prefs.string("autoChoice") ?: "") }.getOrDefault(AutoChoice.Look)
    val lookId get() = prefs.string("autoLook")

    fun turn(on: Boolean) {
        if (on) prefs.set("autoSince", System.currentTimeMillis())
        prefs.set("autoOn", on); AutoWork.refresh(context)
    }
    fun setAlways(v: Boolean) { prefs.set("autoAlways", v); AutoWork.refresh(context) }
    fun choose(c: AutoChoice, look: String? = lookId) { prefs.set("autoLook", look); prefs.set("autoChoice", c.name) }

    /** The look in use, or null when it was deleted or isn't ready; then nothing is styled. */
    fun fixed(): Look? = when (choice) { AutoChoice.Look -> Looks(context).get(lookId); AutoChoice.Style -> Styles(context).look; AutoChoice.Best -> null }
    val ready get() = if (choice == AutoChoice.Best) !Looks(context).list.value.isNullOrEmpty() else fixed() != null

    /** Styles whatever is new. Safe to call as often as you like: no photo is ever done twice. Returns how many were styled. */
    suspend fun run(): Int = turn.withLock {
        withContext(Dispatchers.Default) {
            var made = 0; var total = 0
            try {
                // New photos can arrive while the last ones are being styled, so look again until there are none
                while (on) {
                    val todo = waiting(); if (todo.isEmpty()) break
                    total += todo.size
                    for ((i, p) in todo.withIndex()) { _working.value = (total - todo.size + i + 1) to total; if (one(p)) made++; if (saver()) break }
                    if (saver()) break
                }
            } finally { _working.value = null }
            if (made > 0) { Looks(context).refresh(); if (!visible) Notes.styled(context, _shots.value.size) }
            made
        }
    }

    private fun saver() = context.getSystemService(PowerManager::class.java).isPowerSaveMode

    private suspend fun waiting(): List<Photo> {
        if (!on || saver() || Looks(context).ready().isEmpty() && choice != AutoChoice.Style || !ready) return emptyList()
        val since = prefs.long("autoSince", Long.MAX_VALUE)
        val fresh = runCatching { PhotoLibrary.load(context) }.getOrDefault(emptyList()).filter { eligible(it, since) }
        if (fresh.isEmpty()) return emptyList()
        val done = store.all(Store.AUTO).filter { it.json.optInt("tries") >= 2 || it.json.optString("state") != "trying" }.map { it.id }.toSet()
        // A photo the user already made a copy of is theirs; it also covers a stop between saving and writing it down
        val owned = store.all(Store.COPY).map { it.json.optLong("source") }.toSet()
        return fresh.filter { "${it.id}" !in done && it.id !in owned }.reversed()
    }

    private suspend fun one(p: Photo): Boolean {
        val tries = store.get(Store.AUTO, "${p.id}")?.json?.optInt("tries") ?: 0
        store.put(Store.AUTO, "${p.id}", JSONObject().put("state", "trying").put("tries", tries + 1))
        return try {
            val look = fixed() ?: Ranker.rank(context, p, listOfNotNull(Styles(context).look) + Looks(context).list.value.orEmpty()).firstOrNull()?.first ?: return false
            val recipe = Styler.recipe(context, p, look)
            val copy = Saver.save(context, p, recipe, prefs.quality, suggested = true)
            withContext(NonCancellable) { keep(AutoShot(p.id, copy, look.name, recipe, System.currentTimeMillis())) }
            true
        } catch (e: CancellationException) { throw e } catch (e: Throwable) { android.util.Log.w("Awo", "auto", e); false }
    }

    private fun keep(s: AutoShot) {
        store.put(Store.AUTO, "${s.photo}", JSONObject().put("state", "new").put("uri", s.copy.uri.toString()).put("id", s.copy.id).put("name", s.copy.name).put("look", s.look).put("recipe", s.recipe.toJson()).put("made", s.at))
        _shots.value = (_shots.value.filter { it.photo != s.photo } + s).sortedByDescending { it.at }
    }

    private fun read(d: Doc): AutoShot? = if (d.json.optString("state") != "new") null else runCatching {
        AutoShot(d.id.toLong(), Saved(android.net.Uri.parse(d.json.getString("uri")), d.json.getLong("id"), d.json.getString("name"), d.id.toLong()), d.json.getString("look"), Recipe.fromJson(d.json.getJSONObject("recipe")), d.json.getLong("made"))
    }.getOrNull()

    /** Looked over: the copies stay, and the photos are never styled again. */
    private fun settle(l: List<AutoShot>) {
        l.forEach { store.put(Store.AUTO, "${it.photo}", JSONObject().put("state", "done")) }
        val gone = l.map { it.photo }.toSet(); _shots.value = _shots.value.filter { it.photo !in gone }
        if (_shots.value.isEmpty()) Notes.clearStyled(context)
    }

    fun keepAll() = settle(_shots.value)
    suspend fun remove(s: AutoShot): Boolean { val ok = Saver.remove(context, s.copy); settle(listOf(s)); Looks(context).refresh(); return ok }
    /** Takes every new copy away again. Returns how many. */
    suspend fun undoAll(): Int { val l = _shots.value; val n = l.count { Saver.remove(context, it.copy) }; settle(l); Looks(context).refresh(); return n }
    /** Makes a removed copy again, exactly as it was. */
    suspend fun restore(s: AutoShot, p: Photo) { keep(s.copy(copy = Saver.save(context, p, s.recipe, prefs.quality, suggested = true))); Looks(context).refresh() }

    companion object {
        /** True while the app is on screen: the pill in the gallery says it then, not a notification. */
        @Volatile var visible = false

        /** Camera photos only, taken after the switch was turned on. Screenshots and downloads live in other folders. */
        fun eligible(p: Photo, since: Long) = p.isCamera && !p.isRaw && !p.isAwoCopy && p.takenAt >= since

        @Volatile private var one: AutoStyle? = null
        operator fun invoke(context: Context): AutoStyle = one ?: synchronized(this) { one ?: AutoStyle(context.applicationContext).also { one = it } }
    }
}
