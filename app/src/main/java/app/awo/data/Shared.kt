package app.awo.data

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * Photos sent to the app from another one: Share from Google Photos (an album included), WhatsApp or Files, or
 * "Open with". Each is copied into the app's own storage straight away, because the right to read it ends when the
 * sending app's screen closes, and a batch can still be saving after that. They never show in the gallery; what is
 * saved from them goes to Pictures/Awo like any other copy. Their ids are negative, so they never meet the library's.
 */
object Shared {
    private const val DIR = "shared"
    /** How long a shared photo is kept after it arrives, unless a batch still needs it. */
    private const val KEEP_MS = 7L * 24 * 60 * 60 * 1000

    /** The photos an intent carries: one for Share, Open with and Edit, several for Share with more than one. */
    fun uris(intent: Intent): List<Uri> = buildList {
        when (intent.action) {
            Intent.ACTION_SEND -> intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)?.let(::add)
            Intent.ACTION_SEND_MULTIPLE -> intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)?.let(::addAll)
            Intent.ACTION_VIEW, Intent.ACTION_EDIT -> intent.data?.let(::add)
            else -> return emptyList()
        }
        intent.clipData?.let { c -> for (i in 0 until c.itemCount) c.getItemAt(i).uri?.let(::add) }
    }.filter { it.scheme == "content" }.distinct()

    /** Copies [uris] in and returns them as photos, in the order sent. Ones that can't be read, or aren't images, are left out. */
    suspend fun take(context: Context, uris: List<Uri>): List<Photo> = withContext(Dispatchers.IO) {
        sweep(context)
        val base = -(System.currentTimeMillis() shl 10)
        uris.mapIndexedNotNull { i, u -> runCatching { one(context, u, base - i) }.getOrNull() }
    }

    /** Every shared photo still kept, for the batch screen and the saving worker. */
    suspend fun all(context: Context): List<Photo> = withContext(Dispatchers.IO) {
        dir(context).listFiles { f -> f.name.endsWith(".json") }.orEmpty().mapNotNull { f -> runCatching { read(JSONObject(f.readText()), dir(context)) }.getOrNull() }
    }

    private fun dir(context: Context) = File(context.filesDir, DIR).apply { mkdirs() }

    private fun one(context: Context, uri: Uri, id: Long): Photo? {
        val cr = context.contentResolver
        val mime = cr.getType(uri)?.lowercase() ?: "image/jpeg"
        if (!mime.startsWith("image/")) return null
        var name = ""
        runCatching { cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst() && !c.isNull(0)) name = c.getString(0) } }
        if (name.isBlank()) name = uri.lastPathSegment?.substringAfterLast('/')?.takeIf { '.' in it } ?: "Shared photo.${mime.substringAfter('/')}"
        val file = File(dir(context), "$id.${name.substringAfterLast('.', "jpg").lowercase().filter { it.isLetterOrDigit() }.take(5).ifEmpty { "jpg" }}")
        try {
            (cr.openInputStream(uri) ?: return null).use { i -> file.outputStream().use { i.copyTo(it, 1 shl 18) } }
            val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }.also { BitmapFactory.decodeFile(file.path, it) }
            val exif = runCatching { ExifInterface(file) }.getOrNull()
            val taken = exifTime(exif?.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL), exif?.getAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL), ZoneId.systemDefault())
                ?: exifTime(exif?.getAttribute(ExifInterface.TAG_DATETIME), exif?.getAttribute(ExifInterface.TAG_OFFSET_TIME), ZoneId.systemDefault())
                ?: System.currentTimeMillis()
            val photo = Photo(id, Uri.fromFile(file), name, taken, mime, "$DIR/", size.outWidth.coerceAtLeast(0), size.outHeight.coerceAtLeast(0), file.length(), exif?.rotationDegrees ?: 0)
            File(dir(context), "$id.json").writeText(write(photo).toString())
            return photo
        } catch (e: Exception) { file.delete(); throw e }
    }

    /** Shared photos older than a week go, unless the batch that is saving or paused still has them waiting. */
    private fun sweep(context: Context) {
        val needed = Batches(context).now.value?.takeIf { it.state == BatchState.Running || it.state == BatchState.Paused }
            ?.items?.filter { it.state == ItemState.Waiting }?.map { it.photo }?.toSet().orEmpty()
        val old = System.currentTimeMillis() - KEEP_MS
        dir(context).listFiles().orEmpty().filter { it.lastModified() < old && it.name.substringBefore('.').toLongOrNull() !in needed }.forEach { it.delete() }
    }

    private fun write(p: Photo) = JSONObject().put("id", p.id).put("file", File(p.uri.path!!).name).put("name", p.name).put("taken", p.takenAt).put("mime", p.mime)
        .put("w", p.width).put("h", p.height).put("bytes", p.bytes).put("turn", p.orientation)

    private fun read(j: JSONObject, dir: File): Photo? {
        val file = File(dir, j.getString("file")).takeIf { it.exists() } ?: return null
        return Photo(j.getLong("id"), Uri.fromFile(file), j.getString("name"), j.getLong("taken"), j.getString("mime"), "$DIR/", j.getInt("w"), j.getInt("h"), j.getLong("bytes"), j.optInt("turn"))
    }
}

/**
 * When a photo was taken, from its EXIF date ("2026:12:19 14:03:22") and, if the camera wrote one, its offset ("+01:00").
 * Without an offset the date is read in [zone], the phone's own. Null when there is no date or it can't be read.
 */
internal fun exifTime(date: String?, offset: String?, zone: ZoneId): Long? {
    val local = runCatching { LocalDateTime.parse(date?.trim() ?: return null, DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss")) }.getOrNull() ?: return null
    val at = offset?.trim()?.let { o -> runCatching { OffsetDateTime.of(local, ZoneOffset.of(o)) }.getOrNull() }
    return (at?.toInstant() ?: local.atZone(zone).toInstant()).toEpochMilli()
}
