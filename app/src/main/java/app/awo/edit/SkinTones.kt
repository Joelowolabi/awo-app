package app.awo.edit

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.pow

/**
 * Where the skin of the people in a photo sits, so that Skin tone changes their skin and not a wall, a floor or a
 * wooden rail of the same hue: beige walls under warm light would turn redder. Each face found gives two things:
 * - its skin's colour in OKLab, read from the middle of the face, and how far from it a colour still counts as that skin;
 * - where that person can be in the photo: the face, and the body below it.
 * A photo without a face has no skin tone to change.
 */
class SkinTones(val tones: List<Tone>) {
    /**
     * One person's skin: its centre in OKLab ([l], [a], [b]), how far from it in lightness ([reachL]) and in colour
     * ([reachC]) a pixel still counts, and the area of the source photo (left, top, right, bottom, 0–1) where they are.
     */
    class Tone(val l: Float, val a: Float, val b: Float, val reachL: Float, val reachC: Float, val zone: FloatArray)

    val isEmpty get() = tones.isEmpty()

    companion object {
        val NONE = SkinTones(emptyList())
        /** As many people as the shader takes. The largest faces count first. */
        const val MAX = 4

        /**
         * From [px] (ARGB as the picture stores it, [w] wide: gamma-encoded sRGB, or Display P3 when [p3]) and the faces'
         * boxes, each (left, top, right, bottom) in 0–1 of the picture.
         */
        fun of(px: IntArray, w: Int, faces: List<FloatArray>, p3: Boolean): SkinTones {
            val h = px.size / w
            val out = ArrayList<Tone>()
            for (f in faces.sortedByDescending { (it[2] - it[0]) * (it[3] - it[1]) }) {
                if (out.size == MAX) break
                val fw = f[2] - f[0]; val fh = f[3] - f[1]
                // Cheeks, nose and mouth: the middle half across, from below the eyes to above the chin. No hair, no background.
                val x0 = ((f[0] + .25f * fw) * w).toInt().coerceIn(0, w - 1); val x1 = ((f[2] - .25f * fw) * w).toInt().coerceIn(x0 + 1, w)
                val y0 = ((f[1] + .42f * fh) * h).toInt().coerceIn(0, h - 1); val y1 = ((f[1] + .85f * fh) * h).toInt().coerceIn(y0 + 1, h)
                val all = ArrayList<FloatArray>((x1 - x0) * (y1 - y0))
                for (y in y0 until y1) for (x in x0 until x1) all += lab(px[y * w + x], p3)
                if (all.size < 12) continue
                // The middle half by lightness: eyes, nostrils, teeth and shine are the ends
                all.sortBy { it[0] }
                val mid = all.subList(all.size / 4, all.size * 3 / 4)
                val l = median(mid.map { it[0] }); val a = median(mid.map { it[1] }); val b = median(mid.map { it[2] })
                val madL = median(mid.map { abs(it[0] - l) }); val madC = median(mid.map { hypot(it[1] - a, it[2] - b) })
                // 1.4826 × MAD is the spread of a normal distribution; 2.5 of those takes in the lit and the shaded side
                val reachL = (2.5f * 1.4826f * madL).coerceIn(.07f, .20f)
                val reachC = (2.5f * 1.4826f * madC).coerceIn(.02f, .06f)
                // A person is about 2½ faces wide either side, and reaches from just above the head to 7½ faces below the chin
                val cx = (f[0] + f[2]) / 2
                out += Tone(l, a, b, reachL, reachC, floatArrayOf(cx - 2.6f * fw, f[1] - .6f * fh, cx + 2.6f * fw, f[3] + 7.5f * fh))
            }
            return SkinTones(out)
        }

        /** One stored pixel in OKLab, through the same matrices as the engine's colour step. */
        fun lab(argb: Int, p3: Boolean): FloatArray {
            fun lin(c: Int): Float { val v = c / 255f; return if (v <= .04045f) v / 12.92f else ((v + .055f) / 1.055f).pow(2.4f) }
            var r = lin(argb shr 16 and 255); var g = lin(argb shr 8 and 255); var bl = lin(argb and 255)
            if (p3) { val m = Tables.P3_SRGB; val r2 = m[0] * r + m[1] * g + m[2] * bl; val g2 = m[3] * r + m[4] * g + m[5] * bl; bl = m[6] * r + m[7] * g + m[8] * bl; r = r2; g = g2 }
            val (L, A, B) = Tables.oklab(r, g, bl)
            return floatArrayOf(L, A, B)
        }

        private fun median(v: List<Float>): Float { val s = v.sorted(); return if (s.isEmpty()) 0f else s[s.size / 2] }
    }
}
