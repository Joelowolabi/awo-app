package app.awo.edit

import kotlin.math.abs

/**
 * The best of a burst. Shots taken a moment apart of the same thing are one burst; the
 * sharpest, best-lit one is kept for the batch and the others are set aside, where a tap brings any of them back.
 */
object Burst {
    /** Shots this close to the one before can be one burst. */
    const val GAP = 4_000L
    /** How far apart two tiny greys may be, 0–1 on average, and still be the same picture. */
    const val ALIKE = .06f
    /** The tiny grey every shot is compared by. */
    const val SIDE = 12

    /** A shot as it is judged: when, a tiny grey of it ([SIDE] × [SIDE], 0–1), and how sharp and how well lit it is. */
    class Shot(val at: Long, val grey: FloatArray, val sharp: Float, val clipped: Float)

    /** The indices of [shots] in bursts of two or more, each in the order taken. */
    fun groups(shots: List<Shot>): List<List<Int>> {
        val out = ArrayList<List<Int>>(); var now = ArrayList<Int>()
        for (i in shots.indices.filter { shots[it].at > 0 }.sortedBy { shots[it].at }) {
            val last = now.lastOrNull()
            if (last != null && (shots[i].at - shots[last].at > GAP || difference(shots[i].grey, shots[last].grey) > ALIKE)) { if (now.size > 1) out += now; now = ArrayList() }
            now += i
        }
        if (now.size > 1) out += now
        return out
    }

    /**
     * The one to keep: the sharpest, unless it lost more of the picture to pure white or black than the best-lit shot
     * of the burst. A third of the picture more is too much, however sharp: noise along a blown edge looks sharp too.
     */
    fun best(shots: List<Shot>, burst: List<Int>): Int {
        val least = burst.minOf { shots[it].clipped }
        return burst.maxBy { shots[it].sharp * (1f - 3f * (shots[it].clipped - least)).coerceAtLeast(0f) }
    }

    /**
     * From a small picture's pixels ([w] wide, ARGB): its tiny grey, how sharp it is (how much its brightness changes
     * from pixel to pixel at the finest scale, the variance of the Laplacian) and how much of it is pure white or black.
     */
    fun judge(at: Long, px: IntArray, w: Int): Shot {
        val h = px.size / w
        val y = FloatArray(px.size) { i -> val c = px[i]; (.2126f * (c shr 16 and 255) + .7152f * (c shr 8 and 255) + .0722f * (c and 255)) / 255f }
        var sum = 0.0; var sq = 0.0; var n = 0; var clip = 0
        for (r in 1 until h - 1) for (c in 1 until w - 1) {
            val i = r * w + c; val l = y[i - 1] + y[i + 1] + y[i - w] + y[i + w] - 4 * y[i]
            sum += l; sq += l * l; n++
        }
        for (v in y) if (v < .01f || v > .99f) clip++
        val grey = FloatArray(SIDE * SIDE); val count = IntArray(SIDE * SIDE)
        for (r in 0 until h) for (c in 0 until w) { val k = (r * SIDE / h) * SIDE + c * SIDE / w; grey[k] += y[r * w + c]; count[k]++ }
        for (k in grey.indices) if (count[k] > 0) grey[k] /= count[k]
        val mean = if (n == 0) 0.0 else sum / n
        return Shot(at, grey, if (n == 0) 0f else (sq / n - mean * mean).toFloat(), clip.toFloat() / y.size)
    }

    /** How far apart two tiny greys are, on average, after evening out their brightness: a cloud passing isn't a new picture. */
    fun difference(a: FloatArray, b: FloatArray): Float {
        val ma = a.average().toFloat(); val mb = b.average().toFloat()
        return a.indices.sumOf { abs((a[it] - ma) - (b[it] - mb)).toDouble() }.toFloat() / a.size
    }
}
