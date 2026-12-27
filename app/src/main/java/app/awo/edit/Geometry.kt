package app.awo.edit

import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** A crop in the turned photo's own 0–1 coordinates. */
data class Crop(val l: Float, val t: Float, val r: Float, val b: Float) {
    val w get() = r - l
    val h get() = b - t
    companion object { val FULL = Crop(0f, 0f, 1f, 1f) }
}

enum class Aspect(val key: String, val label: String, val ratio: Float?) {
    Free("free", "Free", null), Original("original", "Original", null), Square("1:1", "1:1", 1f), FourFive("4:5", "4:5", 4f / 5), ThreeFour("3:4", "3:4", 3f / 4), NineSixteen("9:16", "9:16", 9f / 16), SixteenNine("16:9", "16:9", 16f / 9),
}

/**
 * Crop, straighten, rotate and flip. Applied in this order: quarter turns, flip, straighten about the
 * middle, then the crop. The crop always stays inside the photo, so no empty corners can be saved.
 */
data class Geometry(val quarter: Int = 0, val flip: Boolean = false, val angle: Float = 0f, val crop: Crop = Crop.FULL, val aspect: Aspect = Aspect.Free) {
    val isIdentity get() = quarter == 0 && !flip && angle == 0f && crop == Crop.FULL
    val changed get() = listOf(quarter != 0, flip, angle != 0f, crop != Crop.FULL && (angle == 0f || aspect != Aspect.Free)).count { it }

    /** The photo's size after the quarter turns. */
    fun frame(w: Int, h: Int): Pair<Int, Int> = if (quarter % 2 == 0) w to h else h to w

    fun outputSize(w: Int, h: Int): Pair<Int, Int> {
        val (fw, fh) = frame(w, h)
        return max(1, Math.round(crop.w * fw)) to max(1, Math.round(crop.h * fh))
    }

    /**
     * Output position (0–1 in the cropped picture) to source position (0–1 in the stored photo),
     * as a column-major 3×3 for the shader.
     */
    fun matrix(w: Int, h: Int): FloatArray {
        val (fw, fh) = frame(w, h)
        // crop: uv -> turned frame, in pixels from its centre
        var m = affine(crop.w * fw, 0f, (crop.l - .5f) * fw, 0f, crop.h * fh, (crop.t - .5f) * fh)
        // undo the straighten
        val a = Math.toRadians(angle.toDouble()); val c = cos(a).toFloat(); val s = sin(a).toFloat()
        m = mul(affine(c, s, 0f, -s, c, 0f), m)
        // back to 0–1 in the turned frame
        m = mul(affine(1f / fw, 0f, .5f, 0f, 1f / fh, .5f), m)
        if (flip) m = mul(affine(-1f, 0f, 1f, 0f, 1f, 0f), m)
        m = when (((quarter % 4) + 4) % 4) {            // undo the clockwise quarter turns
            1 -> mul(affine(0f, 1f, 0f, -1f, 0f, 1f), m)
            2 -> mul(affine(-1f, 0f, 1f, 0f, -1f, 1f), m)
            3 -> mul(affine(0f, -1f, 1f, 1f, 0f, 0f), m)
            else -> m
        }
        return floatArrayOf(m[0], m[3], 0f, m[1], m[4], 0f, m[2], m[5], 1f)
    }

    /** True when the whole crop lies on the photo. */
    fun fits(w: Int, h: Int, eps: Float = 1e-3f): Boolean {
        val (fw, fh) = frame(w, h)
        val a = Math.toRadians(angle.toDouble()); val c = cos(a).toFloat(); val s = sin(a).toFloat()
        for (x in floatArrayOf(crop.l, crop.r)) for (y in floatArrayOf(crop.t, crop.b)) {
            val px = (x - .5f) * fw; val py = (y - .5f) * fh
            val qx = (c * px + s * py) / fw; val qy = (-s * px + c * py) / fh
            if (abs(qx) > .5f + eps || abs(qy) > .5f + eps) return false
        }
        return true
    }

    /** Shrinks the crop about its centre (and pulls the centre inwards) until it fits. */
    fun constrained(w: Int, h: Int): Geometry {
        if (fits(w, h)) return this
        val cx = (crop.l + crop.r) / 2; val cy = (crop.t + crop.b) / 2
        fun at(k: Float, pull: Float): Geometry {
            val x = cx + (.5f - cx) * pull; val y = cy + (.5f - cy) * pull
            return copy(crop = Crop(x - crop.w * k / 2, y - crop.h * k / 2, x + crop.w * k / 2, y + crop.h * k / 2))
        }
        // Moving it towards the middle keeps more of the picture than shrinking it does, so try that first.
        for (pull in floatArrayOf(0f, .25f, .5f, .75f, 1f)) if (at(1f, pull).fits(w, h)) return at(1f, pull)
        var lo = .05f; var hi = 1f
        repeat(24) { val mid = (lo + hi) / 2; if (at(mid, 1f).fits(w, h)) lo = mid else hi = mid }
        return at(lo, 1f)
    }

    /** The largest crop of this shape, centred. A null ratio keeps the photo's own shape. */
    fun withAspect(a: Aspect, w: Int, h: Int): Geometry {
        if (a == Aspect.Free) return copy(aspect = a)
        val (fw, fh) = frame(w, h)
        val ratio = a.ratio ?: (fw.toFloat() / fh)
        val full = fw.toFloat() / fh
        val cw = if (ratio >= full) 1f else ratio / full
        val ch = if (ratio >= full) full / ratio else 1f
        return copy(aspect = a, crop = Crop(.5f - cw / 2, .5f - ch / 2, .5f + cw / 2, .5f + ch / 2)).constrained(w, h)
    }

    /** Straighten, always keeping the biggest crop of the current shape. */
    fun straightened(deg: Float, w: Int, h: Int): Geometry {
        val (fw, fh) = frame(w, h)
        // A free crop you drew yourself keeps its place; otherwise start again from the full frame.
        val base = if (aspect == Aspect.Free && custom(w, h)) copy(angle = deg) else copy(angle = deg).withAspect(if (aspect == Aspect.Free) Aspect.Original else aspect, w, h).copy(aspect = aspect)
        return base.constrained(w, h).let { if (deg == 0f && aspect == Aspect.Free && !custom(w, h)) it.copy(crop = Crop.FULL) else it }.also { check(fw > 0 && fh > 0) }
    }

    /** True when the crop isn't just what straightening needs. */
    private fun custom(w: Int, h: Int): Boolean {
        if (crop == Crop.FULL) return false
        val auto = copy(crop = Crop.FULL).constrained(w, h).crop
        return abs(auto.l - crop.l) > .004f || abs(auto.t - crop.t) > .004f || abs(auto.r - crop.r) > .004f || abs(auto.b - crop.b) > .004f
    }

    /** A clockwise quarter turn that keeps the same part of the photo in the crop. */
    fun turned(): Geometry = copy(quarter = (quarter + 1) % 4, crop = Crop(1 - crop.b, crop.l, 1 - crop.t, crop.r), aspect = if (aspect.ratio == null || aspect == Aspect.Square) aspect else Aspect.Free)

    fun mirrored(): Geometry = copy(flip = !flip, angle = -angle, crop = Crop(1 - crop.r, crop.t, 1 - crop.l, crop.b))

    fun toJson(): JSONObject = JSONObject().put("quarter", quarter).put("flip", flip).put("angle", angle.toDouble()).put("aspect", aspect.key)
        .put("crop", org.json.JSONArray(listOf(crop.l.toDouble(), crop.t.toDouble(), crop.r.toDouble(), crop.b.toDouble())))

    companion object {
        fun fromJson(o: JSONObject?): Geometry {
            if (o == null) return Geometry()
            val c = o.optJSONArray("crop")
            return Geometry(
                o.optInt("quarter"), o.optBoolean("flip"), o.optDouble("angle", 0.0).toFloat(),
                if (c != null && c.length() == 4) Crop(c.optDouble(0).toFloat(), c.optDouble(1).toFloat(), c.optDouble(2).toFloat(), c.optDouble(3).toFloat()) else Crop.FULL,
                Aspect.entries.firstOrNull { it.key == o.optString("aspect") } ?: Aspect.Free,
            )
        }

        // 2×3 affine, row-major: [a b tx; c d ty]
        private fun affine(a: Float, b: Float, tx: Float, c: Float, d: Float, ty: Float) = floatArrayOf(a, b, tx, c, d, ty)
        private fun mul(m: FloatArray, n: FloatArray) = floatArrayOf(
            m[0] * n[0] + m[1] * n[3], m[0] * n[1] + m[1] * n[4], m[0] * n[2] + m[1] * n[5] + m[2],
            m[3] * n[0] + m[4] * n[3], m[3] * n[1] + m[4] * n[4], m[3] * n[2] + m[4] * n[5] + m[5],
        )
    }
}

/** Crop maths shared by the overlay: the smallest side a crop may have. */
internal fun Crop.clampedTo(minW: Float, minH: Float): Crop {
    val w = max(w, minW); val h = max(h, minH)
    return Crop(min(l, 1 - w).coerceAtLeast(0f), min(t, 1 - h).coerceAtLeast(0f), (min(l, 1 - w).coerceAtLeast(0f) + w).coerceAtMost(1f), (min(t, 1 - h).coerceAtLeast(0f) + h).coerceAtMost(1f))
}
