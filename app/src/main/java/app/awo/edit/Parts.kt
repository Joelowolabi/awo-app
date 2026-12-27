package app.awo.edit

import org.json.JSONObject
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/** What the tools work on: all of the photo, its subject, or everything but the subject. */
enum class Area(val label: String) { Photo("Whole photo"), Subject("Subject"), Background("Background") }

/**
 * What is done to one part of the photo only, on top of what is done to all of it. The subject is the one portrait blur
 * keeps sharp ([Portrait.pick]), cut out the same way (engine/PortraitShaders.kt), so a photo has one subject, whatever
 * is done with it. Like the focus, this belongs to the photo: a look never carries it.
 */
data class Parts(val subject: Edit = Edit(), val background: Edit = Edit()) {
    val isOff get() = subject.isIdentity && background.isIdentity

    operator fun get(a: Area) = when (a) { Area.Photo -> Edit(); Area.Subject -> subject; Area.Background -> background }
    fun with(a: Area, e: Edit) = when (a) { Area.Photo -> this; Area.Subject -> copy(subject = e.forPart()); Area.Background -> copy(background = e.forPart()) }

    fun toJson(): JSONObject = JSONObject().put("subject", subject.toJson()).put("background", background.toJson())

    companion object {
        fun fromJson(o: JSONObject?) = if (o == null) Parts() else Parts(o.optJSONObject("subject")?.let { editFromJson(it).forPart() } ?: Edit(), o.optJSONObject("background")?.let { editFromJson(it).forPart() } ?: Edit())
    }
}

/** Without the tools that only make sense on the whole photo. */
fun Edit.forPart() = if (values.keys.none { it.whole }) this else copy(values = values.filterKeys { !it.whole })

/**
 * This edit with [part]'s on top: every slider moved on from where the whole photo's stands, so the part is worked out
 * from the photo itself in one go, and a sky blown out by the first can be brought back by the second. The two sets of
 * curves run one after the other (Tables.curveLut), so they aren't joined here. Exposure alone may pass the end of its
 * range: it is only more light.
 */
operator fun Edit.plus(part: Edit): Edit {
    if (part.isIdentity) return this
    val v = HashMap(values)
    for ((p, x) in part.values) if (!p.isHue && p !in TINTS) { val to = this[p] + x - p.default; v[p] = if (p == Param.Exposure) to else to.coerceIn(p.min, p.max) }
    // Two tints of the same tones: the colours add as they do on the wheel
    for ((amount, hue) in TINTS) if (part[amount] > 0) {
        fun at(e: Edit) = (e[hue] * PI / 180).let { a -> cos(a) * e[amount] to sin(a) * e[amount] }
        val (ax, ay) = at(this); val (bx, by) = at(part); val x = ax + bx; val y = ay + by
        v[amount] = hypot(x, y).roundToInt().coerceIn(0, 100); v[hue] = ((atan2(y, x) * 180 / PI).roundToInt() + 360) % 360
    }
    val m = HashMap(mixer)
    for ((b, h) in part.mixer) { val was = hsl(b); m[b] = Hsl((was.h + h.h).coerceIn(-100, 100), (was.s + h.s).coerceIn(-100, 100), (was.l + h.l).coerceIn(-100, 100)) }
    return copy(values = v.filter { (p, x) -> x != p.default }, mixer = m.filterValues { !it.isZero })
}

private val TINTS = mapOf(Param.ShadowTintAmount to Param.ShadowTintHue, Param.MidTintAmount to Param.MidTintHue, Param.HighlightTintAmount to Param.HighlightTintHue)
