package app.awo.edit

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.floor

/** What the on-device model says about a photo: the scene, and how sure it is. Anything unexpected is no answer. */
object NanoReply {
    val ASK = "What is this photo mainly of? Answer with one word from this list and nothing else: " + Scene.entries.joinToString(", ") { it.key } +
        ". Use people for portraits and groups, landscape for nature, architecture for buildings and streets, sky for sunsets and clouds, night for photos taken in the dark, indoor for rooms, food for meals and drinks, other if none fit."

    fun read(text: String): Scene? {
        val words = text.lowercase().split(Regex("[^a-z]+")).filter { it.isNotEmpty() }
        if (words.size > 6) return null                                 // it was asked for one word; a speech is not an answer
        return words.mapNotNull { Scene.of(it) }.distinct().singleOrNull()
    }

    /** The scene it named counts for most, what was measured before still counts for something. */
    fun onto(a: Analysis, s: Scene): Analysis = if (s == Scene.Other) a else a.copy(scene = s, scenes = a.scenes.mapValues { it.value * .5f } + (s to maxOf(.95f, a.scenes[s] ?: 0f)))
}

/** The question for the online model, and the strict reading of its answer (slider values only, checked against the look schema). */
object OnlineReply {
    /** The sliders it may set: light and colour. Everything else of the look stays as it is. */
    val MAY = Param.entries.filter { it.group == Group.Light || it.group == Group.Colour }

    const val SYSTEM = "You fit a photographer's own look to one photo. You get a small preview of the untouched photo, the look's slider values, and a first automatic suggestion. " +
        "Return the value for each slider so that the finished photo has the look's mood and suits this particular photo: good brightness on the subject, believable skin, no clipped highlights, and night kept as night. " +
        "Every slider runs from -100 to 100 and 0 changes nothing. Exposure 100 is 3 stops brighter. Positive warmth is warmer, positive tint is pinker. Stay close to the look: change only what this photo needs."

    fun ask(look: String, values: Edit, pre: Pre): String = JSONObject().put("look", look).put("lookValues", JSONObject().apply { MAY.forEach { put(it.key, values[it]) } })
        .put("firstSuggestion", if (pre.isZero) "The look already fits this photo." else pre.reason).toString()

    /** The shape the answer has to have, as a JSON schema. */
    fun schema(): Map<String, Any> = mapOf(
        "type" to "object", "additionalProperties" to false, "required" to listOf("values", "reason"),
        "properties" to mapOf(
            "values" to mapOf("type" to "object", "additionalProperties" to false, "required" to MAY.map { it.key }, "properties" to MAY.associate { it.key to mapOf("type" to "integer", "description" to "${it.label}, ${it.min} to ${it.max}") }),
            "reason" to mapOf("type" to "string", "description" to "Why, for the photographer: at most 12 plain words, no slider numbers"),
        ),
    )

    /** An answer that can be used. */
    data class Answer(val edit: Edit, val reason: String)

    /**
     * Reads the answer onto [look]. One wrong thing anywhere, and the whole answer is thrown away: a value missing,
     * out of range, not a whole number, or a slider that doesn't exist. The app then uses its own result.
     */
    fun read(text: String, look: Edit): Answer? {
        val o = runCatching { JSONObject(text) }.getOrNull() ?: return null
        val v = o.optJSONObject("values") ?: return null
        val known = MAY.associateBy { it.key }
        if (v.keys().asSequence().toSet() != known.keys) return null
        if (o.keys().asSequence().any { it != "values" && it != "reason" }) return null
        var e = look
        for ((k, p) in known) {
            val n = v.opt(k) as? Number ?: return null
            val d = n.toDouble(); if (!d.isFinite() || d != floor(d) || d < p.min || d > p.max) return null
            e = e.with(p, d.toInt())
        }
        val said = (o.opt("reason") as? String ?: return null).replace(Regex("\\s+"), " ").trim().take(120)
        return Answer(e, said.ifEmpty { "Fitted online" })
    }
}

/** How many previews went out, counted by calendar month, and the limit the user set (0 = none). */
data class Usage(val month: String, val sent: Int, val cap: Int) {
    fun at(now: String) = if (month == now) this else copy(month = now, sent = 0)
    val full get() = cap in 1..sent
}
