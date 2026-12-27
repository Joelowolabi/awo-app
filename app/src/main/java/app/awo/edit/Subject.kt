package app.awo.edit

import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Where the people in a photo are (data/Subjects.kt), on a grid [w] × [h]
 * upright like the photo, each value 0–255: [person] is anything of a person (hair, skin, clothes, what they carry),
 * [skin] the skin of face and body, [hair] the hair, and [face] the face's skin alone.
 *
 * MediaPipe's segmenter finds them in a square around each face ML Kit finds, so a photo without a face has no one in
 * it here. Portrait blur keeps a tapped person whole with it; Skin tone and editing one part of a photo read it too.
 */
class Subject(val w: Int, val h: Int, val person: ByteArray, val skin: ByteArray, val hair: ByteArray, val face: ByteArray) {

    init { require(w > 0 && h > 0 && listOf(person, skin, hair, face).all { it.size == w * h }) }

    private fun cell(at: Spot) = (at.y * h).toInt().coerceIn(0, h - 1) * w + (at.x * w).toInt().coerceIn(0, w - 1)

    /** How surely the point [at] (0–1 of the upright photo) is part of a person, 0–1. */
    fun person(at: Spot) = (person[cell(at)].toInt() and 255) / 255f
    fun skin(at: Spot) = (skin[cell(at)].toInt() and 255) / 255f
    fun hair(at: Spot) = (hair[cell(at)].toInt() and 255) / 255f
    fun face(at: Spot) = (face[cell(at)].toInt() and 255) / 255f

    /** True when nobody was found. */
    val isEmpty: Boolean by lazy { person.none { (it.toInt() and 255) > 127 } }

    /**
     * The person at [at], whole: the connected piece of the grid where [person] is above half, holding [at] or the
     * nearest such cell within [reach] of the long side. Null when no one is that close.
     */
    fun piece(at: Spot, reach: Float = .02f): BooleanArray? {
        val inside = BooleanArray(w * h) { (person[it].toInt() and 255) > 127 }
        val cx = (at.x * w).toInt().coerceIn(0, w - 1); val cy = (at.y * h).toInt().coerceIn(0, h - 1)
        val r = max(1, (reach * max(w, h)).roundToInt())
        var seed = -1; var best = Int.MAX_VALUE
        for (y in max(0, cy - r)..min(h - 1, cy + r)) for (x in max(0, cx - r)..min(w - 1, cx + r)) {
            val d = (x - cx) * (x - cx) + (y - cy) * (y - cy)
            if (inside[y * w + x] && d < best && d <= r * r) { best = d; seed = y * w + x }
        }
        if (seed < 0) return null
        val out = BooleanArray(w * h); val queue = IntArray(w * h); var head = 0; var tail = 0
        out[seed] = true; queue[tail++] = seed
        while (head < tail) {
            val i = queue[head++]; val x = i % w; val y = i / w
            if (x > 0 && inside[i - 1] && !out[i - 1]) { out[i - 1] = true; queue[tail++] = i - 1 }
            if (x < w - 1 && inside[i + 1] && !out[i + 1]) { out[i + 1] = true; queue[tail++] = i + 1 }
            if (y > 0 && inside[i - w] && !out[i - w]) { out[i - w] = true; queue[tail++] = i - w }
            if (y < h - 1 && inside[i + w] && !out[i + w]) { out[i + w] = true; queue[tail++] = i + w }
        }
        return out
    }

    /**
     * [piece] at [at], shrunk by [cells] all round so that it stays inside the person, whose edge the segmenter draws
     * coarsely: 255 inside, 0 outside, for the GPU. A person cut by the photo's edge stays whole there. Null when no one
     * is at [at].
     */
    fun core(at: Spot, cells: Int = 2): ByteArray? {
        var m = piece(at) ?: return null
        repeat(cells) {
            val was = m
            m = BooleanArray(w * h) { i ->
                val x = i % w; val y = i / w
                was[i] && (x == 0 || was[i - 1]) && (x == w - 1 || was[i + 1]) && (y == 0 || was[i - w]) && (y == h - 1 || was[i + w])
            }
        }
        return ByteArray(w * h) { if (m[it]) 255.toByte() else 0 }
    }

    /**
     * Where to focus first when no face was found to focus on: the largest person, at the cell of theirs nearest their
     * middle (arms held out leave the middle on them still). Null when nobody is here.
     */
    fun middle(): Spot? {
        val inside = BooleanArray(w * h) { (person[it].toInt() and 255) > 127 }
        val seen = BooleanArray(w * h); val queue = IntArray(w * h)
        var best: IntArray? = null; var bestN = 0
        for (s in 0 until w * h) {
            if (!inside[s] || seen[s]) continue
            var head = 0; var tail = 0; seen[s] = true; queue[tail++] = s
            while (head < tail) {
                val i = queue[head++]; val x = i % w; val y = i / w
                if (x > 0 && inside[i - 1] && !seen[i - 1]) { seen[i - 1] = true; queue[tail++] = i - 1 }
                if (x < w - 1 && inside[i + 1] && !seen[i + 1]) { seen[i + 1] = true; queue[tail++] = i + 1 }
                if (y > 0 && inside[i - w] && !seen[i - w]) { seen[i - w] = true; queue[tail++] = i - w }
                if (y < h - 1 && inside[i + w] && !seen[i + w]) { seen[i + w] = true; queue[tail++] = i + w }
            }
            if (tail > bestN) { bestN = tail; best = queue.copyOf(tail) }
        }
        val cells = best ?: return null
        if (bestN < MIN_CELLS) return null
        val mx = cells.sumOf { it % w } / bestN.toDouble(); val my = cells.sumOf { it / w } / bestN.toDouble()
        val c = cells.minBy { (it % w - mx) * (it % w - mx) + (it / w - my) * (it / w - my) }
        return Spot((c % w + .5f) / w, (c / w + .5f) / h)
    }

    /** For the GPU: person in red, skin in green, hair in blue, the face's skin in alpha. */
    fun rgba(): ByteArray = ByteArray(w * h * 4).also { o ->
        for (i in 0 until w * h) { o[i * 4] = person[i]; o[i * 4 + 1] = skin[i]; o[i * 4 + 2] = hair[i]; o[i * 4 + 3] = face[i] }
    }

    companion object {
        /** The segmenter's square, in pixels each way. */
        const val SIZE = 256
        /** Its classes, in the order it gives them: background, hair, body skin, face skin, clothes, others. */
        const val CLASSES = 6
        /** The grid's long side. */
        const val GRID = 512
        /** Fewer cells than this is a speck, not a person to focus on. */
        const val MIN_CELLS = 40

        /**
         * The square of the photo ([pw] × [ph] px) the segmenter looks at for the face [face] (left, top, right,
         * bottom in px): the whole body a face of that size would have below it, standing, about eight heads tall, with
         * room for outstretched arms. When that is as big as the photo, the photo itself, centred in its square.
         * Returns x, y and the side, in px; the square may reach past the photo's edges, which count as black.
         */
        fun cropFor(face: FloatArray, pw: Int, ph: Int): IntArray {
            val fw = face[2] - face[0]; val fh = face[3] - face[1]; val cx = (face[0] + face[2]) / 2
            val top = face[1] - .8f * fh; val bottom = face[1] + 8.5f * fh
            val side = max(bottom - top, 7f * fw)
            val long = max(pw, ph)
            if (side >= long) return intArrayOf((pw - long) / 2, (ph - long) / 2, long)
            return intArrayOf((cx - side / 2).roundToInt(), ((top + bottom) / 2 - side / 2).roundToInt(), side.roundToInt())
        }
    }
}

/**
 * Puts the segmenter's answers for every face's square together into one [Subject], on a grid the photo's shape
 * ([photoW] × [photoH]) with its long side [Subject.GRID]. Where squares overlap, the surer answer wins.
 */
class SubjectBuilder(val photoW: Int, val photoH: Int) {
    val w: Int; val h: Int
    init {
        require(photoW > 0 && photoH > 0)
        val k = Subject.GRID.toFloat() / max(photoW, photoH)
        w = max(1, (photoW * k).roundToInt()); h = max(1, (photoH * k).roundToInt())
    }
    private val person = FloatArray(w * h); private val skin = FloatArray(w * h); private val hair = FloatArray(w * h); private val face = FloatArray(w * h)

    /**
     * [scores] is the segmenter's raw output for one square, [Subject.SIZE]² cells of [Subject.CLASSES] scores each, row
     * by row; [crop] is that square in photo pixels, as [Subject.cropFor] gives it.
     */
    fun add(scores: FloatArray, crop: IntArray) {
        val n = Subject.SIZE; val c = Subject.CLASSES
        require(scores.size == n * n * c && crop.size == 3 && crop[2] > 0)
        // Scores into chances, per cell: anything of a person, skin, hair, the face
        val pp = FloatArray(n * n); val ps = FloatArray(n * n); val ph = FloatArray(n * n); val pf = FloatArray(n * n); val e = FloatArray(c)
        for (i in 0 until n * n) {
            var m = scores[i * c]; for (k in 1 until c) m = max(m, scores[i * c + k])
            var sum = 0f; for (k in 0 until c) { e[k] = exp(scores[i * c + k] - m); sum += e[k] }
            pp[i] = 1f - e[0] / sum; ps[i] = (e[2] + e[3]) / sum; ph[i] = e[1] / sum; pf[i] = e[3] / sum
        }
        val side = crop[2].toFloat()
        for (gy in 0 until h) for (gx in 0 until w) {
            // This grid cell's middle in photo pixels, then in the square's own cells
            val px = (gx + .5f) * photoW / w; val py = (gy + .5f) * photoH / h
            val u = (px - crop[0]) / side * n - .5f; val v = (py - crop[1]) / side * n - .5f
            if (u < -.5f || v < -.5f || u > n - .5f || v > n - .5f) continue
            val x0 = floor(u).toInt(); val y0 = floor(v).toInt(); val fx = u - x0; val fy = v - y0
            fun at(a: FloatArray): Float {
                fun g(x: Int, y: Int) = a[y.coerceIn(0, n - 1) * n + x.coerceIn(0, n - 1)]
                return (g(x0, y0) * (1 - fx) + g(x0 + 1, y0) * fx) * (1 - fy) + (g(x0, y0 + 1) * (1 - fx) + g(x0 + 1, y0 + 1) * fx) * fy
            }
            val i = gy * w + gx
            val a = at(pp)
            if (a > person[i]) { person[i] = a; skin[i] = at(ps); hair[i] = at(ph); face[i] = at(pf) }
        }
    }

    fun build(): Subject {
        fun b(a: FloatArray) = ByteArray(w * h) { (a[it].coerceIn(0f, 1f) * 255).roundToInt().toByte() }
        return Subject(w, h, b(person), b(skin), b(hair), b(face))
    }
}
