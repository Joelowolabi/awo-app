package app.awo.edit

import org.json.JSONObject

/**
 * The adaptive correction that comes before the look: moves the photo toward the
 * brightness, balance and contrast the look was made for. All zero when adaptation is off, and then
 * the engine skips it entirely, so plain looks stay exact.
 */
data class Pre(val stops: Float = 0f, val warmth: Float = 0f, val tint: Float = 0f, val contrast: Float = 0f, val reason: String = "") {
    val isZero get() = stops == 0f && warmth == 0f && tint == 0f && contrast == 0f
    /** How much it changes a photo, to find the one that shows it best. */
    val size get() = kotlin.math.abs(stops) / 1.5f + kotlin.math.abs(warmth) / 25f + kotlin.math.abs(tint) / 25f + kotlin.math.abs(contrast) / 30f
    fun scaled(k: Float) = if (k == 1f) this else Pre(stops * k, warmth * k, tint * k, contrast * k, reason)

    fun toJson(): JSONObject = JSONObject().put("stops", stops.toDouble()).put("warmth", warmth.toDouble()).put("tint", tint.toDouble()).put("contrast", contrast.toDouble()).put("reason", reason)
    companion object {
        fun fromJson(o: JSONObject?) = if (o == null) Pre() else Pre(o.optDouble("stops", 0.0).toFloat(), o.optDouble("warmth", 0.0).toFloat(), o.optDouble("tint", 0.0).toFloat(), o.optDouble("contrast", 0.0).toFloat(), o.optString("reason"))
    }
}

/** Everything needed to make the saved copy again from the untouched original. */
data class Recipe(
    val edit: Edit = Edit(), val intensity: Int = 100, val geometry: Geometry = Geometry(), val pre: Pre = Pre(),
    val lookId: String? = null, val lookName: String? = null,
    /** Its focus belongs to this photo, like [geometry]; how much blur and how deep can come from a look. */
    val portrait: Portrait = Portrait(),
    /** What is done to the subject or the background alone. */
    val parts: Parts = Parts(),
) {
    /** Nothing to do: the engine hands the pixels through untouched. */
    val isIdentity get() = (edit.isIdentity && parts.isOff || intensity == 0) && pre.isZero && geometry.isIdentity && portrait.isOff

    /** As it will look: a focus with nothing blurred changes nothing, so two recipes that differ only there are the same. */
    val seen get() = if (parts.isOff && portrait.isOff && portrait != Portrait()) copy(portrait = Portrait()) else this

    /** Something in it needs the subject cut out: portrait blur, or an edit of one part. */
    val cuts get() = !portrait.isOff || !parts.isOff

    /** The tools' values for [a]. */
    fun edit(a: Area) = if (a == Area.Photo) edit else parts[a]
    fun with(a: Area, e: Edit) = if (a == Area.Photo) copy(edit = e) else copy(parts = parts.with(a, e))

    fun toJson(): JSONObject = edit.toJson().put("intensity", intensity).put("geometry", geometry.toJson()).put("pre", pre.toJson())
        .put("lookId", lookId ?: JSONObject.NULL).put("lookName", lookName ?: JSONObject.NULL).put("portrait", portrait.toJson())
        .also { if (!parts.isOff) it.put("parts", parts.toJson()) }

    companion object {
        fun fromJson(o: JSONObject) = Recipe(
            editFromJson(o), o.optInt("intensity", 100).coerceIn(0, 100), Geometry.fromJson(o.optJSONObject("geometry")), Pre.fromJson(o.optJSONObject("pre")),
            if (o.isNull("lookId")) null else o.optString("lookId").ifEmpty { null }, if (o.isNull("lookName")) null else o.optString("lookName").ifEmpty { null },
            Portrait.fromJson(o.optJSONObject("portrait")), Parts.fromJson(o.optJSONObject("parts")),
        )
    }
}
