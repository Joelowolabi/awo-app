package app.awo.edit

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.PI
import kotlin.math.pow

/** The lookup tables the shader reads. Plain maths, so the tests can check them without a phone. */
object Tables {
    /**
     * A smooth curve through the points that never overshoots (monotone cubic, Fritsch–Carlson).
     * Returns [n] values from 0 to 1 for inputs 0 to 1. Flat before the first and after the last point.
     */
    fun curve(c: ToneCurve, n: Int = 256): FloatArray {
        if (c.isLine) return FloatArray(n) { it / (n - 1f) }
        val p = c.points.sortedBy { it.first }
        val k = p.size
        val x = FloatArray(k) { p[it].first / 255f }; val y = FloatArray(k) { p[it].second / 255f }
        val d = FloatArray(k - 1) { (y[it + 1] - y[it]) / (x[it + 1] - x[it]).coerceAtLeast(1e-6f) }
        val m = FloatArray(k) { i -> when (i) { 0 -> d[0]; k - 1 -> d[k - 2]; else -> if (d[i - 1] * d[i] <= 0) 0f else (d[i - 1] + d[i]) / 2 } }
        for (i in 0 until k - 1) {
            if (d[i] == 0f) { m[i] = 0f; m[i + 1] = 0f; continue }
            val a = m[i] / d[i]; val b = m[i + 1] / d[i]; val s = a * a + b * b
            if (s > 9) { val t = 3 / kotlin.math.sqrt(s); m[i] = t * a * d[i]; m[i + 1] = t * b * d[i] }
        }
        return FloatArray(n) { j ->
            val v = j / (n - 1f)
            if (v <= x[0]) y[0] else if (v >= x[k - 1]) y[k - 1] else {
                var i = 0; while (v > x[i + 1]) i++
                val h = x[i + 1] - x[i]; val t = (v - x[i]) / h; val t2 = t * t; val t3 = t2 * t
                ((2 * t3 - 3 * t2 + 1) * y[i] + (t3 - 2 * t2 + t) * h * m[i] + (-2 * t3 + 3 * t2) * y[i + 1] + (t3 - t2) * h * m[i + 1]).coerceIn(0f, 1f)
            }
        }
    }

    /**
     * RGBA rows: the red, green and blue curves, and the master curve in the last place. The shader runs the master
     * on the strongest and weakest channel together, so it changes brightness without bending hues, then each colour's own.
     */
    fun curveLut(c: Curves, n: Int = 256): FloatArray {
        val t = listOf(curve(c.red, n), curve(c.green, n), curve(c.blue, n), curve(c.master, n))
        return FloatArray(n * 4) { i -> t[i % 4][i / 4] }
    }

    /** One set of curves after another: the whole photo's, then a part's (edit/Parts.kt). */
    fun curveLut(sets: List<Curves>, n: Int = 256): FloatArray {
        val on = sets.filter { !it.isLine }; if (on.size < 2) return curveLut(on.firstOrNull() ?: Curves(), n)
        return on.drop(1).fold(curveLut(on[0], n)) { was, c ->
            val next = curveLut(c, n)
            FloatArray(n * 4) { i -> val x = was[i].coerceIn(0f, 1f) * (n - 1); val k = x.toInt().coerceAtMost(n - 2); next[k * 4 + i % 4] + (next[(k + 1) * 4 + i % 4] - next[k * 4 + i % 4]) * (x - k) }
        }
    }

    /** How much each band counts at a hue: neighbours cross-fade with a cosine, so there are no edges between colours. */
    fun bandWeights(hue: Float): FloatArray {
        val b = Band.entries; val w = FloatArray(b.size)
        for (i in b.indices) {
            val a = b[i].degrees; val next = (i + 1) % b.size
            var end = b[next].degrees; if (end <= a) end += 360f
            var h = hue; if (h < a) h += 360f
            if (h >= a && h < end) { val t = (h - a) / (end - a); val s = (.5 - .5 * cos(PI * t)).toFloat(); w[i] = 1 - s; w[next] = s; return w }
        }
        return w
    }

    /** By hue, [n] steps round the circle: hue shift in radians, saturation factor, lightness in stops, unused. */
    fun mixerLut(e: Edit, n: Int = 256): FloatArray {
        val out = FloatArray(n * 4)
        for (i in 0 until n) {
            val w = bandWeights(i * 360f / n)
            var h = 0f; var s = 0f; var l = 0f
            Band.entries.forEachIndexed { k, b -> val v = e.hsl(b); h += w[k] * v.h; s += w[k] * v.s; l += w[k] * v.l }
            out[i * 4] = Math.toRadians(h * .30).toFloat(); out[i * 4 + 1] = if (s < 0) 1 + s / 100 else 1 + s / 100 * .9f; out[i * 4 + 2] = l / 100 / 3f; out[i * 4 + 3] = 1f
        }
        return out
    }

    /**
     * Warmth and Tint (−100..100) as one change of light. Warmth moves white along the colours of daylight, .62 mired a point
     * (100 is about 4650 K, −100 about 10 900 K); Tint moves it at right angles, towards magenta or green. Every colour then
     * changes the way the eye adapts to a new light (CAT16), not by turning three dials.
     */
    class WhiteBalance(
        /** Row-major, on linear Display P3. A grey's strongest channel comes out at its own level, so nothing is pushed past white. */
        val matrix: FloatArray,
        /** The stops, through the exposure's soft roll-off, that give mid grey its brightness back. */
        val stops: Float,
    )

    fun whiteBalance(warmth: Float, tint: Float): WhiteBalance {
        val m0 = 1e6 / 6504; val m = m0 + MIRED * warmth
        val p = uvOf(m); val a = uvOf(m + 1); val b = uvOf(m - 1)
        var dx = a[0] - b[0]; var dy = a[1] - b[1]; val len = hypot(dx, dy); dx /= len; dy /= len
        val side = if (dx > 0) 1 else -1                                   // at right angles to the daylight curve, towards magenta
        p[0] += dy * side * DUV * tint; p[1] += -dx * side * DUV * tint
        val to = mv(C16, xyzOf(p)); val from = mv(C16, xyzOf(uvOf(m0)))
        val gain = doubleArrayOf(to[0] / from[0], 0.0, 0.0, 0.0, to[1] / from[1], 0.0, 0.0, 0.0, to[2] / from[2])
        val k = mul(XYZ_P3, mul(inv(C16), mul(gain, mul(C16, P3_XYZ))))
        val grey = DoubleArray(3) { k[it * 3] + k[it * 3 + 1] + k[it * 3 + 2] }; val top = grey.max()
        var lo = 0.0; var hi = 2.0
        repeat(40) {
            val ev = (lo + hi) / 2; val y = (0..2).sumOf { LUMA_P3[it] * (1 - (1 - grey[it] / top * .18).pow(2.0.pow(ev))) }
            if (y < .18) lo = ev else hi = ev
        }
        return WhiteBalance(FloatArray(9) { (k[it] / top).toFloat() }, ((lo + hi) / 2).toFloat())
    }

    /** CIE daylight at a colour temperature, as x, y. */
    fun daylight(kelvin: Double): Pair<Double, Double> {
        val t = kelvin; val t2 = t * t
        val x = if (t <= 7000) -4.6070e9 / (t2 * t) + 2.9678e6 / t2 + 99.11 / t + .244063 else -2.0064e9 / (t2 * t) + 1.9018e6 / t2 + 247.48 / t + .23704
        return x to -3 * x * x + 2.87 * x - .275
    }

    private const val MIRED = .62
    private const val DUV = .000152
    private fun uvOf(mired: Double): DoubleArray { val (x, y) = daylight(1e6 / mired); val d = -2 * x + 12 * y + 3; return doubleArrayOf(4 * x / d, 6 * y / d) }
    private fun xyzOf(uv: DoubleArray): DoubleArray { val d = 2 * uv[0] - 8 * uv[1] + 4; val x = 3 * uv[0] / d; val y = 2 * uv[1] / d; return doubleArrayOf(x / y, 1.0, (1 - x - y) / y) }
    private val P3_XYZ = doubleArrayOf(.48657095, .26566769, .19821729, .22897456, .69173852, .07928691, 0.0, .04511338, 1.04394437)
    private val XYZ_P3 = inv(P3_XYZ)
    private val C16 = doubleArrayOf(.401288, .650173, -.051461, -.250268, 1.204414, .045854, -.002079, .048952, .953127)
    private fun mul(a: DoubleArray, b: DoubleArray) = DoubleArray(9) { i -> (0..2).sumOf { k -> a[i / 3 * 3 + k] * b[k * 3 + i % 3] } }
    private fun mv(a: DoubleArray, v: DoubleArray) = DoubleArray(3) { i -> a[i * 3] * v[0] + a[i * 3 + 1] * v[1] + a[i * 3 + 2] * v[2] }
    private fun inv(m: DoubleArray): DoubleArray {
        val c0 = m[4] * m[8] - m[5] * m[7]; val c1 = m[5] * m[6] - m[3] * m[8]; val c2 = m[3] * m[7] - m[4] * m[6]
        val d = m[0] * c0 + m[1] * c1 + m[2] * c2
        return doubleArrayOf(c0, m[2] * m[7] - m[1] * m[8], m[1] * m[5] - m[2] * m[4], c1, m[0] * m[8] - m[2] * m[6], m[2] * m[3] - m[0] * m[5], c2, m[1] * m[6] - m[0] * m[7], m[0] * m[4] - m[1] * m[3]).map { it / d }.toDoubleArray()
    }

    // ---- colour spaces. The engine works in linear Display P3 whatever the file was stored in.

    val LUMA_SRGB = floatArrayOf(.2126f, .7152f, .0722f)
    val LUMA_P3 = floatArrayOf(.22897f, .69174f, .07929f)
    val IDENTITY = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)
    /** Row-major, linear light. */
    val P3_SRGB = floatArrayOf(1.2249401f, -.2249404f, 0f, -.0420569f, 1.0420571f, 0f, -.0196376f, -.0786361f, 1.0982735f)
    val SRGB_P3 = inv3(P3_SRGB)
    private val SRGB_LMS = floatArrayOf(.4122214708f, .5363325363f, .0514459929f, .2119034982f, .6806995451f, .1073969566f, .0883024619f, .2817188376f, .6299787005f)

    /** Row-major 3×3 to LMS, and its inverse. */
    fun lms(p3: Boolean): Pair<FloatArray, FloatArray> { val m = if (p3) mul3(SRGB_LMS, P3_SRGB) else SRGB_LMS; return m to inv3(m) }

    fun mul3(a: FloatArray, b: FloatArray) = FloatArray(9) { i -> (0..2).map { k -> a[i / 3 * 3 + k] * b[k * 3 + i % 3] }.sum() }
    fun inv3(m: FloatArray): FloatArray {
        val c0 = m[4] * m[8] - m[5] * m[7]; val c1 = m[5] * m[6] - m[3] * m[8]; val c2 = m[3] * m[7] - m[4] * m[6]
        val d = m[0] * c0 + m[1] * c1 + m[2] * c2
        require(abs(d) > 1e-9f)
        return floatArrayOf(c0, m[2] * m[7] - m[1] * m[8], m[1] * m[5] - m[2] * m[4], c1, m[0] * m[8] - m[2] * m[6], m[2] * m[3] - m[0] * m[5], c2, m[1] * m[6] - m[0] * m[7], m[0] * m[4] - m[1] * m[3]).map { it / d }.toFloatArray()
    }

    /** A picker hue (0–360, red at 0) as a direction in OKLab's a–b plane. */
    fun hueDirection(deg: Int): Pair<Float, Float> {
        val h = ((deg % 360) + 360) % 360 / 60f; val x = 1 - abs(h % 2 - 1)
        val (r, g, b) = when (h.toInt()) { 0 -> Triple(1f, x, 0f); 1 -> Triple(x, 1f, 0f); 2 -> Triple(0f, 1f, x); 3 -> Triple(0f, x, 1f); 4 -> Triple(x, 0f, 1f); else -> Triple(1f, 0f, x) }
        val (_, a, bb) = oklab(r, g, b)
        val n = kotlin.math.hypot(a, bb).coerceAtLeast(1e-6f)
        return a / n to bb / n
    }

    /** Half the width, in OKLab lightness, over which Grading's shadows and highlights fade: .18 at Blending 0, .27 at 50, .36 at 100. */
    fun blendWidth(blending: Int) = .18f + .18f * blending.coerceIn(0, 100) / 100f

    /** Linear sRGB to OKLab. */
    fun oklab(r: Float, g: Float, b: Float): Triple<Float, Float, Float> {
        val m = SRGB_LMS
        fun c(v: Float) = Math.cbrt(v.toDouble()).toFloat()
        val l = c(m[0] * r + m[1] * g + m[2] * b); val mm = c(m[3] * r + m[4] * g + m[5] * b); val s = c(m[6] * r + m[7] * g + m[8] * b)
        return Triple(.2104542553f * l + .7936177850f * mm - .0040720468f * s, 1.9779984951f * l - 2.4285922050f * mm + .4505937099f * s, .0259040371f * l + .7827717662f * mm - .8086757660f * s)
    }
}
