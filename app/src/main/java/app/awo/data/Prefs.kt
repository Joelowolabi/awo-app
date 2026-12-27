package app.awo.data

import android.content.Context
import android.content.SharedPreferences
import app.awo.ui.theme.ThemeMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** The settings and small remembered choices. A key-value store; [changes] ticks whenever any of them changes. */
class Prefs private constructor(private val sp: SharedPreferences) {
    private val _changes = MutableStateFlow(0)
    val changes: StateFlow<Int> = _changes

    private fun put(f: SharedPreferences.Editor.() -> Unit) { sp.edit().apply(f).apply(); _changes.value++ }

    fun string(key: String): String? = sp.getString(key, null)
    fun set(key: String, v: String?) = put { putString(key, v) }
    fun bool(key: String, default: Boolean = false) = sp.getBoolean(key, default)
    fun set(key: String, v: Boolean) = put { putBoolean(key, v) }
    fun long(key: String, default: Long = 0) = sp.getLong(key, default)
    fun set(key: String, v: Long) = put { putLong(key, v) }
    fun int(key: String, default: Int = 0) = sp.getInt(key, default)
    fun set(key: String, v: Int) = put { putInt(key, v) }

    /** Gallery grid density: 3, 4 or 6 columns. 3 is the design default. */
    var columns: Int get() = int("columns", 3).takeIf { it in COLUMN_STEPS } ?: 3; set(v) = set("columns", v)

    /** The filter the gallery opens with (Settings). */
    var defaultFilter: PhotoFilter
        get() = runCatching { PhotoFilter.valueOf(string("defaultFilter") ?: "") }.getOrDefault(PhotoFilter.Camera)
        set(v) = set("defaultFilter", v.name)

    /** True once the photo permission has been asked for, so a later denial reads as "denied", not "not asked". */
    var askedForPhotos: Boolean get() = bool("askedForPhotos"); set(v) = set("askedForPhotos", v)

    var quality: Int get() = int("quality", 95).coerceIn(90, 100); set(v) = set("quality", v.coerceIn(90, 100))
    var keepLook: Boolean get() = bool("keepLook", true); set(v) = set("keepLook", v)
    var histogram: Boolean get() = bool("histogram"); set(v) = set("histogram", v)
    var haptics: Boolean get() = bool("haptics", true); set(v) = set("haptics", v)
    var theme: ThemeMode
        get() = runCatching { ThemeMode.valueOf(string("theme") ?: "") }.getOrDefault(ThemeMode.System)
        set(v) = set("theme", v.name)

    /** The card on a photo that says how its look was fitted. Closed once, it stays closed until it is asked for. */
    var fitCard: Boolean get() = bool("fitCard", true); set(v) = set("fitCard", v)

    /** Gemini Nano on the phone, for a better idea of what a photo shows. */
    var nano: Boolean get() = bool("nano"); set(v) = set("nano", v)
    /** Online smart. Off unless the user turns it on. */
    var online: Boolean get() = bool("online"); set(v) = set("online", v)

    /** The look in front of the gallery's look stack, and the one the viewer holds while swiping. */
    var activeLook: String? get() = string("activeLook"); set(v) = set("activeLook", v)

    companion object {
        val COLUMN_STEPS = listOf(3, 4, 6)
        @Volatile private var one: Prefs? = null
        operator fun invoke(context: Context): Prefs = one ?: synchronized(this) {
            one ?: Prefs(context.applicationContext.getSharedPreferences("awo", Context.MODE_PRIVATE)).also { one = it }
        }
    }
}
