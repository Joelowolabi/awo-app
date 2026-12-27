package app.awo.data

import android.content.Context
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.net.Uri
import app.awo.edit.Borrow
import app.awo.edit.Health
import app.awo.edit.Look
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A look drafted from a picture from anywhere (Borrow): it is read here and not kept. */
object Borrowed {
    private const val EDGE = 512

    /** A draft look from the picture at [uri], measured against the user's [photos]. Null when it can't be opened. */
    suspend fun draft(context: Context, uri: Uri, photos: List<Photo>, name: String): Look? = withContext(Dispatchers.Default) {
        val b = runCatching {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { d, info, _ ->
                d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE; d.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
                val s = EDGE.toFloat() / maxOf(info.size.width, info.size.height)
                if (s < 1f) d.setTargetSize(maxOf(1, (info.size.width * s).toInt()), maxOf(1, (info.size.height * s).toInt()))
            }
        }.onFailure { if (it is CancellationException) throw it }.getOrNull() ?: return@withContext null
        val px = IntArray(b.width * b.height); b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
        val yours = Health.spread(photos.filter { !it.isRaw && !it.isAwoCopy }, 12).mapNotNull { Analyzer.of(context, it) }
        Borrow.look(Borrow.read(px, b.width), yours, name)
    }
}
