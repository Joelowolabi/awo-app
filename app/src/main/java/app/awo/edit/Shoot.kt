package app.awo.edit

import kotlin.math.abs

/**
 * One shoot, one feel. Photos taken one after another at the same event often come out a
 * little brighter, darker, warmer or cooler than each other, because the camera judged each one on its own. A batch
 * first evens them out towards what the shoot has in common, then the look goes on, so the set reads as one series.
 */
object Shoot {
    /** Photos taken within this of the one before are one shoot. */
    const val GAP = 45 * 60_000L
    /** Further than this from the shoot's middle, a photo was taken in other light, and is left as it is. */
    const val FAR_LIGHT = .2f; const val FAR_WARM = 40f

    /** The indices of [times] in shoots of two photos or more, each in the order taken; a photo with no time is in none. */
    fun groups(times: List<Long>): List<List<Int>> {
        val out = ArrayList<List<Int>>(); var now = ArrayList<Int>()
        for (i in times.indices.filter { times[it] > 0 }.sortedBy { times[it] }) {
            if (now.isNotEmpty() && times[i] - times[now.last()] > GAP) { if (now.size > 1) out += now; now = ArrayList() }
            now += i
        }
        if (now.size > 1) out += now
        return out
    }

    /** What a shoot has in common: the middle brightness, contrast, warmth and tint of its photos. */
    fun middle(photos: List<Analysis>): Target =
        Target(median(photos.map { it.mean }), median(photos.map { it.contrast }), Analysis.kelvinOf(median(photos.map { it.warm })), median(photos.map { it.tint }))

    /** Whether [a] was taken in the shoot's light, so that evening it out is right. */
    fun fits(a: Analysis, middle: Target) = abs(a.mean - middle.brightness) <= FAR_LIGHT && abs(a.warm - Analysis.warmOf(middle.kelvin)) <= FAR_WARM

    private fun median(v: List<Float>): Float { val s = v.sorted(); val n = s.size; return if (n == 0) 0f else if (n % 2 == 1) s[n / 2] else (s[n / 2 - 1] + s[n / 2]) / 2 }
}
