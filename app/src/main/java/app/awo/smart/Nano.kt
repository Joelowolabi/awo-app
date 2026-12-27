package app.awo.smart

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import app.awo.data.Prefs
import app.awo.edit.NanoReply
import app.awo.edit.Scene
import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.prompt.Generation
import com.google.mlkit.genai.prompt.ImagePart
import com.google.mlkit.genai.prompt.TextPart
import com.google.mlkit.genai.prompt.generateContentRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/** Gemini Nano, running on the phone. It only ever adds to what the app already knows: without it everything still works. */
object Nano {
    enum class State { Ready, CanDownload, Downloading, Missing }

    private val model by lazy { Generation.getClient() }
    private val turn = Mutex()

    suspend fun state(): State = try {
        when (model.checkStatus()) { FeatureStatus.AVAILABLE -> State.Ready; FeatureStatus.DOWNLOADABLE -> State.CanDownload; FeatureStatus.DOWNLOADING -> State.Downloading; else -> State.Missing }
    } catch (e: CancellationException) { throw e } catch (e: Throwable) { Log.w("Awo", "nano", e); State.Missing }

    /** Asks the phone to fetch the model. The phone does the downloading, not this app. True when it's there. */
    suspend fun download(onBytes: (Long) -> Unit): Boolean {
        var ok = false
        try { model.download().collect { s -> when (s) { is DownloadStatus.DownloadProgress -> onBytes(s.totalBytesDownloaded); is DownloadStatus.DownloadCompleted -> ok = true; else -> {} } } }
        catch (e: CancellationException) { throw e } catch (e: Throwable) { Log.w("Awo", "nano download", e) }
        return ok
    }

    /** What the photo is of. Null when it is switched off, missing, busy, slow or unsure; the caller then keeps what it had. */
    suspend fun scene(context: Context, photo: Bitmap): Scene? {
        if (!Prefs(context).nano) return null
        return turn.withLock {
            withTimeoutOrNull(8_000) {
                try {
                    if (state() != State.Ready) return@withTimeoutOrNull null
                    val r = model.generateContent(generateContentRequest(ImagePart(photo), TextPart(NanoReply.ASK)) { temperature = 0f; maxOutputTokens = 8 })
                    r.candidates.firstOrNull()?.text?.let { NanoReply.read(it) }
                } catch (e: CancellationException) { throw e } catch (e: Throwable) { Log.w("Awo", "nano", e); null }
            }
        }
    }
}
