package app.awo.data

import android.content.Context
import android.provider.MediaStore
import android.util.LruCache
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.roundToInt

/** Camera data read from the file. Anything missing is null, and simply isn't shown. */
data class PhotoInfo(
    val camera: String? = null, val shutter: String? = null, val aperture: String? = null, val iso: Int? = null,
    val focal: String? = null, val location: Pair<Double, Double>? = null,
)

private val cache = LruCache<Long, PhotoInfo>(200)

suspend fun readInfo(context: Context, photo: Photo): PhotoInfo = cache.get(photo.id) ?: withContext(Dispatchers.IO) {
    // The original carries the location; asking for it needs the media-location permission.
    val exif = runCatching { context.contentResolver.openInputStream(MediaStore.setRequireOriginal(photo.uri))?.use { ExifInterface(it) } }.getOrNull()
        ?: runCatching { context.contentResolver.openInputStream(photo.uri)?.use { ExifInterface(it) } }.getOrNull()
        ?: return@withContext PhotoInfo()
    val make = exif.getAttribute(ExifInterface.TAG_MAKE).orEmpty()
    val model = exif.getAttribute(ExifInterface.TAG_MODEL).orEmpty()
    fun num(tag: String) = exif.getAttributeDouble(tag, 0.0).takeIf { it > 0 && it.isFinite() }
    val mm = exif.getAttributeInt(ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM, 0).takeIf { it > 0 } ?: num(ExifInterface.TAG_FOCAL_LENGTH)?.roundToInt()
    PhotoInfo(
        camera = (if (model.startsWith(make, ignoreCase = true)) model else "$make $model").trim().ifEmpty { null },
        shutter = num(ExifInterface.TAG_EXPOSURE_TIME)?.let { shutterText(it) },
        aperture = num(ExifInterface.TAG_F_NUMBER)?.let { "f/" + trim1(it) },
        iso = exif.getAttributeInt(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, 0).takeIf { it > 0 },
        focal = mm?.let { "${it}mm" },
        location = exif.latLong?.let { it[0] to it[1] },
    ).also { cache.put(photo.id, it) }
}

internal fun shutterText(s: Double): String = if (s >= .5) trim1(s) + "s" else "1/${(1 / s).roundToInt()}"
internal fun trim1(v: Double): String = String.format(Locale.US, "%.1f", v).removeSuffix(".0")
