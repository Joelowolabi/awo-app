package app.awo.data

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import app.awo.edit.Recipe
import app.awo.engine.Engine
import app.awo.engine.Picture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/** A copy that was just saved. */
data class Saved(val uri: Uri, val id: Long, val name: String, val from: Long)

/** A failure the user can act on, in plain words. */
class SaveFailed(message: String, cause: Throwable? = null) : Exception(message, cause)

/** How a saved copy was made, so it can be opened and edited again from the original. */
data class CopyRecord(val copyId: Long, val sourceId: Long, val sourceName: String, val recipe: Recipe, val at: Long)

object Saver {
    const val FOLDER = "Pictures/Awo/"
    private val naming = Mutex()

    /** "PXL_1_awo", then "PXL_1_awo2" and so on: the first one nobody has. */
    fun nextName(base: String, taken: Set<String>): String {
        val stem = base + "_awo"
        if (stem.lowercase() !in taken) return stem
        var n = 2
        while ("$stem$n".lowercase() in taken) n++
        return "$stem$n"
    }

    /**
     * Makes the finished JPEG and adds it to the library. Nothing shows up in the gallery until the file is
     * complete, so stopping half way never leaves a broken photo.
     */
    suspend fun save(context: Context, photo: Photo, recipe: Recipe, quality: Int, picture: Picture? = null, suggested: Boolean = false): Saved = withContext(Dispatchers.IO) {
        if (freeBytes() < 60_000_000) throw SaveFailed("Not enough space. Free up some storage and try again.")
        val src = try { picture ?: decodePicture(context, photo.uri) } catch (e: OutOfMemoryError) { throw SaveFailed("Photo is too large to open.", e) } catch (e: java.io.FileNotFoundException) { throw SaveFailed("Photo was deleted or moved.", e) } catch (e: java.io.IOException) { throw SaveFailed("Photo couldn't be read.", e) }
        ensureActive()
        Outlines.ready(context, photo.uri, src, recipe)
        val done = try { Engine.export(src, recipe) } finally { withContext(NonCancellable) { Engine.forget(src) } }
        if (picture == null && done !== src.bitmap) src.bitmap.recycle()
        val tmp = File.createTempFile("save", ".jpg", context.cacheDir)
        try {
            tmp.outputStream().buffered(1 shl 18).use { if (!done.compress(Bitmap.CompressFormat.JPEG, quality, it)) throw SaveFailed("Couldn't write the copy.") }
            copyExif(context, photo.uri, tmp, done.width, done.height)
            if (picture == null) done.recycle()
            ensureActive()
            withContext(NonCancellable) { publish(context, photo, tmp, recipe, suggested) }
        } finally { tmp.delete() }
    }

    /** [suggested]: the look was picked for the user, not by them, so it mustn't teach Best match. */
    private suspend fun publish(context: Context, photo: Photo, file: File, recipe: Recipe, suggested: Boolean): Saved = naming.withLock {
        val cr = context.contentResolver
        val images = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val taken = HashSet<String>()
        cr.query(images, arrayOf(MediaStore.Images.Media.DISPLAY_NAME), "${MediaStore.Images.Media.RELATIVE_PATH}=?", arrayOf(FOLDER), null)?.use { c -> while (c.moveToNext()) taken += c.getString(0).substringBeforeLast('.').lowercase() }
        val name = nextName(photo.originalBase, taken) + ".jpg"
        val row = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name); put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, FOLDER); put(MediaStore.Images.Media.DATE_TAKEN, photo.takenAt); put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = cr.insert(images, row) ?: throw SaveFailed("Couldn't add the copy to Pictures/Awo.")
        try {
            cr.openOutputStream(uri, "w")!!.use { o -> file.inputStream().use { it.copyTo(o, 1 shl 18) } }
            cr.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) { cr.delete(uri, null, null); throw SaveFailed("Not enough space. Free up some storage and try again.", e) }
        val id = uri.lastPathSegment!!.toLong()
        Store(context).put(Store.COPY, "$id", JSONObject().put("source", photo.id).put("sourceName", photo.name).put("name", name).put("recipe", recipe.toJson()).apply { if (suggested) put("suggested", true) })
        Saved(uri, id, name, photo.id)
    }

    /** Clears away files that were only half written when the app was stopped. */
    suspend fun sweep(context: Context) = withContext(Dispatchers.IO) {
        context.cacheDir.listFiles { f -> f.name.startsWith("save") && f.name.endsWith(".jpg") && System.currentTimeMillis() - f.lastModified() > 60_000 }?.forEach { it.delete() }
        val images = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val q = android.os.Bundle().apply {
            putString(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION, "${MediaStore.MediaColumns.OWNER_PACKAGE_NAME}=? AND ${MediaStore.MediaColumns.IS_PENDING}=1")
            putStringArray(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, arrayOf(context.packageName)); putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_ONLY)
        }
        runCatching { naming.withLock { context.contentResolver.query(images, arrayOf(MediaStore.MediaColumns._ID), q, null)?.use { c -> while (c.moveToNext()) context.contentResolver.delete(android.content.ContentUris.withAppendedId(images, c.getLong(0)), null, null) } } }
        Unit
    }

    /** Removes a copy the app made. Originals can't get here: only files in the app's own folder are its own. */
    suspend fun remove(context: Context, saved: Saved): Boolean = withContext(Dispatchers.IO) {
        val n = runCatching { context.contentResolver.delete(saved.uri, null, null) }.getOrDefault(0)
        if (n > 0) Store(context).delete(Store.COPY, "${saved.id}")
        n > 0
    }

    /**
     * Puts a copy the app made in the phone's trash, or takes it out ([on] false). An app may trash its own files
     * without asking; the phone empties the trash after 30 days. True when it worked.
     */
    suspend fun trash(context: Context, uri: Uri, on: Boolean): Boolean = withContext(Dispatchers.IO) {
        val match = android.os.Bundle().apply { putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE) }
        runCatching { context.contentResolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_TRASHED, if (on) 1 else 0) }, match) }.getOrDefault(0) > 0
    }

    fun record(context: Context, copyId: Long): CopyRecord? = Store(context).get(Store.COPY, "$copyId")?.let { d ->
        runCatching { CopyRecord(copyId, d.json.getLong("source"), d.json.optString("sourceName"), Recipe.fromJson(d.json.getJSONObject("recipe")), d.at) }.getOrNull()
    }

    private fun freeBytes() = StatFs(Environment.getDataDirectory().path).availableBytes

    /** Date, place, camera and lens go across; size and orientation describe the new file. */
    private fun copyExif(context: Context, from: Uri, to: File, w: Int, h: Int) {
        val cr = context.contentResolver
        val old = runCatching { cr.openInputStream(MediaStore.setRequireOriginal(from))?.use { ExifInterface(it) } }.getOrNull()
            ?: runCatching { cr.openInputStream(from)?.use { ExifInterface(it) } }.getOrNull()
        val new = ExifInterface(to)
        if (old != null) for (t in KEPT) old.getAttribute(t)?.let { new.setAttribute(t, it) }
        new.setAttribute(ExifInterface.TAG_SOFTWARE, "Awo")
        new.setAttribute(ExifInterface.TAG_ORIENTATION, "1")                    // the pixels are already upright
        for (t in listOf(ExifInterface.TAG_IMAGE_WIDTH, ExifInterface.TAG_PIXEL_X_DIMENSION)) new.setAttribute(t, "$w")
        for (t in listOf(ExifInterface.TAG_IMAGE_LENGTH, ExifInterface.TAG_PIXEL_Y_DIMENSION)) new.setAttribute(t, "$h")
        new.saveAttributes()
    }

    private val KEPT = run {
        listOf(
            ExifInterface.TAG_MAKE, ExifInterface.TAG_MODEL, ExifInterface.TAG_DATETIME, ExifInterface.TAG_DATETIME_ORIGINAL, ExifInterface.TAG_DATETIME_DIGITIZED,
            ExifInterface.TAG_OFFSET_TIME, ExifInterface.TAG_OFFSET_TIME_ORIGINAL, ExifInterface.TAG_OFFSET_TIME_DIGITIZED,
            ExifInterface.TAG_SUBSEC_TIME, ExifInterface.TAG_SUBSEC_TIME_ORIGINAL, ExifInterface.TAG_SUBSEC_TIME_DIGITIZED,
            ExifInterface.TAG_EXPOSURE_TIME, ExifInterface.TAG_F_NUMBER, ExifInterface.TAG_EXPOSURE_PROGRAM, ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY,
            ExifInterface.TAG_SENSITIVITY_TYPE, ExifInterface.TAG_SHUTTER_SPEED_VALUE, ExifInterface.TAG_APERTURE_VALUE, ExifInterface.TAG_BRIGHTNESS_VALUE,
            ExifInterface.TAG_EXPOSURE_BIAS_VALUE, ExifInterface.TAG_MAX_APERTURE_VALUE, ExifInterface.TAG_SUBJECT_DISTANCE, ExifInterface.TAG_METERING_MODE,
            ExifInterface.TAG_FLASH, ExifInterface.TAG_FOCAL_LENGTH, ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM, ExifInterface.TAG_EXPOSURE_MODE, ExifInterface.TAG_WHITE_BALANCE,
            ExifInterface.TAG_DIGITAL_ZOOM_RATIO, ExifInterface.TAG_SCENE_CAPTURE_TYPE, ExifInterface.TAG_LENS_MAKE, ExifInterface.TAG_LENS_MODEL, ExifInterface.TAG_LENS_SPECIFICATION,
            ExifInterface.TAG_ARTIST, ExifInterface.TAG_COPYRIGHT, ExifInterface.TAG_IMAGE_DESCRIPTION, ExifInterface.TAG_USER_COMMENT,
            ExifInterface.TAG_GPS_LATITUDE, ExifInterface.TAG_GPS_LATITUDE_REF, ExifInterface.TAG_GPS_LONGITUDE, ExifInterface.TAG_GPS_LONGITUDE_REF, ExifInterface.TAG_GPS_ALTITUDE,
            ExifInterface.TAG_GPS_ALTITUDE_REF, ExifInterface.TAG_GPS_TIMESTAMP, ExifInterface.TAG_GPS_DATESTAMP, ExifInterface.TAG_GPS_IMG_DIRECTION, ExifInterface.TAG_GPS_IMG_DIRECTION_REF,
            ExifInterface.TAG_GPS_PROCESSING_METHOD, ExifInterface.TAG_GPS_VERSION_ID,
        )
    }
}
