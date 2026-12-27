package app.awo.edit

import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/** The sun's light when a photo was taken. */
enum class SunLight(val key: String, val label: String) {
    Day("day", "Daylight"), Golden("golden", "Golden hour"), Blue("blue", "Blue hour"), Night("night", "Night");
    companion object { fun of(key: String?) = entries.firstOrNull { it.key == key } }
}

/**
 * Where the sun was, from a photo's time and place, worked out on the phone. A golden-hour
 * photo is warm because of the light it was taken in, not because the camera got it wrong, so adapting leaves that alone.
 */
object Sun {
    /**
     * The sun's height above the horizon, in degrees, at [utcMillis] seen from [lat], [lon]: the US Naval Observatory's
     * short method, good to well under a degree, which is far finer than the hours told apart here.
     */
    fun elevation(utcMillis: Long, lat: Double, lon: Double): Double {
        val d = utcMillis / 86_400_000.0 - 10_957.5                       // days since noon on 1 January 2000
        val g = Math.toRadians(357.529 + .98560028 * d)                    // the sun's mean anomaly
        val q = 280.459 + .98564736 * d                                    // its mean longitude
        val l = Math.toRadians(q + 1.915 * sin(g) + .020 * sin(2 * g))     // its longitude along the ecliptic
        val e = Math.toRadians(23.439 - .00000036 * d)                     // the tilt of the Earth
        val ra = atan2(cos(e) * sin(l), cos(l)); val dec = asin(sin(e) * sin(l))
        val sidereal = Math.toRadians((280.46061837 + 360.98564736629 * d + lon) % 360)
        val la = Math.toRadians(lat)
        return Math.toDegrees(asin(sin(la) * sin(dec) + cos(la) * cos(dec) * cos(sidereal - ra)))
    }

    /** Above 6° is day; from 6° to 4° below the horizon is golden hour; to 8° below, blue hour; then night. */
    fun light(utcMillis: Long, lat: Double, lon: Double): SunLight = elevation(utcMillis, lat, lon).let { h ->
        when { h > 6 -> SunLight.Day; h > -4 -> SunLight.Golden; h > -8 -> SunLight.Blue; else -> SunLight.Night }
    }
}
