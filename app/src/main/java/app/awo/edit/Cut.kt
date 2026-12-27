package app.awo.edit

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Which subject portrait blur keeps sharp: a tap [at] it, a [loop] drawn round it, or neither: the one the app finds. */
data class Pick(val at: Spot? = null, val loop: List<Spot>? = null)

/**
 * The subject, whole (edit/Finder.kt finds it): how surely each cell of a grid [w] × [h], upright like the photo, is part
 * of it, 0–255. [edge] is a person's own edge, hair and all, when there is one.
 */
class Outline(val w: Int, val h: Int, val cover: ByteArray, val edge: Edge? = null) {
    init { require(w > 0 && h > 0 && cover.size == w * h) }

    val inside: BooleanArray by lazy { BooleanArray(w * h) { (cover[it].toInt() and 255) > 127 } }

    fun has(s: Spot) = inside[(s.y * h).toInt().coerceIn(0, h - 1) * w + (s.x * w).toInt().coerceIn(0, w - 1)]

    /** The point furthest inside it, where the focus ring sits. */
    val middle: Spot by lazy { val i = Cells.deepest(inside, w, h); Spot((i % w + .5f) / w, (i / w + .5f) / h) }

    /** Shrunk by a cell, so that it stays inside the real edge, which the matte draws: 255 inside, 0 outside, for the GPU. */
    fun core(): ByteArray = ByteArray(w * h) { i ->
        val x = i % w; val y = i / w; val a = inside
        if (a[i] && (x == 0 || a[i - 1]) && (x == w - 1 || a[i + 1]) && (y == 0 || a[i - w]) && (y == h - 1 || a[i + w])) 255.toByte() else 0
    }
}

/**
 * A photo cut in two for portrait blur: its [outline], and its depth rewritten round it, so that the lens keeps all of
 * the subject and nothing but it. On the subject the depth is [FOCUS] everywhere: a hand held out or feet nearer than the
 * face are as sharp as the face, as Google's portrait mode does it (Wadhwa et al., 2018). Elsewhere it lies as far from
 * [FOCUS] as it should blur: by its own distance from the subject, and where there is none (a wall right behind, the
 * ground) by how far away in the picture it is, so the ground is sharp at the feet and softens gently from there.
 */
class Cut(val outline: Outline, val depth: DepthMap) {
    companion object {
        const val FOCUS = .5f
        /**
         * The furthest anything lies behind [FOCUS], and in front of it. The same both ways: ground that runs past the
         * subject towards the camera goes from one side to the other, and its blur must not jump there. With .7 behind and
         * .2 in front it fell to a third at that line, and the bottom of the photo was suddenly sharper.
         */
        const val REACH = .49f
        /** The blur of what is at the subject's own depth, once well away from it, as a share of the widest. */
        private const val FLOOR = .4f
        /** Nearer than the subject by this share of the photo's depth: in front of it, softening over it. */
        private const val FRONT = .22f
        /** How far, as a share of the long side, the depth map takes to climb down from the subject's edge. */
        private const val EDGE = .012f

        fun of(d: DepthMap, o: Outline): Cut {
            val w = d.w; val h = d.h; val n = w * h; val long = max(w, h)
            val on = BooleanArray(n) { i -> bilinear(o.cover, o.w, o.h, (i % w + .5f) / w, (i / w + .5f) / h) > 127f }
            // How deep the subject itself is, from the cells away from its edge
            val deep = Connect.distance(on, w, h); var core = BooleanArray(n) { deep[it] > 6 }; if (core.count { it } < 40) core = on
            val mine = IntArray(256); val others = IntArray(256); var nm = 0
            for (i in 0 until n) if (core[i]) { mine[d.near[i].toInt() and 255]++; nm++ }
            if (nm == 0) return Cut(o, d)
            val lo = share(mine, nm, .15f); val hi = share(mine, nm, .9f); val all = d.stats.spread
            fun off(v: Int) = if (v < lo) lo - v else if (v > hi) v - hi else 0
            var no = 0
            for (i in 0 until n) if (!on[i]) { others[off(d.near[i].toInt() and 255)]++; no++ }
            val far = max(max(if (no == 0) 1f else share(others, no, .95f) / 255f, .3f * all), .06f)
            val front = hi + (max(FRONT * all, .04f) * 255).roundToInt()
            val away = Connect.distance(BooleanArray(n) { !on[it] }, w, h)
            val p = FloatArray(n) { i ->
                if (on[i]) return@FloatArray 0f
                val t = min(1f, away[i] / 3f / long / .3f)
                max(min(1f, off(d.near[i].toInt() and 255) / 255f / far), FLOOR * t * (2 - t))
            }
            // Right beside the subject the depth map is still climbing down from it: the blur of what is just past that
            val grown = most(p, w, h, max(1, (EDGE * long).roundToInt()))
            val out = ByteArray(n) { i ->
                val v = if (on[i]) FOCUS else {
                    val q = min(1f, max(p[i], grown[i] * (1.6f - away[i] / 3f / long / EDGE).coerceIn(0f, 1f)))
                    if ((d.near[i].toInt() and 255) > front) FOCUS + q * REACH else FOCUS - q * REACH
                }
                (v * 255).roundToInt().coerceIn(0, 255).toByte()
            }
            return Cut(o, DepthMap(w, h, out, d.confidence, d.estimated))
        }

        private fun share(count: IntArray, n: Int, p: Float): Int { var s = 0; for (i in 0..255) { s += count[i]; if (s >= p * n) return i }; return 255 }

        /** The most within [r] cells, across then down. */
        private fun most(a: FloatArray, w: Int, h: Int, r: Int): FloatArray {
            val x = FloatArray(a.size) { i -> val c = i % w; val row = i - c; var m = 0f; for (k in max(0, c - r)..min(w - 1, c + r)) m = max(m, a[row + k]); m }
            return FloatArray(a.size) { i -> val y = i / w; val c = i % w; var m = 0f; for (k in max(0, y - r)..min(h - 1, y + r)) m = max(m, x[k * w + c]); m }
        }

        internal fun bilinear(a: ByteArray, w: Int, h: Int, u: Float, v: Float): Float {
            val x = (u * w - .5f).coerceIn(0f, w - 1f); val y = (v * h - .5f).coerceIn(0f, h - 1f); val x0 = x.toInt(); val y0 = y.toInt(); val x1 = min(w - 1, x0 + 1); val y1 = min(h - 1, y0 + 1)
            fun g(i: Int, j: Int) = (a[j * w + i].toInt() and 255).toFloat()
            val fx = x - x0; val fy = y - y0
            return (g(x0, y0) * (1 - fx) + g(x1, y0) * fx) * (1 - fy) + (g(x0, y1) * (1 - fx) + g(x1, y1) * fx) * fy
        }
    }
}
