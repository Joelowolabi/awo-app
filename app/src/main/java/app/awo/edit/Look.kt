package app.awo.edit

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** What a photo shows. Looks can be tagged with these, and photos are sorted into them. */
enum class Scene(val key: String, val label: String) {
    People("people", "People"), Landscape("landscape", "Landscape"), Food("food", "Food"), Night("night", "Night"),
    Indoor("indoor", "Indoor"), Sky("sky", "Sky"), Architecture("architecture", "Architecture"), Other("other", "Other");
    companion object { fun of(key: String) = entries.firstOrNull { it.key == key } }
}

/** The brightness, contrast and white balance a look was made for. */
data class Target(val brightness: Float, val contrast: Float, val kelvin: Float, val tint: Float = 0f)

/** Whether and how far a look bends to fit each photo. */
data class Adaptive(val enabled: Boolean = true, val strength: Int = 100, val target: Target? = null)

/** A named set of adjustments. Geometry is never part of it. */
data class Look(
    val id: String = UUID.randomUUID().toString(), val name: String, val edit: Edit, val groups: Set<Group>, val intensity: Int = 100, val favourite: Boolean = false,
    val adaptive: Adaptive = Adaptive(), val scenes: Set<Scene> = emptySet(),
    /** The photo it is shown on: its library id, and its name in case the id changes. */
    val photoId: Long = 0, val created: Long = System.currentTimeMillis(), val updated: Long = created, val pos: Double = created.toDouble(),
    /** Portrait blur that goes on with the look; off when it has none. The focus is only kept for [photoId], where it was chosen. */
    val portrait: Portrait = Portrait(),
    /** Blur every photo the look goes on, not only those with people in them. */
    val everywhere: Boolean = false,
) {
    /** The look as it would be applied: values from groups it doesn't include are left out. */
    val applied: Edit get() = edit.only(groups)

    /** The look's colours. Its portrait blur depends on the photo, so Styler adds that. */
    fun recipe(intensity: Int = this.intensity, pre: Pre = Pre()) = Recipe(applied, intensity, pre = pre, lookId = id, lookName = name)

    /** The shared file format. */
    fun toJson(): JSONObject = JSONObject().put("schema", SCHEMA).put("id", id).put("name", name).put("intensity", intensity).put("favourite", favourite)
        .put("groups", JSONArray(Group.entries.filter { it in groups }.map { it.key }))
        .apply { val e = edit.toJson(); for (k in e.keys()) put(k, e.get(k)) }
        .put("adaptive", JSONObject().put("enabled", adaptive.enabled).put("strength", adaptive.strength).apply {
            adaptive.target?.let { put("target", JSONObject().put("meanBrightness", it.brightness.round()).put("contrast", it.contrast.round()).put("whiteBalanceK", Math.round(it.kelvin)).put("tint", it.tint.round())) }
        })
        .put("sceneTags", JSONArray(Scene.entries.filter { it in scenes }.map { it.key }))
        .apply { if (!portrait.isOff) put("portrait", blurJson(portrait.anywhere)) }

    private fun blurJson(p: Portrait) = p.toJson().put("everyPhoto", everywhere)

    /** What the app keeps: the file format plus what only this phone knows. */
    fun toStored(): JSONObject = toJson().put("photo", photoId).put("created", created).put("updated", updated)
        .apply { if (!portrait.isOff) put("portrait", blurJson(portrait)) }

    companion object {
        const val SCHEMA = 1

        /** Reads one look. Null when it isn't one; unknown fields are ignored, so newer files still open. */
        fun fromJson(o: JSONObject, pos: Double? = null): Look? {
            val name = o.optString("name").trim().ifEmpty { return null }
            if (!o.has("values") && !o.has("curve") && !o.has("mixer")) return null
            val groups = o.optJSONArray("groups")?.strings()?.mapNotNull { k -> Group.entries.firstOrNull { it.key == k } }?.toSet() ?: Group.entries.toSet()
            val a = o.optJSONObject("adaptive"); val t = a?.optJSONObject("target")
            val created = o.optLong("created", System.currentTimeMillis())
            return Look(
                o.optString("id").ifEmpty { UUID.randomUUID().toString() }, name.take(40), editFromJson(o), groups, o.optInt("intensity", 100).coerceIn(0, 100), o.optBoolean("favourite"),
                Adaptive(a?.optBoolean("enabled", true) ?: false, a?.optInt("strength", 100)?.coerceIn(0, 100) ?: 100, t?.let { Target(it.optDouble("meanBrightness", .45).toFloat(), it.optDouble("contrast", .22).toFloat(), it.optDouble("whiteBalanceK", 5500.0).toFloat(), it.optDouble("tint", 0.0).toFloat()) }),
                o.optJSONArray("sceneTags")?.strings()?.mapNotNull { Scene.of(it) }?.toSet() ?: emptySet(),
                o.optLong("photo"), created, o.optLong("updated", created), pos ?: created.toDouble(),
                Portrait.fromJson(o.optJSONObject("portrait")), o.optJSONObject("portrait")?.optBoolean("everyPhoto") ?: false,
            )
        }

        /** One look, or a backup of many. Throws [IllegalArgumentException] when there are none in it. */
        fun readFile(text: String): List<Look> {
            val o = runCatching { JSONObject(text) }.getOrNull() ?: throw IllegalArgumentException("not JSON")
            val many = o.optJSONArray("looks")
            val list = if (many != null) (0 until many.length()).mapNotNull { many.optJSONObject(it)?.let { j -> fromJson(j) } } else listOfNotNull(fromJson(o))
            require(list.isNotEmpty()) { "no looks" }
            return list
        }

        fun writeAll(looks: List<Look>): String = JSONObject().put("schema", SCHEMA).put("looks", JSONArray(looks.map { it.toJson() })).toString(2)
    }
}

private fun JSONArray.strings() = (0 until length()).map { optString(it) }
private fun Float.round() = Math.round(this * 1000) / 1000.0
