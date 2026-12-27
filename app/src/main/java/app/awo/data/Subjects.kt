package app.awo.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import android.util.Log
import app.awo.edit.Subject
import app.awo.edit.SubjectBuilder
import app.awo.engine.Picture
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.tensorflow.lite.Interpreter
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Collections
import java.util.WeakHashMap
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlin.coroutines.resume
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Finds the people in a photo, whole (edit/Subject.kt). ML Kit finds the
 * faces; MediaPipe's selfie multiclass segmenter, inside the app (tools/models.py), then marks hair, skin and clothes in
 * a square around each, where a whole body below that face would be. It runs only around faces, because on a photo
 * with no one in it the segmenter still finds "clothes" (in a box of strawberries, for one). Nothing leaves the phone.
 */
object Subjects {
    private const val ASSET = "models/selfie_multiclass_256x256.tflite"
    /** At most this many people, the largest faces first. */
    private const val MOST = 4

    // Accurate, and small faces too: a person seen whole has a head about 5 % of the photo's width
    private val faces by lazy { FaceDetection.getClient(FaceDetectorOptions.Builder().setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE).setMinFaceSize(.03f).build()) }

    private val lock = Mutex()
    private var model: Interpreter? = null
    private val inBuf: ByteBuffer by lazy { ByteBuffer.allocateDirect(4 * Subject.SIZE * Subject.SIZE * 3).order(ByteOrder.nativeOrder()) }
    private val outBuf: ByteBuffer by lazy { ByteBuffer.allocateDirect(4 * Subject.SIZE * Subject.SIZE * Subject.CLASSES).order(ByteOrder.nativeOrder()) }
    @Volatile private var broken = false

    /** Pictures already looked at, people or not. */
    private val looked: MutableSet<Picture> = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap()))

    /**
     * Puts the people of the photo at [uri] on [p], looking once per picture and once per photo: what was found is kept
     * in the app's cache, so a preview and a save find the same people as the editor did. Returns them, or null when
     * there is no one or it can't tell.
     */
    suspend fun attach(context: Context, uri: Uri, p: Picture): Subject? {
        p.subject?.let { return it }
        if (p in looked || broken) return null
        return withContext(Models.thread) {
            lock.withLock {
                p.subject?.let { return@withLock it }
                if (p in looked) return@withLock null
                val t0 = System.nanoTime()
                val file = DepthMaps.cacheFile(context, uri, p, "people")
                val kept = read(file)
                val s = if (kept != null) kept.getOrNull() else try {
                    found(context, uri, p).also { write(file, it) }
                } catch (e: CancellationException) { throw e } catch (e: Throwable) {
                    Log.w("Awo", "people", e); if (model == null) broken = true; null
                }
                looked += p; p.subject = s
                Log.i("Awo", "people: ${if (s == null) "none" else "found"}${if (kept != null) ", kept" else ""} in ${(System.nanoTime() - t0) / 1_000_000} ms")
                idle()
                s
            }
        }
    }

    /** The people in [p], looked for on a copy at least [ENOUGH] long when [p] is a small preview's picture. */
    private suspend fun found(context: Context, uri: Uri, p: Picture): Subject? {
        if (maxOf(p.bitmap.width, p.bitmap.height) >= ENOUGH) return find(context, p.bitmap)
        val big = runCatching { decodePicture(context, uri, ENOUGH) }.getOrNull() ?: return find(context, p.bitmap)
        return try { find(context, big.bitmap) } finally { if (big.bitmap !== p.bitmap) big.bitmap.recycle() }
    }

    /** Faces are looked for, and the squares cut, on a copy this long. */
    internal const val ENOUGH = 1280

    // ---------------------------------------------------------------- kept

    private const val MAGIC = 0x41575031          // "AWP1"

    /** What the cache holds for [f]: a result (null inside for nobody), or null when nothing is kept. */
    private suspend fun read(f: File): Result<Subject?>? = withContext(Dispatchers.IO) {
        if (!f.exists()) return@withContext null
        runCatching {
            DataInputStream(GZIPInputStream(f.inputStream().buffered())).use { s ->
                check(s.readInt() == MAGIC)
                val w = s.readInt(); val h = s.readInt()
                if (w == 0 && h == 0) return@use null
                check(w in 1..Subject.GRID && h in 1..Subject.GRID)
                fun plane() = ByteArray(w * h).also { s.readFully(it) }
                Subject(w, h, plane(), plane(), plane(), plane())
            }
        }.also { f.setLastModified(System.currentTimeMillis()) }.takeIf { it.isSuccess }
    }

    private suspend fun write(f: File, s: Subject?) = withContext(Dispatchers.IO) {
        runCatching {
            f.parentFile?.mkdirs(); val part = File(f.path + ".part")
            DataOutputStream(GZIPOutputStream(part.outputStream().buffered())).use { o ->
                o.writeInt(MAGIC); o.writeInt(s?.w ?: 0); o.writeInt(s?.h ?: 0)
                if (s != null) for (plane in listOf(s.person, s.skin, s.hair, s.face)) o.write(plane)
            }
            part.renameTo(f); DepthMaps.trim(f.parentFile)
        }.onFailure { Log.w("Awo", "people cache", it) }
    }

    // ---------------------------------------------------------------- the model, let go when not in use

    private val later = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var closer: Job? = null

    /** Lets the segmenter go once nothing has asked for a while. Called holding the lock. */
    private fun idle() {
        closer?.cancel()
        closer = later.launch { delay(IDLE_MS); withContext(Models.thread) { lock.withLock { model?.close(); model = null } } }
    }

    /** Lets it go at once, for another model that needs the room. */
    suspend fun rest() = withContext(Models.thread) { lock.withLock { model?.close(); model = null } }

    private const val IDLE_MS = 30_000L

    private suspend fun find(context: Context, photo: Bitmap): Subject? {
        // Faces on a copy at most 1280 long, which is also what the squares are cut from
        val k = min(1f, 1280f / max(photo.width, photo.height))
        val s = if (k < 1f) Bitmap.createScaledBitmap(photo, max(16, (photo.width * k).toInt()), max(16, (photo.height * k).toInt()), true) else photo
        try {
            val found = suspendCancellableCoroutine<List<Face>> { c ->
                faces.process(InputImage.fromBitmap(s, 0)).addOnCompleteListener { t -> c.resume(if (t.isSuccessful) t.result.orEmpty() else emptyList()) }
            }
            if (found.isEmpty()) return null
            // On the processor: a small model, run once per face, where the graphics chip's start-up would cost more than it saves
            val m = model ?: Models.open(context, ASSET).also { model = it }
            val b = SubjectBuilder(s.width, s.height)
            val n = Subject.SIZE; val square = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888); val canvas = Canvas(square)
            val paint = Paint(Paint.FILTER_BITMAP_FLAG); val px = IntArray(n * n); val input = FloatArray(n * n * 3)
            for (f in found.sortedByDescending { it.boundingBox.width() }.take(MOST)) {
                val box = f.boundingBox
                val crop = Subject.cropFor(floatArrayOf(box.left.toFloat(), box.top.toFloat(), box.right.toFloat(), box.bottom.toFloat()), s.width, s.height)
                // The square, with what lies past the photo's edges black
                canvas.drawColor(Color.BLACK)
                val src = Rect(max(0, crop[0]), max(0, crop[1]), min(s.width, crop[0] + crop[2]), min(s.height, crop[1] + crop[2]))
                if (src.isEmpty) continue
                val q = n / crop[2].toFloat()
                val dst = Rect(((src.left - crop[0]) * q).roundToInt(), ((src.top - crop[1]) * q).roundToInt(), ((src.right - crop[0]) * q).roundToInt(), ((src.bottom - crop[1]) * q).roundToInt())
                val from = shrunk(s, src, dst.width())
                canvas.drawBitmap(from.first, from.second, dst, paint)
                if (from.first !== s) from.first.recycle()
                square.getPixels(px, 0, n, 0, 0, n, n)
                // −1 to 1, red, green, blue: what the segmenter reads best
                for (i in 0 until n * n) { val c = px[i]; input[i * 3] = (c shr 16 and 255) / 127.5f - 1f; input[i * 3 + 1] = (c shr 8 and 255) / 127.5f - 1f; input[i * 3 + 2] = (c and 255) / 127.5f - 1f }
                inBuf.rewind(); inBuf.asFloatBuffer().put(input); outBuf.rewind()
                m.run(inBuf, outBuf)
                val scores = FloatArray(n * n * Subject.CLASSES); outBuf.rewind(); outBuf.asFloatBuffer().get(scores)
                b.add(scores, crop)
            }
            square.recycle()
            return b.build().takeIf { !it.isEmpty }
        } finally { if (s !== photo) s.recycle() }
    }

    /** How surely each spot of [px], a square [Subject.SIZE] each way, is hair, skin or clothes, 0–1. On the models' thread. */
    internal fun people(context: Context, px: IntArray): FloatArray {
        val m = model ?: Models.open(context, ASSET).also { model = it }
        val n = px.size; val input = FloatArray(n * 3)
        for (i in 0 until n) { val c = px[i]; input[i * 3] = (c shr 16 and 255) / 127.5f - 1f; input[i * 3 + 1] = (c shr 8 and 255) / 127.5f - 1f; input[i * 3 + 2] = (c and 255) / 127.5f - 1f }
        inBuf.rewind(); inBuf.asFloatBuffer().put(input); outBuf.rewind(); m.run(inBuf, outBuf); idle()
        val s = FloatArray(n * Subject.CLASSES); outBuf.rewind(); outBuf.asFloatBuffer().get(s)
        return FloatArray(n) { i ->
            var top = -1e9f; for (k in 0 until Subject.CLASSES) top = max(top, s[i * Subject.CLASSES + k])
            var all = 0f; var person = 0f; for (k in 0 until Subject.CLASSES) { val e = kotlin.math.exp(s[i * Subject.CLASSES + k] - top); all += e; if (k in 1..4) person += e }
            person / all
        }
    }

    /**
     * The part [src] of [b], halved as often as it can be while staying at least twice [w] wide, so the last step down
     * to the square doesn't alias. Returns the bitmap to draw from and the part of it to draw.
     */
    internal fun shrunk(b: Bitmap, src: Rect, w: Int): Pair<Bitmap, Rect> {
        var halvings = 0; var sw = src.width()
        while (sw / 2 >= w * 2 && halvings < 4) { sw /= 2; halvings++ }
        if (halvings == 0) return b to src
        var cur = Bitmap.createBitmap(b, src.left, src.top, src.width(), src.height())
        repeat(halvings) {
            val next = Bitmap.createScaledBitmap(cur, max(1, cur.width / 2), max(1, cur.height / 2), true)
            if (cur !== b && cur !== next) cur.recycle(); cur = next
        }
        return cur to Rect(0, 0, cur.width, cur.height)
    }
}
