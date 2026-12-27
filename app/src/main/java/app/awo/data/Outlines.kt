package app.awo.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import android.util.Log
import app.awo.edit.Edge
import app.awo.edit.Eyes
import app.awo.edit.Cells
import app.awo.edit.Finder
import app.awo.edit.Outline
import app.awo.edit.Pick
import app.awo.edit.Recipe
import app.awo.edit.Spot
import app.awo.edit.Subject
import app.awo.edit.Window
import app.awo.engine.Picture
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.tensorflow.lite.Interpreter
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The subject portrait blur keeps sharp, whatever it is: a person, an animal, a cup, a tent (edit/Finder.kt says how it is
 * found). Two models inside the app look for it (tools/models.py): U²-Net sees what stands out in a photo, and Google's
 * MagicTouch what the thing under a finger is. A third, MODNet, draws a person's edge, hair and all (edit/Edge.kt). Nothing leaves the phone. What was found is kept in the app's cache, so a
 * preview, a batch and a save keep the same subject as the editor showed.
 */
object Outlines {
    private const val STANDS_OUT = "models/u2net_fp16.tflite"
    private const val UNDER = "models/magic_touch.tflite"
    private const val HAIR = "models/modnet.tflite"

    private val lock = Mutex()
    private var standsOut: Interpreter? = null
    private var under: Interpreter? = null
    private var hair: Interpreter? = null

    /**
     * A head start on the photo at [uri], for a photo likely to be blurred: its depth and the subject the app finds by
     * itself, worked out before anyone asks. What is found is kept, and whoever asks meanwhile waits for this one.
     */
    suspend fun ahead(context: Context, uri: Uri, p: Picture) {
        if (context.getSystemService(android.os.PowerManager::class.java).isPowerSaveMode) return
        DepthMaps.attach(context, uri, p); attach(context, uri, p, Pick())
    }

    /** All that [r] needs to know of the photo at [uri] before it can be drawn on [p]: its depth for the blur, and its subject. */
    suspend fun ready(context: Context, uri: Uri, p: Picture, r: Recipe) {
        if (!r.portrait.isOff) DepthMaps.attach(context, uri, p)
        if (r.cuts) attach(context, uri, p, r.portrait.pick)
    }

    /**
     * Finds the subject [pick] means in the photo at [uri] and puts it on [p], with the people in it (Subjects). Null when
     * there is none there: then the depth alone decides what stays sharp.
     */
    suspend fun attach(context: Context, uri: Uri, p: Picture, pick: Pick): Outline? {
        p.outlines[pick]?.let { return it }
        if (pick in p.missed) return null
        val people = Subjects.attach(context, uri, p)
        // A tap on the subject the app found means all of that subject, so that one comes first
        val known = if (pick.at != null) attach(context, uri, p, Pick()) else null
        return lock.withLock {
            p.outlines[pick]?.let { return@withLock it }
            val t0 = System.nanoTime()
            val file = DepthMaps.cacheFile(context, uri, p, "subjects").let { File(it.parentFile, "${it.nameWithoutExtension}-${pick.hashCode().toUInt().toString(16)}.bin") }
            val kept = read(file)
            val o = if (kept != null) kept.getOrNull() else try {
                if (Models.tight(context)) { DepthModel.rest(); Subjects.rest() }
                withContext(Models.thread) { find(context, uri, p, pick, people, known) }.also { write(file, it) }
            } catch (e: CancellationException) { throw e } catch (e: Throwable) { Log.w("Awo", "subject", e); null } finally { idle() }
            if (o != null) p.outlines[pick] = o else p.missed += pick
            Log.i("Awo", "subject: ${if (o == null) "none" else "%.1f %%".format(o.inside.count { it } * 100f / o.inside.size)}${if (kept != null) ", kept" else ""} in ${(System.nanoTime() - t0) / 1_000_000} ms")
            o
        }
    }

    private suspend fun find(context: Context, uri: Uri, p: Picture, pick: Pick, people: Subject?, known: Outline?): Outline? {
        val small = max(p.bitmap.width, p.bitmap.height) < Subjects.ENOUGH && max(p.fullW, p.fullH) > max(p.bitmap.width, p.bitmap.height)
        val big = if (small) runCatching { decodePicture(context, uri, Subjects.ENOUGH) }.getOrNull() else null
        val from = big?.bitmap ?: p.bitmap
        val k = min(1f, 1600f / max(from.width, from.height))
        val photo = if (k < 1f) Bitmap.createScaledBitmap(from, max(16, (from.width * k).toInt()), max(16, (from.height * k).toInt()), true) else from
        try {
            val g = Subject.GRID.toFloat() / max(photo.width, photo.height); val w = max(1, (photo.width * g).roundToInt()); val h = max(1, (photo.height * g).roundToInt())
            fun onGrid(a: ByteArray, aw: Int, ah: Int) = FloatArray(w * h) { i -> (a[(((i / w) + .5f) / h * ah).toInt().coerceIn(0, ah - 1) * aw + (((i % w) + .5f) / w * aw).toInt().coerceIn(0, aw - 1)].toInt() and 255) / 255f }
            val f = Finder(w, h, Seeing(context, photo, w, h), people?.let { onGrid(it.person, it.w, it.h) }, if (pick.loop == null) null else colours(photo, w, h))
            val at = pick.at; val loop = pick.loop
            val m = when { loop != null -> f.circled(loop); at != null -> f.tap(at, known?.let { onGrid(it.cover, it.w, it.h) }); else -> f.auto() } ?: return null
            val o = Outline(w, h, ByteArray(w * h) { (m[it].coerceIn(0f, 1f) * 255).roundToInt().toByte() }).takeIf { o -> o.inside.any { it } } ?: return null
            val t0 = System.nanoTime()
            val e = try { edge(context, photo, o, people) } catch (e: Exception) { Log.w("Awo", "edge", e); null }
            Log.i("Awo", "edge: ${if (e == null) "none" else "drawn"} in ${(System.nanoTime() - t0) / 1_000_000} ms")
            return Outline(w, h, o.cover, e)
        } finally { if (photo !== from) photo.recycle(); if (big != null && big.bitmap !== p.bitmap) big.bitmap.recycle() }
    }

    /** The edge of [o] when it is a person: looked at whole, then closer at each head, where the hair is. */
    private fun edge(context: Context, photo: Bitmap, o: Outline, people: Subject?): Edge? {
        val k = Edge.GRID.toFloat() / max(photo.width, photo.height); val w = max(1, (photo.width * k).roundToInt()); val h = max(1, (photo.height * k).roundToInt())
        val see = Seeing(context, photo, w, h)
        val on = BooleanArray(w * h) { i -> o.has(Spot((i % w + .5f) / w, (i / w + .5f) / h)) }
        var l = w; var t = h; var r = 0; var b = 0
        for (i in on.indices) if (on[i]) { val x = i % w; val y = i / w; l = min(l, x); r = max(r, x + 1); t = min(t, y); b = max(b, y + 1) }
        fun window(l: Float, t: Float, r: Float, b: Float) = Window(max(0, l.toInt()), max(0, t.toInt()), min(w, r.roundToInt()), min(h, b.roundToInt()))
        // With room around them: in a tight crop the model misses the head, or everyone
        val room = .2f * max(r - l, b - t) + 8; val all = window(l - room, t - room, r + room, b + room)
        // Is it a person? The model is made for them. It often sees an animal too, and where it doesn't it isn't believed; but
        // it is asked about the whole animal only, and a paw or a leaf beside it is no loose hair
        val p = see.person(all); var mine = 0; var human = 0
        for (i in p.indices) if (on[(all.t + i / all.w) * w + all.l + i % all.w]) { mine++; if (p[i] > .5f) human++ }
        if (human < .5f * mine) return Edge.of(w, h, on, light(photo, w, h), listOf(Edge.Look(all, see.hair(all))))
        // A head with its hair, from the faces found; someone turned away has theirs at the top
        val heads = ArrayList<Window>()
        if (people != null) {
            val (lab, size) = Cells.pieces(BooleanArray(people.face.size) { (people.face[it].toInt() and 255) > 127 }, people.w, people.h); val f = w / people.w.toFloat()
            for (s in size.indices.sortedByDescending { size[it] }.take(3)) {
                if (size[s] < 12) continue
                var a = people.w; var c = people.h; var d = 0; var e = 0
                for (i in lab.indices) if (lab[i] == s) { val x = i % people.w; val y = i / people.w; a = min(a, x); d = max(d, x + 1); c = min(c, y); e = max(e, y + 1) }
                val g = max(d - a, e - c) * f; val x = (a + d) / 2f * f; val y = (c + e) / 2f * f
                if (o.has(Spot((x / w).coerceIn(0f, 1f), (y / h).coerceIn(0f, 1f)))) heads += window(x - 1.6f * g, y - 1.5f * g, x + 1.6f * g, y + 1.7f * g)
            }
        }
        // Loose strands are looked for there too, but only as far down as hair hangs: a line at the hip is none
        val strands = heads.ifEmpty { listOf(window(l - room, t - room, r + room, Edge.hairline(on, w, t, b))) }.toList()
        if (heads.isEmpty()) heads += window(l - room, t - 1.6f * room, r + room, t + max(.5f * (b - t), min(.6f * (b - t), (r - l).toFloat())))
        val looks = ArrayList<Edge.Look>(); looks += Edge.Look(all, see.hair(all))
        for (q in heads) if (q.w >= 32 && q.h >= 32 && q.w * q.h < .7f * all.w * all.h) looks += Edge.Look(q, see.hair(q))
        return Edge.of(w, h, on, light(photo, w, h), looks, strands)
    }

    private fun light(photo: Bitmap, w: Int, h: Int): FloatArray { val c = colours(photo, w, h); return FloatArray(w * h) { val v = c[it]; ((v shr 16 and 255) + (v shr 8 and 255) + (v and 255)) / 765f } }

    /** The photo, one colour for each cell of the grid. */
    private fun colours(photo: Bitmap, w: Int, h: Int): IntArray {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val from = Subjects.shrunk(photo, Rect(0, 0, photo.width, photo.height), max(w, h))
        Canvas(b).drawBitmap(from.first, from.second, Rect(0, 0, w, h), Paint(Paint.FILTER_BITMAP_FLAG)); if (from.first !== photo) from.first.recycle()
        return IntArray(w * h).also { b.getPixels(it, 0, w, 0, 0, w, h); b.recycle() }
    }

    /** The models, looking at [photo] through a grid of [gw] × [gh] cells. */
    private class Seeing(val context: Context, val photo: Bitmap, val gw: Int, val gh: Int) : Eyes {
        private fun square(p: Window, n: Int): IntArray {
            val src = Rect(floor(p.l / gw.toFloat() * photo.width).toInt(), floor(p.t / gh.toFloat() * photo.height).toInt(), min(photo.width, (p.r / gw.toFloat() * photo.width).roundToInt()), min(photo.height, (p.b / gh.toFloat() * photo.height).roundToInt()))
            if (src.isEmpty) src.set(0, 0, photo.width, photo.height)
            val b = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888); val from = Subjects.shrunk(photo, src, n)
            Canvas(b).drawBitmap(from.first, from.second, Rect(0, 0, n, n), Paint(Paint.FILTER_BITMAP_FLAG))
            if (from.first !== photo) from.first.recycle()
            return IntArray(n * n).also { b.getPixels(it, 0, n, 0, 0, n, n); b.recycle() }
        }

        /** A model's square answer, [n] each way, as the cells of [p]. */
        private fun cells(out: ByteBuffer, n: Int, p: Window): FloatArray {
            val a = FloatArray(n * n); out.rewind(); out.asFloatBuffer().get(a)
            return cells(a, n, n, p)
        }

        private fun cells(a: FloatArray, n: Int, m: Int, p: Window): FloatArray =
            FloatArray(p.w * p.h) { i ->
                val x = ((i % p.w + .5f) / p.w * n - .5f).coerceIn(0f, n - 1f); val y = ((i / p.w + .5f) / p.h * m - .5f).coerceIn(0f, m - 1f)
                val x0 = x.toInt(); val y0 = y.toInt(); val x1 = min(n - 1, x0 + 1); val y1 = min(m - 1, y0 + 1); val fx = x - x0; val fy = y - y0
                (a[y0 * n + x0] * (1 - fx) + a[y0 * n + x1] * fx) * (1 - fy) + (a[y1 * n + x0] * (1 - fx) + a[y1 * n + x1] * fx) * fy
            }

        override fun person(part: Window): FloatArray = cells(Subjects.people(context, square(part, Subject.SIZE)), Subject.SIZE, Subject.SIZE, part)

        override fun standsOut(part: Window): FloatArray {
            val m = Outlines.standsOut ?: Models.open(context, STANDS_OUT).also { Outlines.standsOut = it }
            val n = 320; val px = square(part, n); val a = FloatArray(3 * n * n)
            // As it was trained: brightest value to 1, then the usual means and spreads, a plane for each colour
            var top = 1; for (c in px) top = max(top, max(c shr 16 and 255, max(c shr 8 and 255, c and 255)))
            for (i in px.indices) { val c = px[i]; a[i] = ((c shr 16 and 255) / top.toFloat() - .485f) / .229f; a[n * n + i] = ((c shr 8 and 255) / top.toFloat() - .456f) / .224f; a[2 * n * n + i] = ((c and 255) / top.toFloat() - .406f) / .225f }
            val out = buffer(n * n); m.run(buffer(a.size).also { it.asFloatBuffer().put(a) }, out)
            return cells(out, n, part)
        }

        override fun under(part: Window, x: Float, y: Float): FloatArray {
            val m = Outlines.under ?: Models.open(context, UNDER).also { Outlines.under = it }
            val n = 512; val px = square(part, n); val a = FloatArray(4 * n * n); val cx = (x * n).toInt(); val cy = (y * n).toInt()
            // Red, green, blue, and the finger: a dot
            for (i in px.indices) {
                val c = px[i]; a[i * 4] = (c shr 16 and 255) / 255f; a[i * 4 + 1] = (c shr 8 and 255) / 255f; a[i * 4 + 2] = (c and 255) / 255f
                val dx = i % n - cx; val dy = i / n - cy; if (dx * dx + dy * dy <= DOT * DOT) a[i * 4 + 3] = 1f
            }
            val out = buffer(n * n); m.run(buffer(a.size).also { it.asFloatBuffer().put(a) }, out)
            return cells(out, n, part)
        }

        /** How much of each cell of [part] is a person, softly in the hair: MODNet, on the part fitted into its square, grey around it. */
        fun hair(part: Window): FloatArray {
            val m = Outlines.hair ?: Models.open(context, HAIR).also { Outlines.hair = it }
            val n = 512; val k = n / max(part.w, part.h).toFloat(); val tw = max(1, (part.w * k).roundToInt()); val th = max(1, (part.h * k).roundToInt()); val l = (n - tw) / 2; val t = (n - th) / 2
            val src = Rect((part.l / gw.toFloat() * photo.width).roundToInt(), (part.t / gh.toFloat() * photo.height).roundToInt(), min(photo.width, (part.r / gw.toFloat() * photo.width).roundToInt()), min(photo.height, (part.b / gh.toFloat() * photo.height).roundToInt()))
            val b = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888); val from = Subjects.shrunk(photo, src, tw)
            Canvas(b).apply { drawColor(GREY); drawBitmap(from.first, from.second, Rect(l, t, l + tw, t + th), Paint(Paint.FILTER_BITMAP_FLAG)) }
            if (from.first !== photo) from.first.recycle()
            val px = IntArray(n * n).also { b.getPixels(it, 0, n, 0, 0, n, n); b.recycle() }; val a = FloatArray(3 * n * n)
            for (i in px.indices) { val c = px[i]; a[i] = (c shr 16 and 255) / 127.5f - 1; a[n * n + i] = (c shr 8 and 255) / 127.5f - 1; a[2 * n * n + i] = (c and 255) / 127.5f - 1 }
            val out = buffer(n * n); m.run(buffer(a.size).also { it.asFloatBuffer().put(a) }, out)
            val o = FloatArray(n * n); out.rewind(); out.asFloatBuffer().get(o)
            return cells(FloatArray(tw * th) { o[(t + it / tw) * n + l + it % tw] }, tw, th, part)
        }

        private fun buffer(floats: Int) = ByteBuffer.allocateDirect(4 * floats).order(ByteOrder.nativeOrder())
    }

    private const val DOT = 3
    private const val GREY = 0xFF808080.toInt()


    // ---------------------------------------------------------------- kept, and let go

    private const val MAGIC = 0x41574f35          // "AWO5"

    /** What the cache holds for [f]: a result (null inside for no subject), or null when nothing is kept. */
    private suspend fun read(f: File): Result<Outline?>? = withContext(Dispatchers.IO) {
        if (!f.exists()) return@withContext null
        runCatching {
            DataInputStream(GZIPInputStream(f.inputStream().buffered())).use { s ->
                check(s.readInt() == MAGIC); val w = s.readInt(); val h = s.readInt()
                if (w == 0) return@use null
                check(w in 1..Subject.GRID && h in 1..Subject.GRID); val c = ByteArray(w * h).also { s.readFully(it) }; val ew = s.readInt(); val eh = s.readInt()
                check(ew in 0..Edge.GRID && eh in 0..Edge.GRID)
                fun plane() = ByteArray(ew * eh).also { s.readFully(it) }
                Outline(w, h, c, if (ew == 0) null else Edge(ew, eh, plane(), plane(), plane()))
            }
        }.also { f.setLastModified(System.currentTimeMillis()) }.takeIf { it.isSuccess }
    }

    private suspend fun write(f: File, o: Outline?) = withContext(Dispatchers.IO) {
        runCatching {
            f.parentFile?.mkdirs(); val part = File(f.path + ".part")
            DataOutputStream(GZIPOutputStream(part.outputStream().buffered())).use { s -> s.writeInt(MAGIC); s.writeInt(o?.w ?: 0); s.writeInt(o?.h ?: 0); o?.let { s.write(it.cover); s.writeInt(it.edge?.w ?: 0); s.writeInt(it.edge?.h ?: 0); it.edge?.let { e -> s.write(e.alpha); s.write(e.trust); s.write(e.lines) } } }
            part.renameTo(f); DepthMaps.trim(f.parentFile)
        }.onFailure { Log.w("Awo", "subject cache", it) }
    }

    private val later = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var closer: Job? = null

    /** Lets the models and their memory go once nothing has asked for a while. */
    private fun idle() {
        closer?.cancel()
        closer = later.launch { delay(30_000); lock.withLock { withContext(Models.thread) { standsOut?.close(); standsOut = null; under?.close(); under = null; hair?.close(); hair = null } } }
    }
}
