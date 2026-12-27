package app.awo.edit

import org.json.JSONArray
import org.json.JSONObject

/** The editor's tool groups that a look can include. Geometry is separate: it never goes into a look. */
enum class Group(val key: String, val label: String) {
    Light("light", "Light"), Colour("colour", "Colour"), Mixer("mixer", "Mixer"),
    Curve("curve", "Curve"), Grading("grading", "Grading"), Effects("effects", "Effects"),
}

/** Every slider, with its range. [unit] is the short name shown beside a big value. */
enum class Param(val key: String, val group: Group, val label: String, val unit: String, val min: Int = -100, val max: Int = 100, val default: Int = 0) {
    Exposure("exposure", Group.Light, "Exposure", "EXP"),
    Contrast("contrast", Group.Light, "Contrast", "CON"),
    Highlights("highlights", Group.Light, "Highlights", "HIGH"),
    Shadows("shadows", Group.Light, "Shadows", "SHAD"),
    Whites("whites", Group.Light, "Whites", "WHT"),
    Blacks("blacks", Group.Light, "Blacks", "BLK"),
    Vignette("vignette", Group.Light, "Vignette", "VIG"),
    Saturation("saturation", Group.Colour, "Saturation", "SAT"),
    Vibrance("vibrance", Group.Colour, "Vibrance", "VIB"),
    Warmth("warmth", Group.Colour, "Warmth", "WARM"),
    Tint("tint", Group.Colour, "Tint", "TINT"),
    SkinTone("skinTone", Group.Colour, "Skin tone", "SKIN"),
    BlueTone("blueTone", Group.Colour, "Blue tone", "BLUE"),
    ShadowTintHue("shadowTintHue", Group.Grading, "Shadow hue", "HUE", 0, 360, 0),
    ShadowTintAmount("shadowTintAmount", Group.Grading, "Shadow tint", "TINT", 0),
    ShadowLight("shadowLight", Group.Grading, "Shadow brightness", "LUM"),
    MidTintHue("midTintHue", Group.Grading, "Midtone hue", "HUE", 0, 360, 0),
    MidTintAmount("midTintAmount", Group.Grading, "Midtone tint", "TINT", 0),
    MidLight("midLight", Group.Grading, "Midtone brightness", "LUM"),
    HighlightTintHue("highlightTintHue", Group.Grading, "Highlight hue", "HUE", 0, 360, 0),
    HighlightTintAmount("highlightTintAmount", Group.Grading, "Highlight tint", "TINT", 0),
    HighlightLight("highlightLight", Group.Grading, "Highlight brightness", "LUM"),
    Balance("balance", Group.Grading, "Balance", "BAL"),
    Blending("blending", Group.Grading, "Blending", "BLEND", 0, 100, 50),
    GrainAmount("grainAmount", Group.Effects, "Grain", "GRAIN", 0),
    GrainSize("grainSize", Group.Effects, "Grain size", "SIZE", 0, 100, 50),
    GrainRoughness("grainRoughness", Group.Effects, "Roughness", "ROUGH", 0, 100, 50),
    Fade("fade", Group.Effects, "Fade", "FADE", 0),
    Dehaze("dehaze", Group.Effects, "Dehaze", "HAZE"),
    Clarity("clarity", Group.Effects, "Clarity", "CLAR"),
    Sharpen("sharpen", Group.Effects, "Sharpen", "SHARP", 0),
    Denoise("denoise", Group.Effects, "Denoise", "NOISE", 0);

    val signed get() = min < 0
    /** An angle on the grading wheel: it means nothing without its amount. */
    val isHue get() = max == 360
    /** Works on the finished picture as a whole, so it can't be set for one part of it (edit/Parts.kt). */
    val whole get() = when (this) { Vignette, GrainAmount, GrainSize, GrainRoughness, Sharpen, Denoise -> true; else -> false }

    companion object { fun of(key: String) = entries.firstOrNull { it.key == key } }
}

/** The mixer's eight colour bands; [degrees] is the band's hue in OKLCH. */
enum class Band(val key: String, val label: String, val degrees: Float, val swatch: Long) {
    Red("red", "Red", 27f, 0xFFFF4D4D), Orange("orange", "Orange", 58f, 0xFFFF9A3C), Yellow("yellow", "Yellow", 105f, 0xFFFFD84A), Green("green", "Green", 143f, 0xFF59D26B),
    Aqua("aqua", "Aqua", 197f, 0xFF3FD6D0), Blue("blue", "Blue", 259f, 0xFF4A8DFF), Purple("purple", "Purple", 300f, 0xFF9B6BFF), Magenta("magenta", "Magenta", 340f, 0xFFFF5FC8),
}

data class Hsl(val h: Int = 0, val s: Int = 0, val l: Int = 0) { val isZero get() = h == 0 && s == 0 && l == 0 }

/** One tone curve: up to 8 points, x and y from 0 to 255, always sorted by x. */
data class ToneCurve(val points: List<Pair<Int, Int>> = LINE) {
    val isLine get() = points.all { it.first == it.second } && points.size >= 2 && points.first().first == 0 && points.last().first == 255
    companion object { val LINE = listOf(0 to 0, 255 to 255); const val MAX_POINTS = 8 }
}

data class Curves(val master: ToneCurve = ToneCurve(), val red: ToneCurve = ToneCurve(), val green: ToneCurve = ToneCurve(), val blue: ToneCurve = ToneCurve()) {
    val isLine get() = master.isLine && red.isLine && green.isLine && blue.isLine
    val changed get() = listOf(master, red, green, blue).count { !it.isLine }
}

/** Every adjustment except geometry. [values] holds only what differs from the default, so equal edits compare equal. */
data class Edit(val values: Map<Param, Int> = emptyMap(), val curves: Curves = Curves(), val mixer: Map<Band, Hsl> = emptyMap()) {
    operator fun get(p: Param): Int = values[p] ?: p.default

    fun with(p: Param, v: Int): Edit {
        val c = v.coerceIn(p.min, p.max)
        return copy(values = if (c == p.default) values - p else values + (p to c))
    }

    fun with(b: Band, v: Hsl): Edit {
        val c = Hsl(v.h.coerceIn(-100, 100), v.s.coerceIn(-100, 100), v.l.coerceIn(-100, 100))
        return copy(mixer = if (c.isZero) mixer - b else mixer + (b to c))
    }

    fun hsl(b: Band) = mixer[b] ?: Hsl()

    val isIdentity get() = values.isEmpty() && curves.isLine && mixer.isEmpty()

    /** How many tools in a group are away from their default. */
    fun changed(g: Group): Int = when (g) {
        Group.Mixer -> mixer.size
        Group.Curve -> curves.changed
        else -> values.keys.count { it.group == g }
    }

    /** Only the given groups, the rest back at default. */
    fun only(groups: Set<Group>) = Edit(
        values.filterKeys { it.group in groups },
        if (Group.Curve in groups) curves else Curves(),
        if (Group.Mixer in groups) mixer else emptyMap(),
    )

    /** This edit with [other]'s values for [groups]: what applying a look does. */
    fun merged(other: Edit, groups: Set<Group>): Edit {
        val keep = only(Group.entries.toSet() - groups); val take = other.only(groups)
        return Edit(keep.values + take.values, if (Group.Curve in groups) take.curves else keep.curves, keep.mixer + take.mixer)
    }

    fun reset(g: Group) = only(Group.entries.toSet() - g)
}

// ---------------------------------------------------------------- JSON, in the look file's own shape

fun Edit.toJson(groups: Set<Group> = Group.entries.toSet()): JSONObject = JSONObject().apply {
    put("values", JSONObject().apply { Param.entries.filter { it.group in groups }.forEach { put(it.key, this@toJson[it]) } })
    if (Group.Curve in groups) put("curve", JSONObject().apply {
        put("master", curves.master.json()); put("red", curves.red.json()); put("green", curves.green.json()); put("blue", curves.blue.json())
    })
    if (Group.Mixer in groups) put("mixer", JSONObject().apply { Band.entries.forEach { b -> val v = hsl(b); put(b.key, JSONObject().put("h", v.h).put("s", v.s).put("l", v.l)) } })
}

private fun ToneCurve.json() = JSONArray().apply { points.forEach { put(JSONArray().put(it.first).put(it.second)) } }

/** Reads an edit, ignoring fields it doesn't know and pulling anything out of range back in. */
fun editFromJson(o: JSONObject, groups: Set<Group> = Group.entries.toSet()): Edit {
    var e = Edit()
    o.optJSONObject("values")?.let { v -> Param.entries.forEach { p -> if (p.group in groups && v.has(p.key)) v.optDouble(p.key).takeIf { it.isFinite() }?.let { e = e.with(p, Math.round(it).toInt()) } } }
    if (Group.Curve in groups) o.optJSONObject("curve")?.let { c -> e = e.copy(curves = Curves(c.curve("master"), c.curve("red"), c.curve("green"), c.curve("blue"))) }
    if (Group.Mixer in groups) o.optJSONObject("mixer")?.let { m -> Band.entries.forEach { b -> m.optJSONObject(b.key)?.let { e = e.with(b, Hsl(it.optInt("h"), it.optInt("s"), it.optInt("l"))) } } }
    return e
}

private fun JSONObject.curve(key: String): ToneCurve {
    val a = optJSONArray(key) ?: return ToneCurve()
    val pts = (0 until a.length()).mapNotNull { i -> a.optJSONArray(i)?.takeIf { it.length() >= 2 }?.let { it.optInt(0).coerceIn(0, 255) to it.optInt(1).coerceIn(0, 255) } }
        .sortedBy { it.first }.distinctBy { it.first }.take(ToneCurve.MAX_POINTS)
    return if (pts.size < 2) ToneCurve() else ToneCurve(pts)
}
