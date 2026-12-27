package app.awo.data

import android.content.Context
import app.awo.edit.Look
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.json.JSONObject

/** One time a look was used on a photo that was saved. */
/** One copy saved with a look. [chosen] is false when Best match or Auto-style picked the look rather than the user. */
data class Use(val copyId: Long, val lookId: String, val at: Long, val adapted: Boolean, val source: Long, val intensity: Int, val chosen: Boolean = true)

/** The user's looks, in their own order. Changes show at once and are written behind. */
class Looks private constructor(context: Context) {
    private val store = Store(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private val _list = MutableStateFlow<List<Look>?>(null)
    /** Null until they have been read. */
    val list: StateFlow<List<Look>?> = _list.asStateFlow()
    private val _uses = MutableStateFlow<List<Use>>(emptyList())
    /** Every saved copy that still remembers its look, newest first. */
    val uses: StateFlow<List<Use>> = _uses.asStateFlow()

    init {
        scope.launch {
            _list.value = store.all(Store.LOOK).mapNotNull { d -> Look.fromJson(d.json, d.pos) }.sortedBy { it.pos }
            refreshUses()
        }
    }

    /** The looks, waiting for them to be read if the app has only just started. */
    suspend fun ready(): List<Look> = list.filterNotNull().first()

    fun get(id: String?): Look? = _list.value?.firstOrNull { it.id == id }

    private fun edit(f: (List<Look>) -> List<Look>) { _list.value = f(_list.value.orEmpty()).sortedBy { it.pos } }

    /** Adds a look, or replaces the one with the same id. */
    fun put(look: Look) { edit { l -> l.filter { it.id != look.id } + look }; scope.launch { store.put(Store.LOOK, look.id, look.toStored(), look.pos) } }

    fun delete(id: String) { edit { l -> l.filter { it.id != id } }; scope.launch { store.delete(Store.LOOK, id) } }

    /** New looks go to the front, where they're easiest to find. */
    fun firstPos(): Double = (_list.value?.firstOrNull()?.pos ?: 0.0) - 1

    fun duplicate(look: Look): Look {
        val l = _list.value.orEmpty(); val next = l.getOrNull(l.indexOfFirst { it.id == look.id } + 1)
        val now = System.currentTimeMillis()
        return look.copy(id = java.util.UUID.randomUUID().toString(), name = freeName(look.name), favourite = false, created = now, updated = now, pos = if (next == null) look.pos + 1 else (look.pos + next.pos) / 2).also { put(it) }
    }

    /** "Warm film", then "Warm film 2": the first name nobody has. */
    fun freeName(name: String, except: String? = null): String {
        val taken = _list.value.orEmpty().filter { it.id != except }.map { it.name.lowercase() }.toSet()
        if (name.lowercase() !in taken) return name
        val stem = name.replace(Regex(" \\d+$"), ""); var n = 2
        while ("$stem $n".lowercase() in taken) n++
        return "$stem $n"
    }

    /** Sets the whole order after a drag. */
    fun reorder(ids: List<String>) {
        val l = _list.value.orEmpty().map { k -> val i = ids.indexOf(k.id); if (i < 0) k else k.copy(pos = i.toDouble()) }
        _list.value = l.sortedBy { it.pos }
        scope.launch { l.forEach { store.put(Store.LOOK, it.id, it.toStored(), it.pos) } }
    }

    /** Looks from a file. One that is already here is replaced only if it is the same look; a different one with the same name gets a number. */
    fun import(looks: List<Look>): Int {
        var p = (_list.value?.lastOrNull()?.pos ?: 0.0) + 1
        for (k in looks) {
            val mine = get(k.id)
            put(k.copy(name = freeName(k.name, k.id), pos = mine?.pos ?: p++, photoId = mine?.photoId ?: k.photoId, created = mine?.created ?: k.created))
        }
        return looks.size
    }

    /** Call after copies are saved or removed. */
    fun refresh() { scope.launch { refreshUses() } }

    private fun refreshUses() {
        _uses.value = store.all(Store.COPY).mapNotNull { d ->
            val r: JSONObject = d.json.optJSONObject("recipe") ?: return@mapNotNull null
            if (r.isNull("lookId")) null else Use(d.id.toLongOrNull() ?: 0, r.optString("lookId"), d.at, r.optJSONObject("pre")?.let { p -> listOf("stops", "warmth", "tint", "contrast").any { p.optDouble(it, 0.0) != 0.0 } } ?: false, d.json.optLong("source"), r.optInt("intensity", 100), !d.json.optBoolean("suggested"))
        }.sortedByDescending { it.at }
    }

    companion object {
        @Volatile private var one: Looks? = null
        operator fun invoke(context: Context): Looks = one ?: synchronized(this) { one ?: Looks(context.applicationContext).also { one = it } }
    }
}
