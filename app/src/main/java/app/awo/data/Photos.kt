package app.awo.data

import android.content.ContentUris
import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** One photo from the phone's media library. */
data class Photo(
    val id: Long,
    val uri: Uri,
    val name: String,
    /** When it was taken, in epoch milliseconds (falls back to when it was added). */
    val takenAt: Long,
    val mime: String,
    val path: String,
    val width: Int,
    val height: Int,
    val bytes: Long,
    /** EXIF rotation in degrees. */
    val orientation: Int = 0,
) {
    val isRaw: Boolean get() = mime == "image/x-adobe-dng" || name.endsWith(".dng", ignoreCase = true)
    val isCamera: Boolean get() = path.startsWith("DCIM/Camera", ignoreCase = true)
    /** Copies the app saves go to Pictures/Awo/. */
    val isAwoCopy: Boolean get() = path.startsWith("Pictures/Awo", ignoreCase = true)
    val day: LocalDate get() = Instant.ofEpochMilli(takenAt).atZone(ZoneId.systemDefault()).toLocalDate()
    /** Width over height as stored; null when the library doesn't know. Rotated photos can be off, so treat it as a hint. */
    val aspect: Float? get() = if (width > 0 && height > 0) (if (turned) height.toFloat() / width else width.toFloat() / height) else null
    val turned: Boolean get() = orientation == 90 || orientation == 270
    val baseName: String get() = name.substringBeforeLast('.')
    /** For an app copy ("PXL_1_awo2.jpg"), the original's name without extension ("PXL_1"). */
    val originalBase: String get() = baseName.replace(AWO_SUFFIX, "")
}

enum class PhotoFilter(val label: String) { Camera("Camera"), All("All"), Edited("Edited in A\u0300wo\u0323\u0300") }

private val AWO_SUFFIX = Regex("_awo\\d*$")

object PhotoLibrary {
    private val collection: Uri = MediaStore.Images.Media.EXTERNAL_CONTENT_URI

    /** Every image the app can see, newest first. With partial access this is only the chosen photos. */
    suspend fun load(context: Context): List<Photo> = withContext(Dispatchers.IO) {
        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.DATE_TAKEN,
            MediaStore.Images.Media.DATE_ADDED,
            MediaStore.Images.Media.MIME_TYPE,
            MediaStore.Images.Media.RELATIVE_PATH,
            MediaStore.Images.Media.WIDTH,
            MediaStore.Images.Media.HEIGHT,
            MediaStore.Images.Media.SIZE,
            MediaStore.Images.Media.ORIENTATION,
        )
        val sort = "${MediaStore.Images.Media.DATE_TAKEN} DESC, ${MediaStore.Images.Media.DATE_ADDED} DESC"
        val out = ArrayList<Photo>()
        context.contentResolver.query(collection, projection, null, null, sort)?.use { c ->
            val iId = c.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
            val iName = c.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
            val iTaken = c.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_TAKEN)
            val iAdded = c.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_ADDED)
            val iMime = c.getColumnIndexOrThrow(MediaStore.Images.Media.MIME_TYPE)
            val iPath = c.getColumnIndexOrThrow(MediaStore.Images.Media.RELATIVE_PATH)
            val iW = c.getColumnIndexOrThrow(MediaStore.Images.Media.WIDTH)
            val iH = c.getColumnIndexOrThrow(MediaStore.Images.Media.HEIGHT)
            val iSize = c.getColumnIndexOrThrow(MediaStore.Images.Media.SIZE)
            val iTurn = c.getColumnIndexOrThrow(MediaStore.Images.Media.ORIENTATION)
            while (c.moveToNext()) {
                val id = c.getLong(iId)
                val taken = if (c.isNull(iTaken)) c.getLong(iAdded) * 1000 else c.getLong(iTaken)
                out += Photo(
                    id = id,
                    uri = ContentUris.withAppendedId(collection, id),
                    name = c.getString(iName) ?: "",
                    takenAt = taken,
                    mime = c.getString(iMime) ?: "",
                    path = c.getString(iPath) ?: "",
                    width = c.getInt(iW),
                    height = c.getInt(iH),
                    bytes = c.getLong(iSize),
                    orientation = c.getInt(iTurn),
                )
            }
        }
        // Newest first by capture time; DATE_TAKEN can be missing, so sort again on the merged value.
        out.sortByDescending { it.takenAt }
        out
    }

    /**
     * RAW + JPEG pairs: when a DNG has a JPEG with the same name in the same folder,
     * the JPEG is the one that opens. Returns the JPEG for a DNG, or null if it is RAW-only.
     */
    fun jpegPairOf(raw: Photo, all: List<Photo>): Photo? =
        all.firstOrNull { !it.isRaw && it.path == raw.path && it.baseName.equals(raw.baseName, ignoreCase = true) }

    fun filter(all: List<Photo>, f: PhotoFilter): List<Photo> = when (f) {
        PhotoFilter.All -> all
        PhotoFilter.Camera -> all.filter { it.isCamera }
        PhotoFilter.Edited -> all.filter { it.isAwoCopy }
    }

    /** Emits once whenever the media library changes, so new shots appear without a refresh. */
    fun changes(context: Context): Flow<Unit> = callbackFlow {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { trySend(Unit) }
        }
        context.contentResolver.registerContentObserver(collection, true, observer)
        awaitClose { context.contentResolver.unregisterContentObserver(observer) }
    }
}
