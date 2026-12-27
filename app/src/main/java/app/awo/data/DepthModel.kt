package app.awo.data

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import app.awo.edit.DepthMap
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
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Depth for photos the camera saved without it: Depth Anything 3 Small,
 * inside the app (tools/models.py), run by LiteRT (TensorFlow Lite) on the phone's processor: LiteRT 1.4's graphics-chip
 * runner takes only a tenth of it (144 of its 1460 steps), and the rest would go back and forth.
 * Nothing leaves the phone.
 *
 * The model reads a fixed upright 504 × 896 picture. A landscape photo is turned on its side for it, the photo keeps
 * its shape, and the rest is the mean colour, which the model reads as nothing (padding ranks depth better than
 * stretching: 0.65 against 0.59 on a made-up scene). Its answer is depth, larger for further, in no unit.
 */
object DepthModel {
    private const val ASSET = "models/da3_small_gpu_fp16.tflite"
    private const val W = 504
    private const val H = 896
    private val MEAN = floatArrayOf(.485f, .456f, .406f)
    private val STD = floatArrayOf(.229f, .224f, .225f)

    private val lock = Mutex()
    private var model: Interpreter? = null
    /** Set when the model can't be made at all, so it isn't tried again for every photo. */
    @Volatile private var broken = false
    private val input: ByteBuffer by lazy { ByteBuffer.allocateDirect(4 * 3 * W * H).order(ByteOrder.nativeOrder()) }
    private val output: ByteBuffer by lazy { ByteBuffer.allocateDirect(4 * W * H).order(ByteOrder.nativeOrder()) }

    /** [photo]'s depth, upright like it, or null when the model can't run. Takes a second or a few; one photo at a time. */
    suspend fun of(context: Context, photo: Bitmap): DepthMap? = withContext(Models.thread) {
        if (broken) return@withContext null
        lock.withLock {
            val t0 = System.nanoTime()
            val map = runCatching { run(context, photo) }
                .onFailure { Log.w("Awo", "depth model", it); if (model == null) broken = true }.getOrNull()
            Log.i("Awo", "depth model: ${(System.nanoTime() - t0) / 1_000_000} ms")
            idle()
            map
        }
    }

    private val later = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var closer: Job? = null

    /** Lets the model and its memory go once nothing has asked for a while: it is only needed when Portrait opens. */
    private fun idle() {
        closer?.cancel()
        closer = later.launch { delay(IDLE_MS); withContext(Models.thread) { lock.withLock { close() } } }
    }

    /** Lets it go at once, for another model that needs the room. */
    suspend fun rest() = withContext(Models.thread) { lock.withLock { close() } }

    private const val IDLE_MS = 30_000L

    private fun close() {
        model?.close(); model = null
    }

    private fun run(context: Context, photo: Bitmap): DepthMap {
        val m = model ?: Models.open(context, ASSET).also { model = it }
        // The photo shrunk to fit, in its own orientation; turned on its side as it goes in when it is landscape
        val turn = photo.width > photo.height
        val k = if (turn) min(H / photo.width.toFloat(), W / photo.height.toFloat()) else min(W / photo.width.toFloat(), H / photo.height.toFloat())
        val sw = max(1, (photo.width * k).roundToInt()); val sh = max(1, (photo.height * k).roundToInt())
        val small = shrink(photo, sw, sh)
        val px = IntArray(sw * sh); small.getPixels(px, 0, sw, 0, 0, sw, sh)
        if (small !== photo) small.recycle()
        val cw = if (turn) sh else sw; val ch = if (turn) sw else sh
        val l = (W - cw) / 2; val t = (H - ch) / 2
        // Channels first; zero is the mean colour once normalised, so the padding is already in place
        val plane = W * H; val input = FloatArray(3 * plane)
        for (y in 0 until sh) for (x in 0 until sw) {
            val c = px[y * sw + x]
            val rx = if (turn) sh - 1 - y else x; val ry = if (turn) x else y
            val at = (t + ry) * W + l + rx
            input[at] = ((c shr 16 and 255) / 255f - MEAN[0]) / STD[0]
            input[plane + at] = ((c shr 8 and 255) / 255f - MEAN[1]) / STD[1]
            input[2 * plane + at] = ((c and 255) / 255f - MEAN[2]) / STD[2]
        }
        this.input.rewind(); this.input.asFloatBuffer().put(input)
        output.rewind(); m.run(this.input, output)
        val out = FloatArray(W * H); output.rewind(); output.asFloatBuffer().get(out)
        val depth = FloatArray(sw * sh) { i ->
            val x = i % sw; val y = i / sw
            val rx = if (turn) sh - 1 - y else x; val ry = if (turn) x else y
            out[(t + ry) * W + l + rx]
        }
        return DepthMap.fromModel(sw, sh, depth, estimated = true)
    }

    /** [b] at [w] × [h], halved first while that is less than half its size, so no detail aliases. */
    private fun shrink(b: Bitmap, w: Int, h: Int): Bitmap {
        var s = b
        while (s.width / 2 >= w * 2 && s.height / 2 >= h * 2) {
            val n = Bitmap.createScaledBitmap(s, s.width / 2, s.height / 2, true)
            if (s !== b) s.recycle(); s = n
        }
        if (s.width == w && s.height == h) return s
        return Bitmap.createScaledBitmap(s, w, h, true).also { if (s !== b) s.recycle() }
    }
}
