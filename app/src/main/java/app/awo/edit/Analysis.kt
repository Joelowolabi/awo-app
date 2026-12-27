package app.awo.edit

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * What a photo is like, worked out once on the phone and remembered. Brightness values are
 * 0–1 as the eye sees them. [warm] and [tint] say how far the photo leans, in the same points as the
 * Warmth and Tint sliders; [trust] says how sure that is, because a photo of only grass has no grey to judge by.
 */
data class Analysis(
    val mean: Float, val median: Float, val contrast: Float, val darkClip: Float, val lightClip: Float,
    val warm: Float, val tint: Float, val trust: Float, val saturation: Float, val noise: Float,
    /** Share of pixels, in parts per 10,000, in [BINS] steps of brightness. */
    val bars: List<Int>,
    val scene: Scene = Scene.Other, val scenes: Map<Scene, Float> = emptyMap(), val faces: Int = 0, val faceArea: Float = 0f,
    /** Like [bars], for each pixel's strongest colour: that is the one that clips first. */
    val peaks: List<Int> = bars,
    /** The sun's light when it was taken, from its time and place; null when the file doesn't say where. */
    val sun: SunLight? = null,
) {
    val kelvin get() = kelvinOf(warm)
    fun target() = Target(mean, contrast, kelvin, tint)

    fun toJson(): JSONObject = JSONObject().put("mean", mean.toDouble()).put("median", median.toDouble()).put("contrast", contrast.toDouble()).put("dark", darkClip.toDouble()).put("light", lightClip.toDouble())
        .put("warm", warm.toDouble()).put("tint", tint.toDouble()).put("trust", trust.toDouble()).put("sat", saturation.toDouble()).put("noise", noise.toDouble()).put("bars", JSONArray(bars)).put("peaks", JSONArray(peaks))
        .put("scene", scene.key).put("scenes", JSONObject().apply { scenes.forEach { (k, v) -> put(k.key, v.toDouble()) } }).put("faces", faces).put("faceArea", faceArea.toDouble()).put("sun", sun?.key)

    companion object {
        const val BINS = 64

        fun fromJson(o: JSONObject): Analysis {
            fun f(k: String) = o.optDouble(k, 0.0).toFloat()
            val b = o.getJSONArray("bars"); val t = o.optJSONArray("peaks") ?: b; val s = o.optJSONObject("scenes") ?: JSONObject()
            return Analysis(f("mean"), f("median"), f("contrast"), f("dark"), f("light"), f("warm"), f("tint"), f("trust"), f("sat"), f("noise"), (0 until b.length()).map { b.getInt(it) },
                Scene.of(o.optString("scene")) ?: Scene.Other, s.keys().asSequence().mapNotNull { k -> Scene.of(k)?.let { it to s.getDouble(k).toFloat() } }.toMap(), o.optInt("faces"), f("faceArea"), (0 until t.length()).map { t.getInt(it) }, SunLight.of(o.optString("sun").takeIf { it.isNotEmpty() }))
        }

        fun kelvinOf(warm: Float) = 1_000_000f / (1_000_000f / 5500f + warm)
        fun warmOf(kelvin: Float) = 1_000_000f / kelvin.coerceIn(2000f, 20000f) - 1_000_000f / 5500f

        /** Measures a small copy of the photo: [px] are its ARGB pixels, [w] to a row. */
        fun measure(px: IntArray, w: Int): Analysis {
            val n = px.size; val h = n / w
            val y = FloatArray(n); val counts = IntArray(BINS); val strong = IntArray(256)
            var sum = 0.0; var squares = 0.0; var sat = 0.0; var dark = 0; var light = 0
            for (i in 0 until n) {
                val r = px[i] shr 16 and 255; val g = px[i] shr 8 and 255; val b = px[i] and 255
                val v = gamma(LIN[r] * .2126f + LIN[g] * .7152f + LIN[b] * .0722f); y[i] = v
                sum += v; squares += v * v; counts[min(BINS - 1, (v * BINS).toInt())]++
                val hi = max(r, max(g, b)); val lo = min(r, min(g, b))
                sat += if (hi < 12) 0.0 else (hi - lo) / hi.toDouble()
                strong[hi]++
                if (hi <= 2) dark++; if (hi >= 253) light++
            }
            val mean = (sum / n).toFloat()
            var seen = 0; var mid = 0
            while (mid < BINS - 1) { seen += counts[mid]; if (seen * 2 >= n) break; mid++ }
            val (warm, tint, trust) = balance(px, y)
            return Analysis(
                mean, (mid + .5f) / BINS, sqrt(max(0.0, squares / n - mean.toDouble() * mean)).toFloat(), dark / n.toFloat(), light / n.toFloat(), warm, tint, trust, (sat / n).toFloat(), noise(y, w, h),
                counts.map { Math.round(it * 10_000f / n) }, peaks = strong.map { Math.round(it * 100_000f / n) },
            )
        }

        /** The light the photo was taken in: pixels close to grey vote, then those close to what they said vote again. */
        private fun balance(px: IntArray, y: FloatArray): Triple<Float, Float, Float> {
            var warm = 0f; var tint = 0f; var weight = 0.0
            for (round in 0 until 5) {
                var sw = 0.0; var st = 0.0; weight = 0.0
                for (i in px.indices) {
                    if (y[i] < .12f || y[i] > .94f) continue
                    val r = ln(LIN[px[i] shr 16 and 255] + 1e-4f) / LN2; val g = ln(LIN[px[i] shr 8 and 255] + 1e-4f) / LN2; val bl = ln(LIN[px[i] and 255] + 1e-4f) / LN2
                    // The Warmth and Tint sliders worked backwards: these are what they do to a grey, measured in sRGB
                    val a = r - bl; val b = g - (r + bl) / 2; val w = 106.29f * a + 13.94f * b; val t = 30.07f * a - 256.89f * b
                    val d = ((w - warm) / 34f).pow(2) + ((t - tint) / 30f).pow(2)
                    if (d > 9f) continue
                    val k = exp(-d / 2).toDouble(); sw += w * k; st += t * k; weight += k
                }
                if (weight < px.size * .002) return Triple(0f, 0f, 0f)
                // Leaning back toward neutral keeps a sunset from being read as plain warm light
                warm = (sw / weight).toFloat() * .94f; tint = (st / weight).toFloat() * .94f
            }
            return Triple(warm.coerceIn(-70f, 70f), tint.coerceIn(-50f, 50f), min(1f, (weight / px.size / .18).toFloat()))
        }

        /** Speckle in the flattest parts of the photo, 0–1. */
        private fun noise(y: FloatArray, w: Int, h: Int): Float {
            val flat = ArrayList<Float>()
            for (by in 0 until h / 8) for (bx in 0 until w / 8) {
                var rough = 0f; var edge = 0f
                for (j in 1..6) for (i in 1..6) { val c = (by * 8 + j) * w + bx * 8 + i; rough += abs(4 * y[c] - y[c - 1] - y[c + 1] - y[c - w] - y[c + w]); edge += abs(y[c + 1] - y[c - 1]) + abs(y[c + w] - y[c - w]) }
                if (edge / 36 < .05f) flat += rough / 36
            }
            if (flat.size < 8) return 0f
            flat.sort(); return (flat[flat.size / 3] * 6f).coerceIn(0f, 1f)
        }

        private const val LN2 = .6931472f
        private val LIN = FloatArray(256) { val c = it / 255f; if (c <= .04045f) c / 12.92f else ((c + .055f) / 1.055f).pow(2.4f) }
    }
}

internal fun gamma(v: Float) = if (v <= .0031308f) v * 12.92f else 1.055f * v.pow(1 / 2.4f) - .055f
internal fun linear(c: Float) = if (c <= .04045f) c / 12.92f else ((c + .055f) / 1.055f).pow(2.4f)

/**
 * Works out the correction that moves a photo toward what a look was made for, inside these limits:
 * 1.5 stops, 25 points of balance, 30 of contrast, and never more than 1 % of the photo newly clipped.
 * The arithmetic is the shader's, run on the photo's brightness bars, so the result lands where it says.
 */
object Adapt {
    const val STOPS = 1.5f; const val BALANCE = 25f; const val CONTRAST = 30f; const val CLIP = .01f

    /**
     * [shoot]: [t] is what the photo's own shoot has in common (Shoot.middle), not a look's. Differences inside one shoot
     * come from the camera judging each photo alone, so its light is followed further than a look's would be.
     */
    fun pre(a: Analysis, t: Target, strength: Int, shoot: Boolean = false): Pre {
        if (strength <= 0) return Pre()
        // Taken after dark outdoors counts as night too; a room lit at night is lit, so it doesn't
        val night = a.scene == Scene.Night || (a.sun == SunLight.Night && a.scene !in INSIDE)
        // A night photo should still look like night, and a guess about the light should not be followed all the way.
        // The camera has already balanced the photo, so what is left is often the subject (a teal lake), not the light.
        val believe = a.trust * if (shoot) .8f else if (night) .3f else .4f
        var warm = nudge((Analysis.warmOf(t.kelvin) - a.warm) * believe, BALANCE); val tint = nudge((t.tint - a.tint) * believe, BALANCE)
        // Golden hour is warm and blue hour cool because of the light, not the camera: that warmth or coolness stays
        val kept = (a.sun == SunLight.Golden && warm < 0) || (a.sun == SunLight.Blue && warm > 0)
        if (kept) warm = nudge(warm * KEEP, BALANCE)
        val goal = if (night) min(t.brightness, a.mean * 1.35f + .06f) else t.brightness
        var stops = 0f; var con = 0f
        for (round in 0 until 4) {
            stops = solve(-STOPS, STOPS) { after(a, it, con).mean - goal }
            con = solve(-CONTRAST, CONTRAST) { after(a, stops, it).contrast - t.contrast } * .6f
        }
        stops = solve(-STOPS, STOPS) { after(a, it, con).mean - goal }
        val was = after(a, 0f, 0f).clipped
        fun over(s: Float = stops, c: Float = con) = after(a, s, c).clipped - was > CLIP * .8f
        /** As near the goal as contrast [c] allows without clipping too much. */
        fun reach(c: Float): Float {
            val s = solve(-STOPS, STOPS) { after(a, it, c).mean - goal }
            if (!over(s, c)) return s
            if (over(0f, c)) return 0f
            var ok = 0f; var much = s
            for (i in 0 until 12) { val m = (ok + much) / 2; if (over(m, c)) much = m else ok = m }
            return ok
        }
        // Too much clipped: added contrast goes first, with the brightness found again; only then is the brightness held back
        while (con > 0 && over()) { con = if (con < 1.5f) 0f else con * .6f; stops = solve(-STOPS, STOPS) { after(a, it, con).mean - goal } }
        if (over()) {
            // Softer contrast keeps the bright parts off the edge, so it stays; and where the photo is still far from the
            // goal it gets a little softer, no more than that takes
            var soft = con; stops = reach(con)
            fun off(s: Float, c: Float) = abs(after(a, s, c).mean - goal)
            while (off(stops, con) > goal * NEAR && soft > -CONTRAST) {
                soft = max(-CONTRAST, soft - 5f); val s = reach(soft)
                if (off(s, soft) < off(stops, con)) { stops = s; con = soft }
            }
        }
        val k = strength / 100f
        val p = Pre(Math.round(stops * k * 100) / 100f, Math.round(warm * k).toFloat(), Math.round(tint * k).toFloat(), Math.round(con * k).toFloat())
        val q = p.copy(stops = if (abs(p.stops) < .05f) 0f else p.stops, contrast = if (abs(p.contrast) < 2) 0f else p.contrast)
        return if (q.isZero) Pre() else q.copy(reason = words(q, a.scene, a.sun.takeIf { kept }, shoot))
    }

    /** Within this share of the goal a photo is near enough: 8 %. */
    private const val NEAR = .07f

    /** How a correction towards the photo's own shoot begins its reason. */
    const val EVENED = "Evened with its shoot:"
    /** How much of a correction against the sun's own colour is left. */
    const val KEEP = .2f
    private val INSIDE = setOf(Scene.Indoor, Scene.People, Scene.Food)

    /** Small differences are nothing to fix. */
    private fun nudge(v: Float, cap: Float) = if (abs(v) < 2.5f) 0f else v.coerceIn(-cap, cap)

    class After(val mean: Float, val contrast: Float, val clipped: Float)

    /** The photo's brightness after a correction, from its bars. */
    fun after(a: Analysis, stops: Float, contrast: Float): After {
        var sum = 0.0; var squares = 0.0; var all = 0.0; var clip = 0.0
        for ((i, n) in a.bars.withIndex()) {
            if (n == 0) continue
            val v = tone((i + .5f) / a.bars.size, stops, contrast)
            sum += v * n; squares += v * v * n; all += n
        }
        val fine = a.peaks.size == 256; var many = 0.0                         // every step of 255, so the count at the very ends is right
        for ((i, n) in a.peaks.withIndex()) if (n != 0) { many += n; val v = tone(if (fine) i / 255f else (i + .5f) / a.peaks.size, stops, contrast); if (v < .0098f || v > .9902f) clip += n }
        if (all == 0.0) return After(0f, 0f, 0f)
        val m = sum / all
        return After(m.toFloat(), sqrt(max(0.0, squares / all - m * m)).toFloat(), (clip / many.coerceAtLeast(1.0)).toFloat())
    }

    /** Exposure, then contrast, exactly as the shader does them. */
    private fun tone(v: Float, stops: Float, contrast: Float): Float {
        val l = linear(v); val gain = 2f.pow(stops)
        val g = gamma(if (stops == 0f) l else if (stops < 0) l * gain else 1 - (1 - l).pow(gain)).coerceIn(0f, 1f)
        val k = contrast / 100f; val p = .46f
        if (k == 0f) return g
        if (k < 0) return g + k * 2.1f * g * (1 - g) * (g - p)
        val n = 1 + 1.15f * k
        return if (g < p) p * (g / p).pow(n) else 1 - (1 - p) * ((1 - g) / (1 - p)).pow(n)
    }

    private inline fun solve(lo: Float, hi: Float, f: (Float) -> Float): Float {
        var a = lo; var b = hi
        for (i in 0 until 18) { val m = (a + b) / 2; if (f(m) < 0) a = m else b = m }
        return (a + b) / 2
    }

    /** "Night scene: brightened 0.6 stops, warmth reduced 6"; "Golden hour: brightened 0.3 stops, its warmth kept". */
    private fun words(p: Pre, scene: Scene, sun: SunLight? = null, shoot: Boolean = false): String {
        val parts = ArrayList<String>()
        if (p.stops != 0f) parts += "${if (p.stops > 0) "brightened" else "darkened"} ${String.format(java.util.Locale.ENGLISH, "%.1f", max(.1f, abs(p.stops)))} stops"
        if (p.warmth != 0f && sun == null) parts += "warmth ${if (p.warmth > 0) "raised" else "reduced"} ${abs(p.warmth).toInt()}"
        if (p.tint != 0f) parts += if (p.tint > 0) "green cast reduced ${p.tint.toInt()}" else "pink cast reduced ${-p.tint.toInt()}"
        if (p.contrast != 0f) parts += "contrast ${if (p.contrast > 0) "raised" else "softened"} ${abs(p.contrast).toInt()}"
        if (sun == SunLight.Golden) parts.add(min(parts.size, 2), "its warmth kept") else if (sun == SunLight.Blue) parts.add(min(parts.size, 2), "its blue kept")
        // The three that matter most fit on the card
        val said = parts.take(3).joinToString(", ")
        if (shoot) return "$EVENED $said"
        if (sun != null) return "${sun.label}: $said"
        return if (scene == Scene.Other) said.replaceFirstChar { it.uppercase() } else "${if (scene == Scene.People) "People" else scene.label + " scene"}: $said"
    }
}

/** How well a look suits a photo: what the user tagged it for, what they chose for photos like it, and how far it would have to bend. */
object Match {
    /** A photo the user gave a look, what that photo was like, and how much the choice says (a look's own photo says more than one save). */
    class Choice(val lookId: String, val photo: Analysis, val weight: Float = 1f)

    /** How much the photo a look was made from counts, against one photo saved with it. */
    const val MADE = 2f

    /** 0–1: how alike two photos are. */
    fun alike(a: Analysis, b: Analysis): Float {
        var shared = 0f; for ((s, v) in a.scenes) shared += min(v, b.scenes[s] ?: 0f)
        val scene = if (a.scene == b.scene) 1f else min(.6f, shared)
        return scene * exp(-((a.mean - b.mean) / .22f).pow(2) / 2 - ((a.warm - b.warm) / 40f).pow(2) / 2)
    }

    /**
     * Percent for each look, in the order given. Null when the user has told us nothing yet.
     * [madeHere] are the looks made from this very photo: nothing fits it better.
     */
    fun score(a: Analysis, looks: List<Look>, past: List<Choice>, madeHere: Set<String> = emptySet()): List<Int>? {
        if (looks.isEmpty() || (past.isEmpty() && madeHere.isEmpty() && looks.none { it.scenes.isNotEmpty() })) return null
        val votes = HashMap<String, Float>(); var total = 0f
        for (c in past) { val s = alike(a, c.photo); if (s < .05f) continue; val k = s * c.weight; votes[c.lookId] = (votes[c.lookId] ?: 0f) + k; total += k }
        val sure = total / (total + 2.5f)                                   // a few choices say little, many say a lot
        return looks.map { l ->
            if (l.id in madeHere) return@map 98
            val tagged = if (l.scenes.isEmpty()) .45f else if (a.scene in l.scenes) .95f else max(.3f, l.scenes.maxOf { a.scenes[it] ?: 0f } * .8f)
            val chosen = if (total == 0f) 0f else min(1f, (votes[l.id] ?: 0f) / total * 1.5f)
            val bend = l.adaptive.target?.let { t -> min(1f, abs(t.brightness - a.mean) / .35f) * .12f } ?: .04f
            Math.round(((tagged * (1 - sure * .7f) + chosen * sure * .7f) - bend + .02f).coerceIn(.03f, .98f) * 100)
        }
    }

    /**
     * One line on why [look] came first for this photo, or null when nothing clear can be said. In order: it was made
     * from this photo; photos like this one the user styled with it; what it is tagged for; the photo it was made from.
     */
    fun why(a: Analysis, look: Look, past: List<Choice>, madeHere: Set<String> = emptySet()): String? {
        if (look.id in madeHere) return "It was made from this photo"
        val kind = kind(a.scene)
        val like = past.count { it.lookId == look.id && it.weight < MADE && alike(a, it.photo) >= LIKE }
        val many = if (like == 1) "one" else "$like"
        if (like > 0) return if (kind != null) "Chosen because it's $kind, like $many you styled with ${look.name}"
            else "Chosen because it's like $many ${if (like == 1) "photo" else "photos"} you styled with ${look.name}"
        if (kind != null && a.scene in look.scenes) return "Chosen because it's $kind, which ${look.name} is for"
        if (past.any { it.lookId == look.id && it.weight >= MADE && alike(a, it.photo) >= LIKE }) return "Chosen because it's like the photo ${look.name} was made from"
        return null
    }

    /** How alike two photos must be for one to be said to be like the other. */
    const val LIKE = .5f

    private fun kind(s: Scene) = when (s) {
        Scene.People -> "a photo of people"; Scene.Landscape -> "a landscape"; Scene.Food -> "a food photo"; Scene.Night -> "a night photo"
        Scene.Indoor -> "an indoor photo"; Scene.Sky -> "a sky photo"; Scene.Architecture -> "a photo of buildings"; Scene.Other -> null
    }
}
