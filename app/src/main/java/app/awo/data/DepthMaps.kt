package app.awo.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Log
import androidx.exifinterface.media.ExifInterface
import app.awo.edit.DepthFile
import app.awo.edit.DepthMap
import app.awo.engine.Picture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.security.MessageDigest
import java.util.Collections
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.WeakHashMap
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlin.math.abs

/**
 * A photo's depth. First the map a Pixel camera keeps inside its photos,
 * read from the file itself. For a photo without one, the depth model works one out on the phone, once:
 * it is kept in the app's cache, so saving and the gallery don't wait for it again.
 */
object DepthMaps {
    /** Enough of the file to hold its EXIF and XMP, which list what the file carries. */
    private const val HEAD = 256 * 1024

    /** Pictures whose file has been looked at already, depth or not. */
    private val read: MutableSet<Picture> = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap()))
    /** ... and those the depth model has been asked about. */
    private val estimated: MutableSet<Picture> = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap()))

    /**
     * Puts the photo's depth map on [picture] and returns it: the camera's, or with [estimate] the model's when the
     * camera saved none. Each is looked for once per picture. Null when there is none, or the model can't run.
     */
    suspend fun attach(context: Context, uri: Uri, picture: Picture, estimate: Boolean = true): DepthMap? {
        picture.depth?.let { return it }
        if (picture !in read) load(context, uri, picture).also { read += picture }?.let { picture.depth = it; return it }
        if (!estimate) return null
        // One at a time, so a second screen asking for the same picture waits for its depth rather than drawing without it
        return working.withLock {
            picture.depth?.let { return@withLock it }
            if (picture in estimated) return@withLock null
            val d = cached(context, uri, picture) ?: worked(context, uri, picture)?.also { keep(context, uri, picture, it) }
            // Only once it has been tried to the end: a screen that went away half way leaves it to the next one
            currentCoroutineContext().ensureActive()
            estimated += picture; picture.depth = d; d
        }
    }
    private val working = Mutex()

    /** The model's depth for [p], from a copy big enough for the model when [p] is a small preview's picture. */
    private suspend fun worked(context: Context, uri: Uri, p: Picture): DepthMap? {
        if (maxOf(p.bitmap.width, p.bitmap.height) >= ENOUGH) return DepthModel.of(context, p.bitmap)
        val big = runCatching { decodePicture(context, uri, ENOUGH) }.getOrNull() ?: return DepthModel.of(context, p.bitmap)
        return try { DepthModel.of(context, big.bitmap) } finally { if (big.bitmap !== p.bitmap) big.bitmap.recycle() }
    }

    /** The model reads 896 pixels on the long side: a photo is given to it at least this big. */
    private const val ENOUGH = 1280

    /** True when [picture]'s depth would have to be worked out first, which takes a moment. */
    fun needsModel(picture: Picture) = picture.depth == null && picture in read && picture !in estimated

    // ---------------------------------------------------------------- the model's maps, kept

    /** At most this many maps are kept, the oldest going first. Each is about 100 KB. */
    private const val KEEP = 120

    /**
     * The cache file of [kind] for the photo at [uri]: the same for every size it is decoded at (the editor's, a save's,
     * a preview's), and named after what the file holds, not where it is. A photo opened with Àwọ̀ from another app is
     * copied in under a new name each time (data/Shared.kt), and it finds what was worked out for it before, from the
     * gallery or an earlier share. Once the file changes, so does the name.
     */
    internal fun cacheFile(context: Context, uri: Uri, p: Picture, kind: String): File {
        val held = runCatching {
            context.contentResolver.openFileDescriptor(uri, "r")?.let { fd -> ParcelFileDescriptor.AutoCloseInputStream(fd).use { contentKey(it.channel) } }
        }.getOrNull() ?: run {
            // Can't be read at will: where it is, its length and its date
            val stamp = runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE, MediaStore.MediaColumns.DATE_MODIFIED), null, null, null)?.use { c ->
                    if (!c.moveToFirst()) "" else (0 until c.columnCount).joinToString(",") { if (c.isNull(it)) "" else c.getString(it) }
                }
            }.getOrNull().orEmpty()
            "$uri|$stamp"
        }
        val key = "$held|${p.fullW}x${p.fullH}".hashCode().toUInt().toString(16)
        return File(File(context.cacheDir, kind), "$key.bin")
    }

    /** Keeps the newest [KEEP] files of a cache folder. */
    internal fun trim(dir: File?) { dir?.listFiles()?.sortedByDescending { it.lastModified() }?.drop(KEEP)?.forEach { it.delete() } }

    private suspend fun cached(context: Context, uri: Uri, p: Picture): DepthMap? = withContext(Dispatchers.IO) {
        runCatching {
            val f = cacheFile(context, uri, p, "depth"); if (!f.exists()) return@runCatching null
            DataInputStream(GZIPInputStream(f.inputStream().buffered())).use { s ->
                if (s.readInt() != MAGIC) return@runCatching null
                val w = s.readInt(); val h = s.readInt(); if (w <= 0 || h <= 0 || w * h > 4_000_000) return@runCatching null
                val near = ByteArray(w * h); s.readFully(near)
                f.setLastModified(System.currentTimeMillis())
                DepthMap(w, h, near, null, estimated = true)
            }
        }.getOrNull()
    }

    private suspend fun keep(context: Context, uri: Uri, p: Picture, d: DepthMap) = withContext(Dispatchers.IO) {
        runCatching {
            val f = cacheFile(context, uri, p, "depth"); f.parentFile?.mkdirs()
            val part = File(f.path + ".part")
            DataOutputStream(GZIPOutputStream(part.outputStream().buffered())).use { s -> s.writeInt(MAGIC); s.writeInt(d.w); s.writeInt(d.h); s.write(d.near) }
            part.renameTo(f)
            trim(f.parentFile)
        }.onFailure { Log.w("Awo", "depth cache", it) }
    }

    private const val MAGIC = 0x41574431          // "AWD1"

    /**
     * [picture]'s depth map, upright like the decoded picture, or null when the photo has none, it can't be read, or
     * it doesn't fit the photo. Reads the whole file only when the photo says it carries depth.
     */
    suspend fun load(context: Context, uri: Uri, picture: Picture): DepthMap? = withContext(Dispatchers.IO) {
        runCatching {
            val head = open(context, uri)?.use { it.readNBytes(HEAD) } ?: return@runCatching null
            if (DepthFile.items(head).none { it.semantic == "Depth" }) return@runCatching null
            val file = open(context, uri)?.use { it.readBytes() } ?: return@runCatching null
            val jpeg = DepthFile.item(file, "Depth") ?: return@runCatching null
            val b = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }) ?: return@runCatching null
            val w = b.width; val h = b.height; val px = IntArray(w * h); b.getPixels(px, 0, w, 0, 0, w, h); b.recycle()
            val stored = ByteArray(w * h) { (px[it] shr 16 and 255).toByte() }
            // EXIF that can't be read means upright: the depth is still the photo's
            val turn = runCatching { ExifInterface(ByteArrayInputStream(head)).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
            val map = DepthMap.fromCamera(w, h, stored, null, turn)
            // A map that doesn't have the photo's shape belongs to something else (a crop made by another app)
            val photo = picture.bitmap.width.toFloat() / picture.bitmap.height; val depth = map.w.toFloat() / map.h
            map.takeIf { abs(depth - photo) / photo < .03f }
        }.getOrNull()
    }

    /** The original file where the permission allows, since edited copies made by other apps may drop the depth. */
    private fun open(context: Context, uri: Uri): InputStream? =
        runCatching { context.contentResolver.openInputStream(MediaStore.setRequireOriginal(uri)) }.getOrNull()
            ?: runCatching { context.contentResolver.openInputStream(uri) }.getOrNull()
}

/**
 * What a photo file holds, in 40 hex digits: its length, its first and its last 64 KB (the camera's details, the start
 * and the end of the picture), read in a few milliseconds. The same photo anywhere gives the same answer.
 */
internal fun contentKey(ch: FileChannel, sample: Int = 1 shl 16): String {
    val size = ch.size(); val md = MessageDigest.getInstance("SHA-1"); val buf = ByteBuffer.allocate(sample)
    fun take(from: Long) {
        buf.clear(); var at = from
        while (buf.hasRemaining()) { val n = ch.read(buf, at); if (n <= 0) break; at += n }
        buf.flip(); md.update(buf)
    }
    md.update(size.toString().toByteArray())
    take(0)
    if (size > sample) take(maxOf(sample.toLong(), size - sample))
    return md.digest().joinToString("") { "%02x".format(it) }
}
