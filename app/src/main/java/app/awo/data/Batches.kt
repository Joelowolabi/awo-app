package app.awo.data

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import app.awo.edit.Recipe
import app.awo.work.BatchWorker
import app.awo.work.Notes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit
import org.json.JSONArray
import org.json.JSONObject

enum class ItemState { Waiting, Saved, Failed }
enum class BatchState { Running, Paused, Stopped, Done }

/** One photo in a batch: what it gets, and how that went. */
/** [suggested]: Best match picked the look and the user kept it. */
data class BatchItem(val photo: Long, val recipe: Recipe, val state: ItemState = ItemState.Waiting, val copy: Saved? = null, val reason: String? = null, val suggested: Boolean = false)

/** A set of photos being saved. It's written down after every photo, so nothing is lost if the phone stops the app. */
data class Batch(val id: String, val title: String, val items: List<BatchItem>, val state: BatchState = BatchState.Running, val started: Long = System.currentTimeMillis(), val msEach: Long = 0) {
    val saved get() = items.count { it.state == ItemState.Saved }
    val failed get() = items.filter { it.state == ItemState.Failed }
    val waiting get() = items.count { it.state == ItemState.Waiting }
    val finished get() = items.size - waiting
    /** "About 6 seconds left", once there is something to go by. */
    val timeLeft: String? get() {
        if (msEach == 0L || waiting == 0) return null
        val s = (msEach * waiting / 1000).toInt()
        return when { s < 5 -> "A few seconds left"; s < 60 -> "About $s seconds left"; s < 100 -> "About a minute left"; else -> "About ${(s + 30) / 60} minutes left" }
    }

    fun toJson(): JSONObject = JSONObject().put("title", title).put("state", state.name).put("started", started).put("msEach", msEach).put("items", JSONArray(items.map { i ->
        JSONObject().put("photo", i.photo).put("recipe", i.recipe.toJson()).put("state", i.state.name).put("reason", i.reason ?: JSONObject.NULL).put("suggested", i.suggested).apply { i.copy?.let { put("copy", JSONObject().put("uri", it.uri.toString()).put("id", it.id).put("name", it.name)) } }
    }))

    companion object {
        fun fromJson(id: String, o: JSONObject): Batch {
            val a = o.getJSONArray("items")
            return Batch(id, o.optString("title"), (0 until a.length()).map { n ->
                val i = a.getJSONObject(n); val photo = i.getLong("photo")
                BatchItem(photo, Recipe.fromJson(i.getJSONObject("recipe")), ItemState.valueOf(i.getString("state")), i.optJSONObject("copy")?.let { Saved(android.net.Uri.parse(it.getString("uri")), it.getLong("id"), it.getString("name"), photo) }, if (i.isNull("reason")) null else i.optString("reason"), i.optBoolean("suggested"))
            }, BatchState.valueOf(o.getString("state")), o.optLong("started"), o.optLong("msEach"))
        }
    }
}

/** The one batch at a time, shared by the screens, the notification and the worker that does the saving. */
class Batches private constructor(private val context: Context) {
    private val store = Store(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private val _now = MutableStateFlow<Batch?>(null)
    val now: StateFlow<Batch?> = _now.asStateFlow()

    init { _now.value = store.all(Store.BATCH).lastOrNull()?.let { d -> runCatching { Batch.fromJson(d.id, d.json) }.getOrNull() } }

    /** Every change goes through here, one at a time, and is written down before anyone builds on it. */
    @Synchronized fun change(f: (Batch) -> Batch): Batch? {
        val b = _now.value ?: return null; val n = f(b); _now.value = n
        if (n != b) store.put(Store.BATCH, n.id, n.toJson())
        return n
    }

    @Synchronized fun start(title: String, items: List<BatchItem>) {
        store.clear(Store.BATCH)
        val b = Batch("${System.currentTimeMillis()}", title, items)
        _now.value = b; store.put(Store.BATCH, b.id, b.toJson())
        run()
    }

    private fun run() { WorkManager.getInstance(context).enqueueUniqueWork(BatchWorker.NAME, ExistingWorkPolicy.REPLACE, OneTimeWorkRequestBuilder<BatchWorker>().setBackoffCriteria(BackoffPolicy.LINEAR, 10, TimeUnit.SECONDS).build()) }

    fun pause() { change { if (it.state == BatchState.Running) it.copy(state = BatchState.Paused) else it } }
    fun resume() { change { it.copy(state = BatchState.Running) }; run() }
    /** Stops after the photos being written right now. What is already saved stays. */
    fun cancel() { change { it.copy(state = BatchState.Stopped) }; Notes.clearBatch(context) }
    fun retry() { change { b -> b.copy(state = BatchState.Running, items = b.items.map { if (it.state == ItemState.Failed) it.copy(state = ItemState.Waiting, reason = null) else it }) }; run() }

    /** Removes every copy this batch made. Returns how many. */
    suspend fun undo(): Int {
        val b = _now.value ?: return 0
        val gone = b.items.mapNotNull { it.copy }.count { Saver.remove(context, it) }
        dismiss(); Looks(context).refresh()
        return gone
    }

    @Synchronized fun dismiss() { _now.value = null; store.clear(Store.BATCH); Notes.clearBatch(context) }

    /** After the phone closed the app half way: carry on from the next photo. */
    fun wake() { scope.launch { if (_now.value?.state == BatchState.Running && !BatchWorker.busy) run() } }          // Android would wait half a minute before trying again }

    companion object {
        @Volatile private var one: Batches? = null
        operator fun invoke(context: Context): Batches = one ?: synchronized(this) { one ?: Batches(context.applicationContext).also { one = it } }
    }
}
