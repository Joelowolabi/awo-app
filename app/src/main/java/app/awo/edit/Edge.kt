package app.awo.edit

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * A person's edge, or an animal's where the model sees it, soft in the hair, as MODNet draws it (data/Outlines.kt runs it): on a grid [w] × [h] upright like the
 * photo, [alpha] is how much of each cell is the person, 0–255, [trust] how far that is to be believed there, and
 * [lines] where the photo has lines a few cells thin, as loose hair is: the model cuts those short.
 *
 * The model knows people and hair, but not which person or thing the photo is about: it kept half a boat, and half the
 * face of someone behind. The [Outline] decides that. So the model is believed only where, away from the edge, it says
 * the same as the outline does all around; elsewhere the colours decide as before (engine/PortraitShaders.kt, MATTE).
 */
class Edge(val w: Int, val h: Int, val alpha: ByteArray, val trust: ByteArray, val lines: ByteArray) {
    init { require(w > 0 && h > 0 && alpha.size == w * h && trust.size == w * h && lines.size == w * h) }

    /** What the model saw in the part [at] of the grid: how much of each cell is a person, 0–1. */
    class Look(val at: Window, val seen: FloatArray)

    companion object {
        /** The grid's long side. */
        const val GRID = 1024
        /** The model's own long side, in cells. */
        const val SEES = 512
        /** Of the subject, a look must have seen this much, or it failed: too tight a crop, and it sees no one at all. */
        private const val SAW = .5f
        /** How far around it must agree with the outline, and by how much it may differ. */
        private const val AGREES = .08f
        private const val DIFFERS = .25f

        /**
         * The edge of [on], the outline on the grid, from the model's [looks], the later and closer ones first in what
         * counts. [heads] are the parts with hair in them: only there do thin lines count as strands, not as stones at the
         * feet. [light] is the photo's brightness, 0–1: the model works on 512 cells, and is drawn to the photo's own edge.
         */
        fun of(w: Int, h: Int, on: BooleanArray, light: FloatArray, looks: List<Look>, heads: List<Window> = emptyList()): Edge? {
            val deep = Connect.distance(on, w, h); val away = Connect.distance(BooleanArray(w * h) { !on[it] }, w, h)
            // This far from the outline, in cells, the model must agree with it: inside, and outside, where hair reaches
            // further. Less for a small figure, whose head is only a few cells wide, but the outline can always be four cells out
            val size = kotlin.math.sqrt(on.count { it }.toFloat())
            val inner = (.03f * size).coerceIn(4.5f, 8f); val outer = (.09f * size).coerceIn(6f, 14f); val around = (.1f * size).coerceIn(8f, 17f).roundToInt()
            val a = FloatArray(w * h); val t = FloatArray(w * h); val before = FloatArray(w * h)
            for (k in looks) {
                val p = k.at; val pw = p.w; val ph = p.h; if (pw < 8 || ph < 8) continue
                fun cell(i: Int) = (p.t + i / pw) * w + p.l + i % pw
                var mine = 0; var saw = 0f
                for (i in 0 until pw * ph) if (on[cell(i)]) { mine++; saw += k.seen[i] }
                if (saw < SAW * mine) continue
                val sure = FloatArray(pw * ph) { val c = cell(it); if (deep[c] > 3 * inner || away[c] > 3 * outer) 1f else 0f }
                val off = FloatArray(pw * ph) { sure[it] * kotlin.math.abs(k.seen[it] - if (on[cell(it)]) 1f else 0f) }
                val wrong = mean(mean(off, pw, ph, around), pw, ph, around); val asked = mean(mean(sure, pw, ph, around), pw, ph, around)
                // Two looks that disagree about a spot of the subject: neither is believed there. Outside it, the one that sees less
                val apart = mean(FloatArray(pw * ph) { kotlin.math.abs(k.seen[it] - before[cell(it)]) }, pw, ph, 2)
                // Seen smaller than the grid, it is drawn to the photo's own edges. Seen as large as the grid it is right as
                // it is: drawn there, dark stones beside dark trousers came along as spikes
                val fine = if (max(pw, ph) > SEES) guided(FloatArray(pw * ph) { light[cell(it)] }, k.seen, pw, ph) else k.seen
                // A look's own border fades out, except where it is the photo's
                val fade = max(4f, .06f * min(pw, ph))
                for (i in 0 until pw * ph) {
                    val x = i % pw; val y = i / pw
                    var room = Float.MAX_VALUE
                    if (p.l > 0) room = min(room, x.toFloat()); if (p.t > 0) room = min(room, y.toFloat())
                    if (p.r < w) room = min(room, (pw - 1 - x).toFloat()); if (p.b < h) room = min(room, (ph - 1 - y).toFloat())
                    val z = (1 - step(AGREES, DIFFERS, wrong[i] / (asked[i] + 1e-3f))) * (room / fade).coerceIn(0f, 1f)
                    val c = cell(i); val part = if (t[c] > .5f) step(.3f, .6f, apart[i]) else 0f; val new = step(.04f, .96f, fine[i])
                    val less = min(a[c], new); a[c] += (new - a[c]) * z
                    if (on[c]) t[c] = max(t[c], z) * (1 - part) else { a[c] += (less - a[c]) * part; t[c] = max(t[c], z) }
                    if (z > .5f) before[c] = k.seen[i]
                }
            }
            if (t.none { it > .5f }) return null
            fun byte(v: Float) = (v.coerceIn(0f, 1f) * 255).roundToInt().toByte()
            val thin = thin(light, w, h)
            for (i in thin.indices) { val x = i % w; val y = i / w; if (heads.none { x >= it.l && x < it.r && y >= it.t && y < it.b }) thin[i] = 0f }
            return Edge(w, h, ByteArray(w * h) { byte(a[it]) }, ByteArray(w * h) { byte(t[it]) }, ByteArray(w * h) { byte(thin[it]) })
        }

        /**
         * How far down hair may hang on someone turned away, whose face can't say where the head is: [on] is them, from row
         * [t] to [b] of a grid [w] wide. Long hair reaches further down a figure cut off at the waist, which is wide for its
         * height. The width is a row's usual one: with the arms held out, the widest says nothing of the body.
         */
        fun hairline(on: BooleanArray, w: Int, t: Int, b: Int): Float {
            val rows = (t until b).map { y -> (y * w until (y + 1) * w).count { on[it] } }.filter { it > 0 }.sorted()
            if (rows.isEmpty()) return b.toFloat()
            return t + (b - t) * (rows[rows.size / 2] / (b - t).toFloat()).coerceIn(.42f, .6f)
        }

        /**
         * Lines thinner than five cells, lighter or darker than both their sides; an edge between two areas is none. What
         * is left when the photo is opened and closed with a square (the top-hats), spread by a cell.
         */
        internal fun thin(light: FloatArray, w: Int, h: Int): FloatArray {
            val lo = most(light, w, h, false); val hi = most(light, w, h, true)
            val open = most(lo, w, h, true); val close = most(hi, w, h, false)
            return mean(FloatArray(w * h) { step(.06f, .14f, max(light[it] - open[it], close[it] - light[it])) }, w, h, 1).also { o -> for (i in o.indices) o[i] = min(1f, 1.5f * o[i]) }
        }

        /** The [most] or the least within two cells each way. */
        private fun most(a: FloatArray, w: Int, h: Int, most: Boolean): FloatArray {
            val x = FloatArray(a.size); val o = FloatArray(a.size)
            for (y in 0 until h) for (i in 0 until w) { var v = a[y * w + i]; for (k in max(0, i - 2)..min(w - 1, i + 2)) { val b = a[y * w + k]; if (if (most) b > v else b < v) v = b }; x[y * w + i] = v }
            for (y in 0 until h) for (i in 0 until w) { var v = x[y * w + i]; for (k in max(0, y - 2)..min(h - 1, y + 2)) { val b = x[k * w + i]; if (if (most) b > v else b < v) v = b }; o[y * w + i] = v }
            return o
        }

        private fun step(lo: Float, hi: Float, v: Float): Float { val x = ((v - lo) / (hi - lo)).coerceIn(0f, 1f); return x * x * (3 - 2 * x) }

        /** [m] drawn to the edges of [light]: a guided filter (He, Sun and Tang, 2010), three cells around. */
        internal fun guided(light: FloatArray, m: FloatArray, w: Int, h: Int): FloatArray {
            val r = 3; val n = w * h
            val ml = mean(light, w, h, r); val mm = mean(m, w, h, r)
            val both = mean(FloatArray(n) { light[it] * m[it] }, w, h, r); val square = mean(FloatArray(n) { light[it] * light[it] }, w, h, r)
            val a = FloatArray(n) { (both[it] - ml[it] * mm[it]) / (square[it] - ml[it] * ml[it] + 2e-4f) }
            val b = mean(FloatArray(n) { mm[it] - a[it] * ml[it] }, w, h, r); val s = mean(a, w, h, r)
            return FloatArray(n) { (s[it] * light[it] + b[it]).coerceIn(0f, 1f) }
        }

        /** The average within [r] cells each way, of the cells there are. */
        internal fun mean(a: FloatArray, w: Int, h: Int, r: Int): FloatArray {
            val x = FloatArray(a.size); val o = FloatArray(a.size); val sum = DoubleArray(max(w, h) + 1)
            for (y in 0 until h) {
                for (i in 0 until w) sum[i + 1] = sum[i] + a[y * w + i]
                for (i in 0 until w) { val lo = max(0, i - r); val hi = min(w, i + r + 1); x[y * w + i] = ((sum[hi] - sum[lo]) / (hi - lo)).toFloat() }
            }
            for (i in 0 until w) {
                for (y in 0 until h) sum[y + 1] = sum[y] + x[y * w + i]
                for (y in 0 until h) { val lo = max(0, y - r); val hi = min(h, y + r + 1); o[y * w + i] = ((sum[hi] - sum[lo]) / (hi - lo)).toFloat() }
            }
            return o
        }
    }
}
