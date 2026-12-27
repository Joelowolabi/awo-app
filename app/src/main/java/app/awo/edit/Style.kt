package app.awo.edit

import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/** An original and what the user made of it. [tweak] marks one that corrects an automatic result; those count double. */
data class Example(val id: String, val photo: Long, val name: String, val analysis: Analysis, val edit: Edit, val at: Long, val tweak: Boolean = false, val imported: Boolean = false) {
    fun toJson(): JSONObject = JSONObject().put("photo", photo).put("name", name).put("analysis", analysis.toJson()).put("edit", edit.toJson()).put("at", at).put("tweak", tweak).put("imported", imported)
    companion object {
        fun fromJson(id: String, o: JSONObject) = Example(id, o.optLong("photo"), o.optString("name"), Analysis.fromJson(o.getJSONObject("analysis")), editFromJson(o.getJSONObject("edit")), o.optLong("at"), o.optBoolean("tweak"), o.optBoolean("imported"))
    }
}

/**
 * My style: plain statistics, nothing trained. Each slider is read off the user's own
 * examples: photos like this one count most, and a straight line through them follows how the user
 * changes it as photos get darker, flatter, warmer or more colourful.
 */
class Style(private val examples: List<Example>) {
    val on get() = examples.size >= NEEDED

    private val rows = examples.map { numbers(it.edit) }
    private val keys = rows.flatMap { it.keys }.toSet()
    private val traits = examples.map { traits(it.analysis) }

    /** The values the user would probably choose for a photo like [a]. [without] leaves one example out, to test against it. */
    fun predict(a: Analysis, without: Int = -1): Edit {
        val me = traits(a); val w = DoubleArray(examples.size)
        for (i in examples.indices) {
            if (i == without) continue
            val e = examples[i]; var d = 0.0; for (k in 1 until SIZE) { val x = me[k] - traits[i][k]; d += x * x }
            var shared = 0f; for ((s, v) in a.scenes) shared += min(v, e.analysis.scenes[s] ?: 0f)
            val scene = if (a.scene == e.analysis.scene) 1.0 else .12 + min(.5f, shared) * .6
            w[i] = scene * exp(-d / 14) * if (e.tweak) 2.0 else 1.0
        }
        if (w.sum() < 1e-6) return Edit()
        // One set of weighted normal equations serves every slider
        val m = Array(SIZE) { DoubleArray(SIZE) }
        for (i in examples.indices) if (w[i] > 0) for (r in 0 until SIZE) for (c in 0 until SIZE) m[r][c] += w[i] * traits[i][r] * traits[i][c]
        val scale = w.sum(); for (k in 1 until SIZE) m[k][k] += .18 * scale.coerceAtMost(6.0) + .35; m[0][0] += 1e-6
        val inv = invert(m)
        val lean = DoubleArray(SIZE) { r -> (0 until SIZE).sumOf { c -> inv[r][c] * me[c] } }
        val share = DoubleArray(examples.size) { i -> w[i] * (0 until SIZE).sumOf { traits[i][it] * lean[it] } }
        val out = HashMap<String, Double>()
        for (k in keys) {
            var v = 0.0; var lo = Double.MAX_VALUE; var hi = -Double.MAX_VALUE
            for (i in examples.indices) if (w[i] > 0) { val y = rows[i][k] ?: 0.0; v += share[i] * y; if (w[i] > .02) { lo = min(lo, y); hi = maxOf(hi, y) } }
            // Never further than the user has gone, plus a little
            out[k] = if (lo > hi) v else v.coerceIn(lo - 8, hi + 8)
        }
        return edit(out)
    }

    /** How far off each kind of photo is when its own examples are guessed from the others, as 0–100 sure; null with none. */
    fun confidence(): Map<Scene, Int?> = Scene.entries.associateWith { s ->
        val mine = examples.indices.filter { examples[it].analysis.scene == s }
        if (mine.isEmpty()) null else {
            val miss = mine.map { i -> val p = predict(examples[i].analysis, i); CORE.sumOf { abs(p[it] - examples[i].edit[it]).toDouble() } / CORE.size }.average()
            (100 * mine.size / (mine.size + 4.0) * (1 - miss / 40).coerceIn(.1, 1.0)).toInt().coerceIn(1, 99)
        }
    }

    companion object {
        const val NEEDED = 20
        const val ID = "my-style"
        private const val SIZE = 6
        val CORE = listOf(Param.Exposure, Param.Contrast, Param.Saturation, Param.Warmth)
        private val STOPS = intArrayOf(0, 64, 128, 192, 255)

        private fun traits(a: Analysis) = doubleArrayOf(1.0, (a.mean - .45) / .15, (a.contrast - .2) / .06, a.warm / 18.0, (a.saturation - .32) / .16, (a.noise - .2) / .25)

        /** An edit as plain numbers that can be averaged: hues become directions, curves become heights. */
        internal fun numbers(e: Edit): Map<String, Double> = HashMap<String, Double>().apply {
            for ((p, v) in e.values) if (TINTS.none { p == it.second || p == it.third }) put(p.key, (v - p.default).toDouble())
            for ((n, h, a) in TINTS) if (e[a] != 0) { val t = Math.toRadians(e[h].toDouble()); put("$n.x", cos(t) * e[a]); put("$n.y", sin(t) * e[a]) }
            for ((b, v) in e.mixer) { if (v.h != 0) put("m.${b.key}.h", v.h.toDouble()); if (v.s != 0) put("m.${b.key}.s", v.s.toDouble()); if (v.l != 0) put("m.${b.key}.l", v.l.toDouble()) }
            for ((n, t) in curves(e.curves)) if (!t.isLine) { val ys = Tables.curve(t); STOPS.forEach { x -> put("c.$n.$x", ys[x] * 255.0 - x) } }
        }

        internal fun edit(n: Map<String, Double>): Edit {
            fun v(k: String) = n[k]?.takeIf { abs(it) >= 1.5 } ?: 0.0
            var e = Edit()
            for (p in Param.entries) if (p.key in n) e = e.with(p, p.default + Math.round(v(p.key)).toInt())
            for ((k, h, a) in TINTS) { val x = v("$k.x"); val y = v("$k.y"); val amount = hypot(x, y); if (amount >= 1.5) { e = e.with(h, ((Math.toDegrees(atan2(y, x)) + 360) % 360).toInt()).with(a, Math.round(amount).toInt()) } }
            if (e[Param.GrainAmount] == 0) e = e.with(Param.GrainSize, 50).with(Param.GrainRoughness, 50)
            for (b in Band.entries) e = e.with(b, Hsl(Math.round(v("m.${b.key}.h")).toInt(), Math.round(v("m.${b.key}.s")).toInt(), Math.round(v("m.${b.key}.l")).toInt()))
            fun curve(k: String): ToneCurve = if (STOPS.all { v("c.$k.$it") == 0.0 }) ToneCurve() else { var last = -1; ToneCurve(STOPS.map { x -> val y = (x + Math.round(v("c.$k.$x")).toInt()).coerceIn(0, 255).coerceAtLeast(last); last = y; x to y }) }
            return e.copy(curves = Curves(curve("master"), curve("red"), curve("green"), curve("blue")))
        }

        private val TINTS = listOf(Triple("sh", Param.ShadowTintHue, Param.ShadowTintAmount), Triple("md", Param.MidTintHue, Param.MidTintAmount), Triple("hi", Param.HighlightTintHue, Param.HighlightTintAmount))
        private fun curves(c: Curves) = listOf("master" to c.master, "red" to c.red, "green" to c.green, "blue" to c.blue)

        /** What a recipe amounts to as slider values alone: strength and the adaptive correction are worked in. */
        fun flatten(r: Recipe): Edit {
            val k = r.intensity / 100.0
            var e = if (r.intensity == 100) r.edit else edit(numbers(r.edit).mapValues { it.value * k })
            if (!r.pre.isZero) e = e.with(Param.Exposure, e[Param.Exposure] + Math.round(r.pre.stops * 50)).with(Param.Warmth, e[Param.Warmth] + r.pre.warmth.toInt()).with(Param.Tint, e[Param.Tint] + r.pre.tint.toInt()).with(Param.Contrast, e[Param.Contrast] + r.pre.contrast.toInt())
            return e
        }

        private fun invert(a: Array<DoubleArray>): Array<DoubleArray> {
            val n = a.size; val m = Array(n) { r -> DoubleArray(n * 2) { c -> if (c < n) a[r][c] else if (c - n == r) 1.0 else 0.0 } }
            for (c in 0 until n) {
                val p = (c until n).maxByOrNull { abs(m[it][c]) }!!; val t = m[c]; m[c] = m[p]; m[p] = t
                val d = m[c][c].let { if (abs(it) < 1e-12) 1e-12 else it }; for (k in 0 until n * 2) m[c][k] /= d
                for (r in 0 until n) if (r != c) { val f = m[r][c]; if (f != 0.0) for (k in 0 until n * 2) m[r][k] -= f * m[c][k] }
            }
            return Array(n) { r -> m[r].copyOfRange(n, n * 2) }
        }
    }
}

/** Finds which photo an edited file was made from, by its name or by when it was taken. */
object Pairing {
    private val TAIL = Regex("([-_ ~]*(edited|edit|copy|snapseed|lightroom|lr|lrm|export|vsco|photoshop|psx|final|\\(\\d+\\)|~\\d+|-\\d{1,2}|_\\d{1,2}))+$")
    class File(val id: Long, val base: String, val folder: String, val takenAt: Long, val camera: Boolean)

    fun stem(base: String) = base.lowercase().replace(TAIL, "")

    /** Edited file id to original id. [done] are files already used. */
    fun find(all: List<File>, done: Set<Long> = emptySet()): List<Pair<Long, Long>> {
        val originals = all.filter { it.camera && stem(it.base) == it.base.lowercase() }
        val byName = originals.associateBy { it.base.lowercase() }; val byTime = originals.groupBy { it.takenAt / 1000 }
        return all.mapNotNull { f ->
            if (f.id in done) return@mapNotNull null
            val named = byName[stem(f.base)]?.takeIf { it.id != f.id }
            // Same second only counts from another folder: shots in a burst share one too
            val timed = if (f.camera) null else byTime[f.takenAt / 1000]?.singleOrNull()
            (named ?: timed)?.let { f.id to it.id }
        }
    }
}
