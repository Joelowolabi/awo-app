package app.awo.work

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.provider.MediaStore
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.awo.data.AutoStyle
import app.awo.data.PhotoLibrary
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import java.time.Duration

/** Notices new photos: a trigger on the photo library, and, if the user wants, a service that never stops watching. */
object AutoWork {
    private const val WATCH = "auto-watch"; private const val NOW = "auto-now"

    /** Sets everything to match the switches. Called when one changes and each time the app opens. */
    fun refresh(context: Context) {
        val auto = AutoStyle(context); val wm = WorkManager.getInstance(context)
        if (!auto.on) { wm.cancelUniqueWork(WATCH); wm.cancelUniqueWork(NOW); context.stopService(Intent(context, AutoService::class.java)); return }
        wm.enqueueUniqueWork(WATCH, ExistingWorkPolicy.KEEP, trigger())
        if (auto.always) runCatching { context.startForegroundService(Intent(context, AutoService::class.java)) } else context.stopService(Intent(context, AutoService::class.java))
    }

    /** Catches up on anything missed. */
    fun catchUp(context: Context) { if (AutoStyle(context).on) WorkManager.getInstance(context).enqueueUniqueWork(NOW, ExistingWorkPolicy.KEEP, OneTimeWorkRequestBuilder<AutoWorker>().build()) }

    /** The trigger fires once, so each run sets up the next. */
    internal fun again(context: Context) { if (AutoStyle(context).on) WorkManager.getInstance(context).enqueueUniqueWork(WATCH, ExistingWorkPolicy.APPEND_OR_REPLACE, trigger()) }

    private fun trigger() = OneTimeWorkRequestBuilder<AutoWorker>().addTag(WATCH).setConstraints(
        Constraints.Builder().addContentUriTrigger(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true).setTriggerContentUpdateDelay(Duration.ofSeconds(3)).setTriggerContentMaxDelay(Duration.ofSeconds(20)).build(),
    ).build()

    internal fun isWatch(tags: Set<String>) = WATCH in tags
}

class AutoWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        try { AutoStyle(applicationContext).run() } finally { if (AutoWork.isWatch(tags)) AutoWork.again(applicationContext) }
        return Result.success()
    }
}

/** Always-on watching, with its notification, for when triggers stop after the app is swiped away. */
class AutoService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @OptIn(FlowPreview::class)
    override fun onCreate() {
        super.onCreate()
        startForeground(Notes.WATCH, Notes.watching(this), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        scope.launch { AutoStyle(this@AutoService).run(); PhotoLibrary.changes(this@AutoService).debounce(2_500).collect { AutoStyle(this@AutoService).run() } }
    }
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int) = START_STICKY
    override fun onDestroy() { scope.cancel(); super.onDestroy() }
    override fun onBind(intent: Intent?): IBinder? = null
}

/** The phone was restarted: start watching again. */
class AutoBoot : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) { if (intent.action == Intent.ACTION_BOOT_COMPLETED) AutoWork.refresh(context) }
}
