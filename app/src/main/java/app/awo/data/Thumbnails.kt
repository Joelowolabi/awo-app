package app.awo.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.LruCache
import android.util.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.withContext

/**
 * Grid thumbnails come from the system's own thumbnail cache (fast), held in memory so scrolling
 * back never shows a blank tile. Viewer images are decoded to fit the screen, larger for zoom.
 */
@OptIn(ExperimentalCoroutinesApi::class)
object Thumbnails {
    private val io = Dispatchers.IO.limitedParallelism(6)

    /** About 1/6 of the app's memory, counted in kilobytes. */
    private val cache = object : LruCache<String, ImageBitmap>((Runtime.getRuntime().maxMemory() / 1024 / 6).toInt()) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4 / 1024
    }

    fun bytes(): Long = cache.size() * 1024L
    fun clear() = cache.evictAll()

    fun cached(uri: Uri, px: Int): ImageBitmap? = cache.get("$uri@$px")

    suspend fun thumbnail(context: Context, uri: Uri, px: Int): ImageBitmap? {
        val key = "$uri@$px"
        cache.get(key)?.let { return it }
        return withContext(io) {
            runCatching {
                context.contentResolver.loadThumbnail(uri, Size(px, px), null).asImageBitmap()
            }.getOrNull()?.also { cache.put(key, it) }
        }
    }

    /** Decodes a photo so its longest edge is at most [maxEdge] pixels. Null if it cannot be opened. */
    suspend fun full(context: Context, uri: Uri, maxEdge: Int): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            val source = ImageDecoder.createSource(context.contentResolver, uri)
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                val w = info.size.width; val h = info.size.height
                val scale = maxEdge.toFloat() / maxOf(w, h)
                if (scale < 1f) decoder.setTargetSize((w * scale).toInt().coerceAtLeast(1), (h * scale).toInt().coerceAtLeast(1))
            }
        }.getOrNull()
    }
}
