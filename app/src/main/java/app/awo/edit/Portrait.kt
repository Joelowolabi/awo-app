package app.awo.edit

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** A point in the upright photo's own 0–1 coordinates, before any crop or turn, so cropping never moves it. */
data class Spot(val x: Float, val y: Float)

/**
 * Portrait blur. A look can carry its [blur] and [depth], but never the [focus], which is each photo's own subject and is found again on every photo the look
 * goes on (data/Previews.kt, Styler). My style never learns it.
 *
 * [blur] runs from 0 to 100, and 0 is off. [focus] is what stays sharp: the whole person or thing there, as deep as it
 * is. While it is null, the subject is the one the app finds (edit/Finder.kt). [loop] is a line drawn round the subject
 * instead of a tap on it. On a photo where no subject can be found, the nearest large area of the depth map stays sharp.
 * [depth], 0–100, is how far into the scene it stays sharp, a lens's depth of field: at 0 only the subject, with the blur
 * strong right behind it; at 100 nearly everything, with only the far end a little soft ([Lens]).
 */
data class Portrait(val blur: Int = 0, val focus: Spot? = null, val depth: Int = DEPTH, val loop: List<Spot>? = null) {
    val isOff get() = blur == 0
    /** Which subject stays sharp. */
    val pick get() = Pick(if (loop == null) focus else null, loop)
    /** Without the subject, which is one photo's own. */
    val anywhere get() = copy(focus = null, loop = null)
    /** How many of its settings are changed: the blur, and the depth when it isn't [DEPTH]. Off counts as none. */
    val changed get() = if (isOff) 0 else if (depth != DEPTH) 2 else 1

    fun toJson(): JSONObject = JSONObject().put("blur", blur).put("depth", depth).apply { 
        focus?.let { put("focus", JSONArray(listOf(it.x.toDouble(), it.y.toDouble()))) }
        loop?.let { l -> put("loop", JSONArray(l.flatMap { listOf(it.x, it.y) }.map { (it * 10000).roundToInt() / 10000.0 })) }
    }

    companion object {
        /** Where Blur opens, as Lightroom's does. */
        const val START = 50
        /** Where Depth starts: the whole subject sharp, and the blur growing evenly from there to the far end. */
        const val DEPTH = 50
        /** The most points a loop keeps. */
        const val LOOP = 64

        /** The line a finger drew, [drawn], as at most [LOOP] points, evenly along it, rounded as the recipe stores them. */
        fun loop(drawn: List<Spot>): List<Spot> {
            fun r(v: Float) = (v.coerceIn(0f, 1f) * 10000).roundToInt() / 10000f
            val k = max(1, (drawn.size + LOOP - 1) / LOOP)
            return drawn.filterIndexed { i, _ -> i % k == 0 }.map { Spot(r(it.x), r(it.y)) }
        }

        /** How much of the photo [loop] goes round, 0–1. */
        fun enclosed(loop: List<Spot>): Float {
            var a = 0f; for (i in loop.indices) { val p = loop[i]; val q = loop[(i + 1) % loop.size]; a += p.x * q.y - q.x * p.y }
            return kotlin.math.abs(a) / 2
        }

        fun fromJson(o: JSONObject?): Portrait {
            if (o == null) return Portrait()
            val blur = o.optDouble("blur", 0.0).takeIf { it.isFinite() }?.let { Math.round(it).toInt().coerceIn(0, 100) } ?: 0
            val depth = o.optDouble("depth", DEPTH.toDouble()).takeIf { it.isFinite() }?.let { Math.round(it).toInt().coerceIn(0, 100) } ?: DEPTH
            val f = o.optJSONArray("focus")
            val focus = if (f != null && f.length() == 2) {
                val x = f.optDouble(0); val y = f.optDouble(1)
                if (x.isFinite() && y.isFinite()) Spot(x.toFloat().coerceIn(0f, 1f), y.toFloat().coerceIn(0f, 1f)) else null
            } else null
            val l = o.optJSONArray("loop")?.let { a -> (0 until a.length() / 2).map { a.optDouble(it * 2) to a.optDouble(it * 2 + 1) } }
                ?.takeIf { it.size in 3..LOOP && it.all { (x, y) -> x.isFinite() && y.isFinite() } }?.map { (x, y) -> Spot(x.toFloat().coerceIn(0f, 1f), y.toFloat().coerceIn(0f, 1f)) }
            return Portrait(blur, focus, depth, l)
        }
    }
}

/** How a photo's depth is spread: the far and near ends of its inverse depth, 0–1, without the last 2 % either way. */
data class DepthStats(val far: Float, val near: Float) {
    /** Never zero, so a flat map can't divide by nothing. */
    val spread get() = max(.05f, near - far)
}

/** A range of inverse depth, 0–1: how far and how near the subject reaches, and [at], the depth where it was tapped. */
data class Span(val lo: Float, val hi: Float, val at: Float = (lo + hi) / 2) {
    val mid get() = (lo + hi) / 2
    val half get() = (hi - lo) / 2

    companion object {
        fun at(d: Float) = Span(d, d, d)
    }
}

/**
 * The thin-lens rule. A lens focused on inverse depth [focus] spreads a point at inverse depth d into a disc whose
 * diameter grows with |1/s − 1/S|, so the radius in output pixels is [kappa] · max(0, |d − focus| − [band] − [slack]),
 * and no wider than [cap]. [band] keeps the whole subject sharp, not only the tip of the nose. [slack] is how much
 * further the scene around it is sharp too. The shaders say the same (engine/PortraitShaders.kt, cocOf).
 */
data class Lens(val focus: Float, val band: Float, val kappa: Float, val spread: Float, val slack: Float = 0f, val cap: Float = Float.MAX_VALUE) {
    fun radius(d: Float) = min(cap, kappa * max(0f, abs(d - focus) - band - slack))
    /** The widest blur anywhere on the map. */
    val widest get() = radius(0f).coerceAtLeast(radius(1f))
    /** Beyond [band], how much further still counts as the subject when the matte is made. */
    val subject get() = band + .15f * spread

    companion object {
        /** At Blur 100 and [Portrait.DEPTH], the far end of the photo blurs by this share of the photo's long side. */
        const val WIDEST = .025f
        /** The sharp band, as a share of the photo's depth. */
        const val BAND = .07f

        /**
         * The lens for a photo whose depth is spread as [stats], focused on [focus], at [blur] 0–100. [longEdge] is the
         * uncropped photo's long side in output pixels, so the preview, a 12 MP save and a 50 MP save look the same.
         * The far end of every photo reaches the same blur at the same setting, whatever its depth map's own scale.
         */
        fun of(stats: DepthStats, focus: Float, blur: Int, longEdge: Float): Lens = of(stats, Span.at(focus), blur, Portrait.DEPTH, longEdge)

        /**
         * The lens that keeps the subject [span] sharp, front to back, at every [depth]. Depth is a lens's depth of field:
         * - at [Portrait.DEPTH] the blur grows evenly from the subject to the far end of the photo;
         * - below that it comes on sooner, [SOONER] times as fast at 0, and goes further, by [MORE] at 0: the subject alone
         *   is sharp, as with a fast lens wide open;
         * - above it the sharp zone walks back into the scene, by [DEEP] of the way to the far end at 100, and what is
         *   left beyond it blurs by its distance from there: the far end softens less and less, as with a lens stopped down.
         * The blur is never scaled up again as the zone widens: the far end would always blur the same, and Depth could
         * hardly be seen. A whole person tapped on the hip stays whole at Depth 0 too.
         */
        fun of(stats: DepthStats, span: Span, blur: Int, depth: Int, longEdge: Float): Lens {
            val s = stats.spread; val band = span.half + BAND * s; val focus = span.mid
            val reach = max(max(focus - stats.far, stats.near - focus) - band, .25f * s)
            val t = depth.coerceIn(0, 100) / Portrait.DEPTH.toFloat(); val less = max(0f, 1f - t); val more = max(0f, t - 1f)
            val far = blur.coerceIn(0, 100) / 100f * WIDEST * longEdge
            return Lens(focus.coerceIn(0f, 1f), band, far / reach * SOONER.pow(less), s, DEEP * more.pow(SLOW) * reach, if (less > 0f) far * (1f + MORE * less) else Float.MAX_VALUE)
        }

        /** The lens for a photo cut round its subject (edit/Cut.kt): the subject is one depth, [Cut.FOCUS]. Depth works as above. */
        fun cut(blur: Int, depth: Int, longEdge: Float): Lens =
            of(DepthStats(Cut.FOCUS - Cut.REACH, Cut.FOCUS), Span.at(Cut.FOCUS), blur, depth, longEdge)

        /** At Depth 0, how many times as fast the blur comes on. */
        const val SOONER = 3f
        /** At Depth 0, how much wider the widest blur is. */
        const val MORE = .4f
        /** At Depth 100, how much of the way to the far end is sharp. */
        const val DEEP = .92f
        /** How the zone gets there: slowly at first, for most of what is behind a subject isn't far behind it, and the last quarter of the slider had little left to do. */
        const val SLOW = 1.5f
    }
}

/**
 * Keeps only the parts of a matte that hang together with the subject. Hair hangs from the head; a speck of busy
 * background that merely looks like hair floats on its own (measured in section 3.5 of the research).
 */
object Connect {
    /**
     * Wider than twice this, at the matte's size, a patch is one the depth map sees for itself: a third of a percent of
     * the long side, or 5 px at 1536.
     */
    const val THIN = 5f / 1536

    /**
     * [alpha] and [sure] are w × h, 0–255. Returns 255 where a pixel belongs to a piece, of pixels with alpha above
     * [floor] or sure, that touches a sure pixel (eight neighbours count), grown by one pixel; 0 elsewhere.
     *
     * [depth], when given, is how much of each pixel the depth map alone counts as the subject, 0–255. The colours can
     * overrule it only for what is too thin for the depth map to see, hair and the like: where they claim a patch wider
     * than that against the depth (a grey rock behind a grey coat), the depth's own say is kept there, as a factor
     * below 255.
     */
    fun keep(alpha: ByteArray, sure: ByteArray, w: Int, h: Int, floor: Int = 38, depth: ByteArray? = null): ByteArray {
        require(alpha.size == w * h && sure.size == w * h && (depth == null || depth.size == w * h))
        val thick = depth?.let { d ->
            val claimed = BooleanArray(w * h) { (alpha[it].toInt() and 255) > floor && (d[it].toInt() and 255) < 128 && (sure[it].toInt() and 255) <= 127 }
            opened(claimed, w, h, max(1, Math.round(max(w, h) * THIN)))
        }
        val a = if (thick == null) alpha else ByteArray(w * h) { if (thick[it]) min(alpha[it].toInt() and 255, depth!![it].toInt() and 255).toByte() else alpha[it] }
        val inside = BooleanArray(w * h) { (a[it].toInt() and 255) > floor || (sure[it].toInt() and 255) > 127 }
        val seen = BooleanArray(w * h)
        val queue = IntArray(w * h); var head = 0; var tail = 0
        for (i in 0 until w * h) if ((sure[i].toInt() and 255) > 127) { seen[i] = true; queue[tail++] = i }
        while (head < tail) {
            val i = queue[head++]; val x = i % w; val y = i / w
            for (dy in -1..1) for (dx in -1..1) {
                val nx = x + dx; val ny = y + dy
                if (nx < 0 || ny < 0 || nx >= w || ny >= h) continue
                val j = ny * w + nx
                if (!seen[j] && inside[j]) { seen[j] = true; queue[tail++] = j }
            }
        }
        // One pixel more each way, so a strand thinner than a pixel here isn't cut where the photo is larger
        val out = ByteArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            var on = false
            for (dy in -1..1) { val ny = y + dy; if (ny < 0 || ny >= h) continue; for (dx in -1..1) { val nx = x + dx; if (nx in 0 until w && seen[ny * w + nx]) { on = true; break } }; if (on) break }
            if (on) out[y * w + x] = 255.toByte()
        }
        if (thick != null) for (i in 0 until w * h) if (thick[i] && out[i] != 0.toByte()) {
            val al = alpha[i].toInt() and 255
            if (al > 0) out[i] = (255 * min(1f, (depth!![i].toInt() and 255) / al.toFloat())).roundToInt().toByte()
        }
        return out
    }

    /** What survives shrinking [mask] by [r] pixels and growing it back: the parts at least 2r + 1 wide. */
    fun opened(mask: BooleanArray, w: Int, h: Int, r: Int): BooleanArray {
        val core = distance(mask, w, h).let { d -> BooleanArray(w * h) { d[it] > 3 * r } }
        if (core.none { it }) return BooleanArray(w * h)
        val d = distance(BooleanArray(w * h) { !core[it] }, w, h)
        return BooleanArray(w * h) { mask[it] && d[it] <= 3 * r }
    }

    /** Chamfer (3, 4) distance, in thirds of a pixel, from the nearest pixel where [mask] is false. */
    internal fun distance(mask: BooleanArray, w: Int, h: Int): IntArray {
        val big = Int.MAX_VALUE / 2; val d = IntArray(w * h) { if (mask[it]) big else 0 }
        for (y in 0 until h) for (x in 0 until w) {
            val i = y * w + x; if (d[i] == 0) continue; var m = d[i]
            if (x > 0) m = min(m, d[i - 1] + 3)
            if (y > 0) { m = min(m, d[i - w] + 3); if (x > 0) m = min(m, d[i - w - 1] + 4); if (x < w - 1) m = min(m, d[i - w + 1] + 4) }
            d[i] = m
        }
        for (y in h - 1 downTo 0) for (x in w - 1 downTo 0) {
            val i = y * w + x; if (d[i] == 0) continue; var m = d[i]
            if (x < w - 1) m = min(m, d[i + 1] + 3)
            if (y < h - 1) { m = min(m, d[i + w] + 3); if (x < w - 1) m = min(m, d[i + w + 1] + 4); if (x > 0) m = min(m, d[i + w - 1] + 4) }
            d[i] = m
        }
        return d
    }
}

/**
 * A photo's depth map, upright like the decoded photo. [near] is inverse depth, 0–255 with 255 nearest; [confidence]
 * is how sure the camera was, 0–255, when it saved one. [estimated] maps were worked out on the phone by the depth
 * model, for a photo the camera saved without one.
 */
class DepthMap(val w: Int, val h: Int, val near: ByteArray, val confidence: ByteArray? = null, val estimated: Boolean = false) {

    init { require(w > 0 && h > 0 && near.size == w * h && (confidence == null || confidence.size == w * h)) }

    private val histogram: IntArray by lazy { IntArray(256).also { h -> for (b in near) h[b.toInt() and 255]++ } }

    val stats: DepthStats by lazy {
        val n = w * h; var lo = -1; var hi = 255; var s = 0
        for (i in 0..255) { s += histogram[i]; if (lo < 0 && s > n * .02f) lo = i; if (s >= n * .98f) { hi = i; break } }
        DepthStats(max(lo, 0) / 255f, hi / 255f)
    }

    /** The inverse depth around [at] (0–1 of the upright photo): the median within a square [r] of the long side wide. */
    fun at(at: Spot, r: Float = .015f): Float {
        val reach = max(1, Math.round(r * max(w, h)))
        val cx = (at.x * w).toInt().coerceIn(0, w - 1); val cy = (at.y * h).toInt().coerceIn(0, h - 1)
        val count = IntArray(256); var n = 0
        for (y in max(0, cy - reach)..min(h - 1, cy + reach)) for (x in max(0, cx - reach)..min(w - 1, cx + reach)) { count[near[y * w + x].toInt() and 255]++; n++ }
        var s = 0
        for (i in 0..255) { s += count[i]; if (s * 2 >= n) return i / 255f }
        return .5f
    }

    /** [nearest], worked out once. */
    val auto: Spot by lazy { nearest() }

    private var spanFor: Pair<Spot, Subject?>? = null
    private var spanWas: Span? = null

    /**
     * How far the subject at [at] reaches in depth, front to back, so that a tap anywhere on it keeps all of it sharp:
     * a tap on the hip keeps the face too. A person in [subject] is taken whole, with the depth of every part of them.
     * Anything else grows out from the tap through small steps of depth only ([STEP]), and no further than [GROW] of the
     * photo's depth from where it was tapped, so it stops where the thing does and not along the floor it stands on.
     */
    @Synchronized
    fun span(at: Spot, subject: Subject? = null): Span {
        val key = at to subject
        if (key == spanFor) spanWas?.let { return it }
        val d0 = at(at)
        val s = subject?.piece(at)?.let { spanOf(it, subject.w, subject.h, d0) } ?: grown(at, d0)
        spanFor = key; spanWas = s
        return s
    }

    /** The depth a person reaches, from the cells of [piece] ([sw] × [sh]) away from its edge, where depth and background mix. */
    private fun spanOf(piece: BooleanArray, sw: Int, sh: Int, d0: Float): Span? {
        fun core(gx: Int, gy: Int, r: Int): Boolean {
            for (y in gy - r..gy + r) for (x in gx - r..gx + r) if (x < 0 || y < 0 || x >= sw || y >= sh || !piece[y * sw + x]) return false
            return true
        }
        for (r in intArrayOf(2, 0)) {
            val count = IntArray(256); var n = 0
            for (gy in 0 until sh) for (gx in 0 until sw) {
                if (!piece[gy * sw + gx] || (r > 0 && !core(gx, gy, r))) continue
                val x = ((gx + .5f) / sw * w).toInt().coerceIn(0, w - 1); val y = ((gy + .5f) / sh * h).toInt().coerceIn(0, h - 1)
                count[near[y * w + x].toInt() and 255]++; n++
            }
            if (n < MIN_CELLS) continue
            return Span(min(share(count, n, EDGE), d0), max(share(count, n, 1 - EDGE), d0), d0)
        }
        return null
    }

    /** The thing at [at], grown out over a coarse grid through small steps of depth. */
    private fun grown(at: Spot, d0: Float): Span {
        val k = max(1, (max(w, h) + GRID - 1) / GRID); val gw = (w + k - 1) / k; val gh = (h + k - 1) / k
        val sum = IntArray(gw * gh); val cnt = IntArray(gw * gh)
        for (y in 0 until h) for (x in 0 until w) { val c = (y / k) * gw + x / k; sum[c] += near[y * w + x].toInt() and 255; cnt[c]++ }
        val mean = FloatArray(gw * gh) { sum[it] / max(1, cnt[it]) / 255f }
        val seed = (at.y * gh).toInt().coerceIn(0, gh - 1) * gw + (at.x * gw).toInt().coerceIn(0, gw - 1)
        val limit = GROW * stats.spread
        val seen = BooleanArray(gw * gh); val queue = IntArray(gw * gh); var head = 0; var tail = 0
        seen[seed] = true; queue[tail++] = seed
        while (head < tail) {
            val c = queue[head++]; val cx = c % gw; val cy = c / gw
            for ((nx, ny) in arrayOf(cx - 1 to cy, cx + 1 to cy, cx to cy - 1, cx to cy + 1)) {
                if (nx < 0 || ny < 0 || nx >= gw || ny >= gh) continue
                val q = ny * gw + nx
                if (!seen[q] && abs(mean[q] - mean[c]) <= STEP && abs(mean[q] - d0) <= limit) { seen[q] = true; queue[tail++] = q }
            }
        }
        val count = IntArray(256); for (i in 0 until tail) count[(mean[queue[i]] * 255).roundToInt().coerceIn(0, 255)]++
        return Span(min(share(count, tail, EDGE), d0), max(share(count, tail, 1 - EDGE), d0), d0)
    }

    /** The value below which [p] of the [n] counted in [count] lie, 0–1. */
    private fun share(count: IntArray, n: Int, p: Float): Float {
        var s = 0; val want = p * n
        for (i in 0..255) { s += count[i]; if (s >= want) return i / 255f }
        return 1f
    }

    /**
     * Where to focus when nothing says otherwise: the nearest large area. The map is split in two at the level that
     * best separates near from far (Otsu's method). The near part falls into pieces (a person, a leaf at the edge, the
     * floor); the piece that is largest and nearest the middle wins, and the focus is the point deepest inside it, so
     * the depth read around it is the piece's own and not its edge's.
     */
    fun nearest(): Spot {
        val n = (w * h).toDouble(); var all = 0.0
        for (i in 0..255) all += i * histogram[i].toDouble()
        var best = -1.0; var cut = 128; var below = 0.0; var count = 0.0
        for (t in 0..254) {
            count += histogram[t]; below += t * histogram[t].toDouble()
            if (count == 0.0 || count == n) continue
            val m0 = below / count; val m1 = (all - below) / (n - count)
            val between = count * (n - count) * (m0 - m1) * (m0 - m1)
            if (between > best) { best = between; cut = t }
        }
        // A coarse grid is enough to find the pieces, and keeps this quick on a 1440 × 1080 map
        val k = max(1, (max(w, h) + GRID - 1) / GRID); val gw = (w + k - 1) / k; val gh = (h + k - 1) / k
        val sum = IntArray(gw * gh); val cnt = IntArray(gw * gh)
        for (y in 0 until h) for (x in 0 until w) { val c = (y / k) * gw + x / k; sum[c] += near[y * w + x].toInt() and 255; cnt[c]++ }
        val inside = BooleanArray(gw * gh) { sum[it] > cut * cnt[it] }
        val piece = IntArray(gw * gh) { -1 }; val score = ArrayList<Double>(); val queue = IntArray(gw * gh)
        for (s in 0 until gw * gh) {
            if (!inside[s] || piece[s] >= 0) continue
            val id = score.size; var head = 0; var tail = 0; var sc = 0.0
            queue[tail++] = s; piece[s] = id
            while (head < tail) {
                val c = queue[head++]; val cx = c % gw; val cy = c / gw
                val dx = (cx + .5) / gw - .5; val dy = (cy + .5) / gh - .5
                sc += exp(-(dx * dx + dy * dy) / (2 * CENTRE * CENTRE))          // size, counted more in the middle
                for ((nx, ny) in arrayOf(cx - 1 to cy, cx + 1 to cy, cx to cy - 1, cx to cy + 1)) {
                    if (nx < 0 || ny < 0 || nx >= gw || ny >= gh) continue
                    val q = ny * gw + nx; if (inside[q] && piece[q] < 0) { piece[q] = id; queue[tail++] = q }
                }
            }
            score += sc
        }
        if (score.isEmpty()) return Spot(.5f, .5f)
        val win = score.indices.maxBy { score[it] }
        // How far each cell of the winner is from its edge: the deepest one is the focus
        val far = IntArray(gw * gh) { Int.MAX_VALUE }; var head = 0; var tail = 0
        for (c in 0 until gw * gh) if (piece[c] == win) {
            val cx = c % gw; val cy = c / gw
            val edge = cx == 0 || cy == 0 || cx == gw - 1 || cy == gh - 1 || piece[c - 1] != win || piece[c + 1] != win || piece[c - gw] != win || piece[c + gw] != win
            if (edge) { far[c] = 0; queue[tail++] = c }
        }
        while (head < tail) {
            val c = queue[head++]; val cx = c % gw; val cy = c / gw
            for ((nx, ny) in arrayOf(cx - 1 to cy, cx + 1 to cy, cx to cy - 1, cx to cy + 1)) {
                if (nx < 0 || ny < 0 || nx >= gw || ny >= gh) continue
                val q = ny * gw + nx; if (piece[q] == win && far[q] > far[c] + 1) { far[q] = far[c] + 1; queue[tail++] = q }
            }
        }
        var bc = -1
        for (c in 0 until gw * gh) if (piece[c] == win && (bc < 0 || far[c] > far[bc])) bc = c
        return Spot(((bc % gw + .5) / gw).toFloat(), ((bc / gw + .5) / gh).toFloat())
    }

    /** For the GPU: inverse depth in red, confidence in green. */
    fun rgba(): ByteArray = ByteArray(w * h * 4).also { o ->
        for (i in 0 until w * h) { o[i * 4] = near[i]; o[i * 4 + 1] = confidence?.get(i) ?: 255.toByte(); o[i * 4 + 3] = 255.toByte() }
    }

    companion object {
        /** The coarse grid [nearest] finds the near pieces on, cells along the long side. */
        private const val GRID = 96
        /** How much the middle counts in [nearest]: a piece's cells weigh less the further they are from it. */
        private const val CENTRE = .25
        /** [span] grows a thing through steps of depth no bigger than this between neighbouring cells, 0–1. */
        const val STEP = 3f / 255
        /** ... and no further than this share of the photo's depth from where it was tapped. */
        const val GROW = .2f
        /** The nearest and furthest of a subject's depth not counted, each way, as the edges' mix of subject and background. */
        private const val EDGE = .04f
        /** A person smaller than this many cells on the grid is too small to read their depth from. */
        private const val MIN_CELLS = 12

        /**
         * A map worked out by the depth model (data/DepthModel.kt) for a photo without one. [depth] is the model's
         * w × h output, larger for further, in no particular unit. It is turned into inverse depth and spread over 0–255
         * without the last 1 % either way, like the camera's own maps; what can't be read counts as furthest.
         */
        fun fromModel(w: Int, h: Int, depth: FloatArray, estimated: Boolean = true): DepthMap {
            require(w > 0 && h > 0 && depth.size == w * h)
            val inv = FloatArray(w * h) { val d = depth[it]; if (d.isFinite() && d > 1e-4f) 1f / d else 0f }
            val sample = FloatArray((w * h + 6) / 7) { inv[it * 7] }.also { it.sort() }
            val lo = sample[(sample.size * .01f).toInt()]; val hi = sample[min(sample.size - 1, (sample.size * .99f).toInt())]
            val range = max(hi - lo, 1e-6f)
            return DepthMap(w, h, ByteArray(w * h) { ((inv[it] - lo) / range * 255).roundToInt().coerceIn(0, 255).toByte() }, null, estimated)
        }

        /**
         * A map as the camera stored it: [stored] values with low meaning near, as Pixel cameras write them, and
         * [orientation] the photo's EXIF orientation (1–8), which the decoded photo already has applied.
         */
        fun fromCamera(w: Int, h: Int, stored: ByteArray, confidence: ByteArray?, orientation: Int): DepthMap {
            val inv = ByteArray(stored.size) { (255 - (stored[it].toInt() and 255)).toByte() }
            val (ow, oh, a) = upright(w, h, inv, orientation)
            return DepthMap(ow, oh, a, confidence?.let { upright(w, h, it, orientation).third })
        }

        /** Turns a w × h grid the way EXIF [orientation] says the photo is turned. */
        fun upright(w: Int, h: Int, a: ByteArray, orientation: Int): Triple<Int, Int, ByteArray> {
            val swap = orientation in 5..8
            val ow = if (swap) h else w; val oh = if (swap) w else h
            val out = ByteArray(w * h)
            for (y in 0 until oh) for (x in 0 until ow) {
                // Where this upright pixel was stored
                val sx = when (orientation) { 2, 3 -> w - 1 - x; 5, 6 -> y; 7, 8 -> w - 1 - y; else -> x }
                val sy = when (orientation) { 3, 4 -> h - 1 - y; 5, 8 -> x; 6, 7 -> h - 1 - x; else -> y }
                out[y * ow + x] = a[sy * w + sx]
            }
            return Triple(ow, oh, out)
        }
    }
}

/**
 * Finds the depth map that Pixel cameras keep inside their JPEGs, in Google's container: the photo's XMP lists the items
 * (Primary, GainMap, Depth, Confidence…) with their lengths, and the items follow the photo, in order, at the file's end.
 */
object DepthFile {
    data class Item(val mime: String, val semantic: String, val length: Int, val padding: Int)

    /** The container's items, from the XMP of the photo itself (not from the items, which carry XMP of their own). */
    fun items(file: ByteArray): List<Item> {
        val xmp = xmp(file) ?: return emptyList()
        val out = ArrayList<Item>()
        for (m in ITEM.findAll(xmp)) {
            val body = m.groupValues[1] + " " + m.groupValues[2]
            val f = HashMap<String, String>()
            for (a in ATTR.findAll(body)) f[a.groupValues[1]] = a.groupValues[2]
            for (e in ELEM.findAll(body)) f[e.groupValues[1]] = e.groupValues[2].trim()
            out += Item(f["Mime"].orEmpty(), f["Semantic"].orEmpty(), f["Length"]?.trim()?.toIntOrNull() ?: 0, f["Padding"]?.trim()?.toIntOrNull() ?: 0)
        }
        return out
    }

    /** The bytes of the item called [semantic] ("Depth", "Confidence"), when it is there and is a JPEG. */
    fun item(file: ByteArray, semantic: String): ByteArray? {
        val all = items(file); if (all.none { it.semantic == semantic }) return null
        var end = file.size
        // The first item is the photo itself, whose length the container leaves open; the rest are counted back from the end
        for (it in all.drop(1).asReversed()) {
            if (it.padding < 0) return null
            end -= it.padding
            val start = end - it.length
            if (it.length <= 0 || start < 2) return null
            if (it.semantic == semantic) return if (file[start] == 0xFF.toByte() && file[start + 1] == 0xD8.toByte()) file.copyOfRange(start, end) else null
            end = start
        }
        return null
    }

    /** The photo's XMP: its main packet and any extension packets, read from the segments before the picture data. */
    internal fun xmp(file: ByteArray): String? {
        if (file.size < 4 || file[0] != 0xFF.toByte() || file[1] != 0xD8.toByte()) return null
        val sb = StringBuilder(); var i = 2
        while (i + 4 <= file.size) {
            if (file[i] != 0xFF.toByte()) return sb.toString().ifEmpty { null }
            val marker = file[i + 1].toInt() and 255
            if (marker == 0xD8 || marker in 0xD0..0xD7 || marker == 0x01 || marker == 0xFF) { i += if (marker == 0xFF) 1 else 2; continue }
            if (marker == 0xDA || marker == 0xD9) break
            val len = ((file[i + 2].toInt() and 255) shl 8) or (file[i + 3].toInt() and 255)
            if (len < 2 || i + 2 + len > file.size) break
            if (marker == 0xE1) {
                val start = i + 4; val end = i + 2 + len
                when {
                    starts(file, start, MAIN) -> sb.append(String(file, start + MAIN.size, end - start - MAIN.size, Charsets.UTF_8))
                    starts(file, start, EXT) -> { val body = start + EXT.size + 32 + 8; if (body < end) sb.append(String(file, body, end - body, Charsets.UTF_8)) }
                }
            }
            i += 2 + len
        }
        return sb.toString().ifEmpty { null }
    }

    private fun starts(b: ByteArray, at: Int, p: ByteArray): Boolean { if (at + p.size > b.size) return false; for (k in p.indices) if (b[at + k] != p[k]) return false; return true }

    private val MAIN = "http://ns.adobe.com/xap/1.0/\u0000".toByteArray(Charsets.US_ASCII)
    private val EXT = "http://ns.adobe.com/xmp/extension/\u0000".toByteArray(Charsets.US_ASCII)
    /** One item: its attributes, then any child elements (some writers use those instead). */
    private val ITEM = Regex("<(?:G)?Container:Item\\b((?:[^>\"]|\"[^\"]*\")*?)(?:/>|>(.*?)</(?:G)?Container:Item>)", RegexOption.DOT_MATCHES_ALL)
    private val ATTR = Regex("Item:(\\w+)\\s*=\\s*\"([^\"]*)\"")
    private val ELEM = Regex("<Item:(\\w+)>([^<]*)</Item:\\1>")
}
