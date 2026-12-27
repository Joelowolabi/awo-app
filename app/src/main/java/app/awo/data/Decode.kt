package app.awo.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.net.Uri
import app.awo.engine.Picture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max

private val SRGB = ColorSpace.get(ColorSpace.Named.SRGB)
private val P3 = ColorSpace.get(ColorSpace.Named.DISPLAY_P3)

/**
 * Opens a photo for the engine, upright, at most [maxEdge] on its long side (0 = full size). sRGB photos
 * stay sRGB; anything wider becomes Display P3, so no colour the phone can show is lost.
 * Throws when the photo can't be read, so callers can say why.
 */
suspend fun decodePicture(context: Context, uri: Uri, maxEdge: Int = 0): Picture = withContext(Dispatchers.IO) {
    var w = 0; var h = 0
    val b = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { d, info, _ ->
        w = info.size.width; h = info.size.height
        d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        d.isMutableRequired = false
        d.memorySizePolicy = ImageDecoder.MEMORY_POLICY_DEFAULT
        d.setTargetColorSpace(if (info.colorSpace.let { it == null || it == SRGB || !it.isWideGamut }) SRGB else P3)
        val k = maxEdge.toFloat() / max(w, h)
        if (maxEdge > 0 && k < 1f) d.setTargetSize(max(1, Math.round(w * k)), max(1, Math.round(h * k)))
    }
    // Standard dynamic range only: the copy is rebuilt from the photo without its HDR gain map.
    Picture(if (b.config == Bitmap.Config.ARGB_8888) b else b.copy(Bitmap.Config.ARGB_8888, false), w, h)
}
