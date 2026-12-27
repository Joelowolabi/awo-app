package app.awo.edit

import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** A part of the grid: from [l], [t] up to but not including [r], [b]. */
data class Window(val l: Int, val t: Int, val r: Int, val b: Int) { val w get() = r - l; val h get() = b - t }

/** The two models that see (data/Outlines.kt). Each answers for a part of the photo, 0–1 for every cell of it, row by row. */
interface Eyes {
    /** What stands out there, whatever it is: U²-Net. */
    fun standsOut(part: Window): FloatArray
    /** The thing under the point [x], [y] of that part, 0–1 each way: MagicTouch. */
    fun under(part: Window, x: Float, y: Float): FloatArray
    /** Hair, skin and clothes, all of a person: MediaPipe's segmenter. It sees people where there are none, so it is only asked about something already found. */
    fun person(part: Window): FloatArray = FloatArray(part.w * part.h)
}

/**
 * Finds the subject of a photo, person or thing, on a grid [w] × [h] in the photo's shape. Two models look: one says what
 * stands out in the photo, the other says what the thing under a point is. Where they agree, what either saw of it
 * counts. Small things are looked at a second time from close up. [people] are the people found around faces
 * (edit/Subject.kt), who are the subject when there are any; [colours] is the photo itself, one colour for each cell.
 */
class Finder(val w: Int, val h: Int, private val eyes: Eyes, private val people: FloatArray? = null, private val colours: IntArray? = null) {
    private val whole = Window(0, 0, w, h)
    private val n = w * h

    /** The photo's subject, or null when nothing stands out: an empty landscape, a sky. */
    fun auto(): FloatArray? {
        val first = eyes.standsOut(whole)
        val b = on(first); val area = b.count { it } / n.toFloat()
        val sure = if (area == 0f) 0f else { var s = 0.0; for (i in 0 until n) if (b[i]) s += first[i]; (s / (area * n)).toFloat() }
        val m = if (area < LEAST || (area < SMALL && sure < SURE)) null else {
            val (seen, part) = closer(tidy(first)); val at = Cells.deepest(on(seen), w, h)
            tidy(personOf(joined(seen, under(part ?: whole, at))))
        }
        val p = people?.let { tidy(it, PEOPLE) }?.takeIf { on(it).count { c -> c } >= Subject.MIN_CELLS } ?: return m
        if (m == null) return p
        // What stands out holds the people, or they hold it (a child on an arm): both. Apart: the people, unless they
        // are passers-by beside something much bigger
        val a = on(m); val c = on(p); var both = 0; var na = 0; var nc = 0
        for (i in 0 until n) { if (a[i] && c[i]) both++; if (a[i]) na++; if (c[i]) nc++ }
        return when { both > .3f * min(na, nc) -> tidy(FloatArray(n) { max(m[it], p[it]) }); nc < .25f * na -> m; else -> p }
    }

    /** The thing at [s]. [known] is the subject already found: a tap on it means all of it. Null when nothing is there. */
    fun tap(s: Spot, known: FloatArray?): FloatArray? {
        val x = (s.x * w).toInt().coerceIn(0, w - 1); val y = (s.y * h).toInt().coerceIn(0, h - 1); val i = y * w + x
        if (known != null && known[i] > .5f) return known
        people?.let { p -> if (p[i] > .5f) return tidy(piece(p, i)) }
        var m = under(whole, i); val b = on(m)
        if (b.count { it } < 20) return null
        window(b)?.let { val z = under(it, i); if (iou(on(z), b) > .4f) m = z }
        return tidy(personOf(if (m[i] > .5f) piece(m, i) else m))
    }

    /** What the user drew [loop] round. Always something: when neither model sees a thing in it, all that is in it. */
    fun circled(loop: List<Spot>): FloatArray? {
        val ins = Cells.within(loop, w, h); val all = ins.count { it }
        if (all < 12) return null
        val r = max(2f, .04f * sqrt(all.toFloat())); val d = Connect.distance(BooleanArray(n) { !ins[it] }, w, h)
        val near = BooleanArray(n) { d[it] <= 3 * r }                                 // a hand's loop may cut a corner
        val part = around(ins, .15f, 0f)
        fun held(m: FloatArray) = FloatArray(n) { if (near[it]) m[it] else 0f }
        val out = held(place(eyes.standsOut(part), part))
        var got = if (on(out).count { it } > PART * all) out else null
        // Then point after point inside the loop that nothing has claimed yet: what is there counts when it is a thing
        // that keeps to the loop. What is behind it spills out of the loop, runs along it, or has the colours of what is
        // just outside it: grass, sky, snow
        val deep = Connect.distance(ins, w, h); val rim = BooleanArray(n) { ins[it] && (deep[it] <= 3 * r || (it % w).let { x -> min(x, w - 1 - x) } < r || (it / w).let { y -> min(y, h - 1 - y) } < r) }
        val wide = around(ins, .5f, 0f); val behind = colours?.let { c -> Tally(c) { i -> !near[i] && i % w in wide.l until wide.r && i / w in wide.t until wide.b } }
        val tried = BooleanArray(n)
        for (k in 0 until POINTS) {
            val left = BooleanArray(n) { ins[it] && !tried[it] && (k == 0 && (got == null || got!![it] > .5f) || k > 0 && (got == null || got!![it] <= .5f)) }
            if (left.count { it } < PART * all) { if (k == 0) continue else break }
            val at = Cells.deepest(left, w, h); val t = under(part, at); val b = on(t); val size = b.count { it }; var inside = 0; var along = 0; var fresh = 0
            fun adds(i: Int) = b[i] && near[i] && (got == null || got!![i] <= .5f)
            for (i in 0 until n) if (b[i]) { if (near[i]) inside++; if (rim[i]) along++; if (adds(i)) fresh++ }
            val thing = k == 0 || along / r < ALONG * sqrt(size.toFloat()) && fresh > 9 && (colours == null || behind == null || Tally(colours, ::adds).shared(behind) < SAME)
            if (size > PART * all && inside > KEEPS * size && thing) { val add = held(t); got = got?.let { g -> FloatArray(n) { max(g[it], add[it]) } } ?: add }
            val spent = max(3, (.12f * sqrt(all.toFloat())).roundToInt())
            for (i in 0 until n) if (b[i] || (i % w - at % w).let { it * it } + (i / w - at / w).let { it * it } <= spent * spent) tried[i] = true
        }
        people?.let { p -> val b = on(p); var c = 0; var i2 = 0; for (i in 0 until n) if (b[i]) { c++; if (near[i]) i2++ }; if (i2 > PART * all && i2 > .6f * c) { val add = held(p); got = got?.let { g -> FloatArray(n) { max(g[it], add[it]) } } ?: add } }
        return got?.let { tidy(personOf(it, near)) } ?: FloatArray(n) { if (ins[it]) 1f else 0f }
    }

    // ---------------------------------------------------------------- the steps

    private fun on(m: FloatArray) = BooleanArray(n) { m[it] > .5f }

    private fun place(a: FloatArray, p: Window) = FloatArray(n).also { o -> for (y in 0 until p.h) a.copyInto(o, (p.t + y) * w + p.l, y * p.w, (y + 1) * p.w) }

    private fun under(p: Window, cell: Int) = place(eyes.under(p, (cell % w + .5f - p.l) / p.w, (cell / w + .5f - p.t) / p.h), p)

    /** A closer look at what was found where it is small in the photo; kept when it shows the same thing. */
    private fun closer(m: FloatArray): Pair<FloatArray, Window?> {
        val b = on(m); val p = window(b) ?: return m to null; val z = place(eyes.standsOut(p), p)
        return (if (iou(on(z), b) > .55f) z else m) to p
    }

    /** The two agree on what the thing is: what either saw of it is it. */
    private fun joined(m: FloatArray, t: FloatArray): FloatArray {
        var both = 0; var nm = 0; var nt = 0
        for (i in 0 until n) { val a = m[i] > .5f; val b = t[i] > .5f; if (a) nm++; if (b) nt++; if (a && b) both++ }
        return if (nt > .3f * nm && both > .75f * nt) FloatArray(n) { max(m[it], t[it]) } else m
    }

    /**
     * When what was found is part of a person whose face can't be seen (legs beside a dog, a back), all of that person
     * joins it. The segmenter must be sure: it is nearly so about a walrus. A [loop] may cut through someone: all of them
     * counts when most of them is in it, and none of them otherwise.
     */
    private fun personOf(m: FloatArray, loop: BooleanArray? = null): FloatArray {
        val b = on(m); val size = b.count { it }; if (size == 0) return m
        var l = w; var t = h; var r = 0; var e = 0
        for (i in 0 until n) if (b[i] || loop != null && loop[i]) { val x = i % w; val y = i / w; l = min(l, x); r = max(r, x + 1); t = min(t, y); e = max(e, y + 1) }
        val s = min(max(max(r - l, e - t) * (if (loop == null) 1.8f else 1.3f), .35f * max(w, h)), max(w, h).toFloat())
        val x0 = ((l + r) / 2f - s / 2).coerceIn(0f, max(0f, w - s)).toInt(); val y0 = ((t + e) / 2f - s / 2).coerceIn(0f, max(0f, h - s)).toInt()
        val part = Window(x0, y0, min(w, (x0 + s).toInt()), min(h, (y0 + s).toInt()))
        val p = place(eyes.person(part), part); val c = on(p); var all = 0; var both = 0; var sure = 0.0
        for (i in 0 until n) if (c[i]) { all++; sure += p[i]; if (b[i]) both++ }
        if (all == 0 || sure / all < (if (loop == null) PERSON else CIRCLED) || both < (if (loop == null) .4f else .25f) * size || all > 3 * size) return m
        // All that touches it, or nearly: an arm behind the dog is a piece of its own
        val far = Connect.distance(BooleanArray(n) { !b[it] }, w, h); val by = .04f * sqrt(size.toFloat())
        val (lab, sizes) = Cells.pieces(c, w, h); val touches = IntArray(sizes.size); val held = IntArray(sizes.size)
        for (i in 0 until n) if (c[i]) { if (far[i] <= 3 * by) touches[lab[i]]++; if (loop == null || loop[i]) held[lab[i]]++ }
        return FloatArray(n) { i -> if (c[i] && touches[lab[i]] > .02f * sizes[lab[i]] && held[lab[i]] > .5f * sizes[lab[i]]) max(m[i], p[i]) else m[i] }
    }

    /** The part of the photo to look at again: the thing's box with room round it. Null when that is most of the photo. */
    private fun window(b: BooleanArray): Window? = around(b, .18f, .3f * max(w, h)).takeIf { it.w * it.h <= .7f * n }

    private fun around(b: BooleanArray, grow: Float, least: Float): Window {
        var l = w; var t = h; var r = 0; var e = 0
        for (i in 0 until n) if (b[i]) { val x = i % w; val y = i / w; l = min(l, x); r = max(r, x + 1); t = min(t, y); e = max(e, y + 1) }
        if (r == 0) return whole
        val cx = (l + r) / 2f; val cy = (t + e) / 2f; val ww = max((r - l) * (1 + 2 * grow), least) / 2; val hh = max((e - t) * (1 + 2 * grow), least) / 2
        return Window(max(0, (cx - ww).toInt()), max(0, (cy - hh).toInt()), min(w, ceil(cx + ww).toInt()), min(h, ceil(cy + hh).toInt()))
    }

    private fun iou(a: BooleanArray, b: BooleanArray): Float { var i = 0; var u = 0; for (k in 0 until n) { if (a[k] && b[k]) i++; if (a[k] || b[k]) u++ }; return i / max(1, u).toFloat() }

    /** [m] with only the piece that holds [cell] above half. */
    private fun piece(m: FloatArray, cell: Int): FloatArray { val (lab, _) = Cells.pieces(on(m), w, h); return FloatArray(n) { if (lab[it] == lab[cell] || m[it] <= .5f) m[it] else 0f } }

    /** Without specks: pieces smaller than [share] of the largest go, and small holes are filled, unless it is sure of them: the gap between an arm and a waist is background. */
    private fun tidy(m: FloatArray, share: Float = .03f): FloatArray {
        val b = on(m); val (lab, size) = Cells.pieces(b, w, h); val big = size.maxOrNull() ?: return FloatArray(n)
        val o = FloatArray(n) { if (lab[it] >= 0 && size[lab[it]] < share * big) 0f else m[it] }
        val (hole, wide) = Cells.pieces(BooleanArray(n) { o[it] <= .5f }, w, h)
        val seen = FloatArray(wide.size); for (i in 0 until n) if (hole[i] >= 0) seen[hole[i]] += m[i]
        for (i in 0 until n) { val k = hole[i]; if (k >= 0 && wide[k] < .01f * big && (wide[k] < GAP * big || seen[k] > UNSURE * wide[k])) o[i] = 1f }
        return o
    }

    private companion object {
        /** Less of the photo than this is a speck. */
        const val LEAST = .0015f
        /** Something smaller than this must be seen surely, or it is a bright patch of a landscape. */
        const val SMALL = .05f
        const val SURE = .8f
        /** A hole this small, or one the models are this unsure of, is filled. */
        const val GAP = .0012f
        const val UNSURE = .2f
        /** People much smaller than the largest are passers-by. */
        const val PEOPLE = .3f
        /** How sure the segmenter is of a real person, on average. */
        const val PERSON = .86f
        const val CIRCLED = .8f
        /** In a loop: a thing fills this much of it at least, and this much of the thing keeps to it. */
        const val PART = .06f
        const val KEEPS = .82f
        const val POINTS = 7
        /** What runs along the loop for longer than this, against its own size, is behind the thing; so is what shares this much of its colours with what is outside. */
        const val ALONG = 1.4f
        const val SAME = .37f
    }
}

/** How often each colour comes up among the cells [take] picks, blurred a little so that near colours count as the same. */
internal class Tally(colours: IntArray, take: (Int) -> Boolean) {
    private val share = FloatArray(12 * 32 * 32)

    init {
        val raw = FloatArray(share.size); var n = 0
        for (i in colours.indices) if (take(i)) { raw[bin(colours[i])]++; n++ }
        if (n > 0) for (i in raw.indices) if (raw[i] > 0f) {
            val l = i / 1024; val a = i / 32 % 32; val b = i % 32
            for (dl in -1..1) for (da in -1..1) for (db in -1..1) if (l + dl in 0..11 && a + da in 0..31 && b + db in 0..31)
                share[(l + dl) * 1024 + (a + da) * 32 + b + db] += raw[i] / n * (if (dl == 0) .5f else .25f) * (if (da == 0) .52f else .24f) * (if (db == 0) .52f else .24f)
        }
    }

    /** 0 when the two have no colour in common, 1 when they are alike. */
    fun shared(o: Tally): Float { var s = 0f; for (i in share.indices) s += min(share[i], o.share[i]); return s }

    private fun bin(c: Int): Int {
        fun lin(v: Int): Double { val x = v / 255.0; return if (x <= .04045) x / 12.92 else Math.pow((x + .055) / 1.055, 2.4) }
        fun f(t: Double) = if (t > .008856) Math.cbrt(t) else 7.787 * t + 16 / 116.0
        val r = lin(c shr 16 and 255); val g = lin(c shr 8 and 255); val b = lin(c and 255)
        val x = f((.412453 * r + .35758 * g + .180423 * b) / .950456); val y = f(.212671 * r + .71516 * g + .072169 * b); val z = f((.019334 * r + .119193 * g + .950227 * b) / 1.088754)
        val l = (116 * y - 16) * 2.55; val aa = 500 * (x - y) + 128; val bb = 200 * (y - z) + 128
        return (l / 22).toInt().coerceIn(0, 11) * 1024 + (aa / 8).toInt().coerceIn(0, 31) * 32 + (bb / 8).toInt().coerceIn(0, 31)
    }
}

/** Sums over grids of cells. */
internal object Cells {
    /** The pieces [a] falls into, side by side: each cell's piece, −1 outside, and how many cells each has. */
    fun pieces(a: BooleanArray, w: Int, h: Int): Pair<IntArray, List<Int>> {
        val lab = IntArray(w * h) { -1 }; val size = ArrayList<Int>(); val q = IntArray(w * h)
        for (s in 0 until w * h) {
            if (!a[s] || lab[s] >= 0) continue
            val k = size.size; var head = 0; var tail = 0; lab[s] = k; q[tail++] = s
            while (head < tail) {
                val i = q[head++]; val x = i % w
                if (x > 0 && a[i - 1] && lab[i - 1] < 0) { lab[i - 1] = k; q[tail++] = i - 1 }
                if (x < w - 1 && a[i + 1] && lab[i + 1] < 0) { lab[i + 1] = k; q[tail++] = i + 1 }
                if (i >= w && a[i - w] && lab[i - w] < 0) { lab[i - w] = k; q[tail++] = i - w }
                if (i < w * (h - 1) && a[i + w] && lab[i + w] < 0) { lab[i + w] = k; q[tail++] = i + w }
            }
            size += tail
        }
        return lab to size
    }

    /** The cell of [a] furthest from everything outside it, the photo's edge included. */
    fun deepest(a: BooleanArray, w: Int, h: Int): Int {
        val d = Connect.distance(a, w, h); var best = -1; var at = (h / 2) * w + w / 2
        for (i in 0 until w * h) { if (!a[i]) continue; val x = i % w; val y = i / w; val v = min(d[i], 3 * min(min(x, w - 1 - x), min(y, h - 1 - y)) + 3); if (v > best) { best = v; at = i } }
        return at
    }

    /** The cells whose middle lies within the closed line through [loop]. */
    fun within(loop: List<Spot>, w: Int, h: Int): BooleanArray {
        val o = BooleanArray(w * h); if (loop.size < 3) return o
        for (y in 0 until h) {
            val v = (y + .5f) / h; val cross = ArrayList<Float>()
            for (i in loop.indices) { val a = loop[i]; val b = loop[(i + 1) % loop.size]; if ((a.y <= v) != (b.y <= v)) cross += a.x + (v - a.y) / (b.y - a.y) * (b.x - a.x) }
            cross.sort(); for (k in 0 until cross.size - 1 step 2) for (x in max(0, ceil(cross[k] * w - .5f).toInt())..min(w - 1, (cross[k + 1] * w - .5f).toInt())) o[y * w + x] = true
        }
        return o
    }
}
