package app.awo.work

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import app.awo.MainActivity
import app.awo.R
import app.awo.data.Batch
import app.awo.data.BatchItem
import app.awo.data.BatchState
import app.awo.data.Batches
import app.awo.data.ItemState
import app.awo.data.Looks
import app.awo.data.Photo
import app.awo.data.PhotoLibrary
import app.awo.data.Prefs
import app.awo.data.SaveFailed
import app.awo.data.Shared
import app.awo.data.Saver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Saves a batch, two photos at a time, whether or not the app is on screen. */
class BatchWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    private val batches = Batches(context)
    private val claimed = HashSet<Int>()
    private val lock = Mutex()
    private val big = Mutex()

    override suspend fun doWork(): Result { busy = true; try { return save() } finally { busy = false } }

    private suspend fun save(): Result {
        val b = batches.now.value ?: return Result.success()
        if (b.state != BatchState.Running) return Result.success()
        runCatching { setForeground(info(b)) }                       // refused only when started from the background; saving still works
        Saver.sweep(applicationContext)
        val photos = (PhotoLibrary.load(applicationContext) + Shared.all(applicationContext)).associateBy { it.id }
        val quality = Prefs(applicationContext).quality
        val begun = System.currentTimeMillis(); val before = b.finished
        coroutineScope {
            (0..1).map { async { while (true) { val i = next() ?: break; one(i, photos, quality)
                val done = batches.change { it.copy(msEach = (System.currentTimeMillis() - begun) / (it.finished - before).coerceAtLeast(1)) } ?: break
                if (done.state == BatchState.Running) Notes.batch(applicationContext, done)
            } } }.awaitAll()
        }
        Looks(applicationContext).refresh()
        val end = batches.change { if (it.state == BatchState.Running && it.waiting == 0) it.copy(state = BatchState.Done) else it }
        if (end != null && end.state != BatchState.Stopped) Notes.batch(applicationContext, end) else Notes.clearBatch(applicationContext)
        return Result.success()
    }

    /** The next photo nobody has taken, or null when there are none or the batch was paused or stopped. */
    private suspend fun next(): Int? = lock.withLock {
        val b = batches.now.value?.takeIf { it.state == BatchState.Running } ?: return null
        val i = b.items.indices.firstOrNull { it !in claimed && b.items[it].state == ItemState.Waiting } ?: return null
        claimed += i; i
    }

    private suspend fun one(i: Int, photos: Map<Long, Photo>, quality: Int) {
        val item = batches.now.value?.items?.getOrNull(i) ?: return
        val p = photos[item.photo]
        // Two very large photos at once could run the phone out of memory.
        val done = if (p != null && p.width.toLong() * p.height > 25_000_000) big.withLock { save(p, item, quality) } else save(p, item, quality)
        batches.change { b -> b.copy(items = b.items.toMutableList().also { it[i] = done }) }
    }

    private suspend fun save(p: Photo?, item: BatchItem, quality: Int): BatchItem = try {
        if (p == null) throw SaveFailed("Photo was deleted or moved.")
        item.copy(state = ItemState.Saved, copy = Saver.save(applicationContext, p, item.recipe, quality, suggested = item.suggested), reason = null)
    } catch (e: CancellationException) { throw e } catch (e: Throwable) {
        android.util.Log.e("Awo", "batch", e)
        item.copy(state = ItemState.Failed, reason = (e as? SaveFailed)?.message ?: if (e is OutOfMemoryError) "Photo is too large to save." else "The copy couldn't be made.")
    }

    override suspend fun getForegroundInfo() = info(batches.now.value ?: Batch("", "", emptyList()))
    private fun info(b: Batch) = ForegroundInfo(Notes.BATCH, Notes.batchNote(applicationContext, b), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)

    companion object {
        const val NAME = "batch"
        /** True while a batch is being saved in this process. */
        @Volatile var busy = false
    }
}

/** Pause, Resume and Cancel, pressed in the notification. */
class BatchButtons : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val b = Batches(context)
        when (intent.action) { "pause" -> b.pause(); "resume" -> b.resume(); "cancel" -> b.cancel() }
        if (intent.action != "cancel") b.now.value?.let { Notes.batch(context, it) }
    }
}

/** Every notification the app shows. */
object Notes {
    const val BATCH = 1; const val STYLED = 2; const val WATCH = 3
    private const val SAVING = "saving"; private const val DONE = "done"; private const val AUTO = "auto"; private const val WATCHING = "watching"

    private fun manager(c: Context) = c.getSystemService(NotificationManager::class.java).also {
        it.createNotificationChannel(NotificationChannel(SAVING, "Saving photos", NotificationManager.IMPORTANCE_LOW).apply { description = "Progress while copies are being saved"; setShowBadge(false) })
        it.createNotificationChannel(NotificationChannel(DONE, "Finished", NotificationManager.IMPORTANCE_DEFAULT).apply { description = "When a batch is finished" })
        it.createNotificationChannel(NotificationChannel(AUTO, "New shots styled", NotificationManager.IMPORTANCE_DEFAULT).apply { description = "When Auto-style has styled new photos" })
        it.createNotificationChannel(NotificationChannel(WATCHING, "Watching for new photos", NotificationManager.IMPORTANCE_MIN).apply { description = "Stays while Auto-style is always on"; setShowBadge(false) })
    }

    fun open(c: Context, where: String): PendingIntent = PendingIntent.getActivity(c, where.hashCode(), Intent(c, MainActivity::class.java).setAction(where).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    private fun press(c: Context, what: String) = PendingIntent.getBroadcast(c, what.hashCode(), Intent(c, BatchButtons::class.java).setAction(what), PendingIntent.FLAG_IMMUTABLE)

    fun batchNote(c: Context, b: Batch): android.app.Notification {
        manager(c)
        val n = b.items.size; val photos = if (n == 1) "1 photo" else "$n photos"
        val over = b.state == BatchState.Done
        return NotificationCompat.Builder(c, if (over) DONE else SAVING).setSmallIcon(R.drawable.ic_awo_looks).setColor(0xFF8E8E8E.toInt()).setContentIntent(open(c, "batch")).setOnlyAlertOnce(true).apply {
            if (over) {
                setAutoCancel(true)
                if (b.failed.isEmpty()) setContentTitle(if (n == 1) "1 photo saved" else "$n photos saved").setContentText("Tap to see them")
                else setContentTitle(if (b.failed.size == 1) "1 photo didn't save" else "${b.failed.size} photos didn't save").setContentText(if (b.saved == 0) "Your originals are safe." else "${b.saved} others saved fine.")
            } else {
                val paused = b.state == BatchState.Paused
                setContentTitle(if (paused) "Paused at ${b.finished}/$n" else "Saving $photos with ${b.title}")
                setContentText(listOfNotNull("${b.finished}/$n", if (paused) null else b.timeLeft).joinToString(" · "))
                setProgress(n, b.finished, false); setOngoing(!paused); setCategory(NotificationCompat.CATEGORY_PROGRESS)
                addAction(0, if (paused) "Resume" else "Pause", press(c, if (paused) "resume" else "pause")); addAction(0, "Cancel", press(c, "cancel"))
            }
        }.build()
    }

    fun batch(c: Context, b: Batch) { runCatching { manager(c).notify(BATCH, batchNote(c, b)) } }
    fun clearBatch(c: Context) { manager(c).cancel(BATCH) }

    fun styled(c: Context, n: Int) { runCatching { manager(c).notify(STYLED, NotificationCompat.Builder(c, AUTO).setSmallIcon(R.drawable.ic_awo_looks).setColor(0xFF8E8E8E.toInt()).setContentIntent(open(c, "auto")).setAutoCancel(true)
        .setContentTitle(if (n == 1) "1 new photo styled" else "$n new photos styled").setContentText("Tap to look them over").build()) } }
    fun clearStyled(c: Context) { manager(c).cancel(STYLED) }
    fun watching(c: Context): android.app.Notification { manager(c); return NotificationCompat.Builder(c, WATCHING).setSmallIcon(R.drawable.ic_awo_looks).setColor(0xFF8E8E8E.toInt()).setContentIntent(open(c, "auto")).setOngoing(true)
        .setContentTitle("Auto-style is on").setContentText("New camera photos get a styled copy").build() }
}
