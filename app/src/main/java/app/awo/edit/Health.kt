package app.awo.edit

/**
 * A health check for looks. A look is tried on a spread of the user's photos and
 * compared with each photo as it was: where it loses the brightest part of the picture to pure white, the darkest to pure
 * black, or pushes colours past what the file can hold, on enough of them to matter, it is said in one line, with a fix.
 */
object Health {
    /** Newly lost, as a share of the picture, before a photo counts as harmed: a sliver of sun is fine, a sky is not. */
    const val LOST = .02f
    /** How many of the photos tried must be harmed, and at least how many, before it is said. */
    const val SHARE = .2f; const val FEW = 2
    /** A photo brighter or darker than this on average is a bright or a dark one. */
    const val BRIGHT = .55f; const val DARK = .3f

    /** One photo, measured: its average brightness and the share of it that is pure white, pure black and colour past the limit. */
    data class Measure(val mean: Float, val white: Float, val black: Float, val loud: Float)

    enum class Fault(val says: String, val fix: String) {
        Highlights("blows out the highlights", "Soften its highlights"),
        Shadows("crushes the shadows", "Open its shadows"),
        Colour("pushes colours past what the photo can hold", "Calm its colours");

        /** The look's values with this fault eased, inside each value's limits. */
        fun ease(e: Edit): Edit = when (this) {
            Highlights -> e.with(Param.Highlights, e[Param.Highlights] - 25).with(Param.Whites, e[Param.Whites] - 15)
            Shadows -> e.with(Param.Shadows, e[Param.Shadows] + 20).with(Param.Blacks, e[Param.Blacks] + 15)
            Colour -> e.with(Param.Saturation, e[Param.Saturation] - 15).with(Param.Vibrance, e[Param.Vibrance] - 10)
        }
    }

    /** A fault found: on [count] of the [of] photos tried, and which kind of photo it mostly happens on, if one. */
    data class Finding(val fault: Fault, val count: Int, val of: Int, val mostly: String?) {
        fun words(look: String) = "$look ${fault.says} on $count of the $of photos tried" + (mostly?.let { ", mostly $it ones" } ?: "")
    }

    /** From pixels (ARGB): how the photo stands. */
    fun measure(px: IntArray): Measure {
        var sum = 0.0; var white = 0; var black = 0; var loud = 0
        for (c in px) {
            val r = (c shr 16 and 255) / 255f; val g = (c shr 8 and 255) / 255f; val b = (c and 255) / 255f
            val y = .2126f * r + .7152f * g + .0722f * b; sum += y
            val hi = maxOf(r, g, b); val lo = minOf(r, g, b)
            if (y > .99f) white++ else if (y < .01f) black++
            // A colour past the limit: one channel at its end while the colour is strong
            else if ((hi > .995f || lo < .005f) && hi - lo > .5f) loud++
        }
        val n = px.size.coerceAtLeast(1).toFloat()
        return Measure((sum / n).toFloat(), white / n, black / n, loud / n)
    }

    /** What is wrong with a look, from each photo as it was ([before]) and with the look ([after]), worst first. */
    fun check(before: List<Measure>, after: List<Measure>): List<Finding> {
        val n = before.size.coerceAtMost(after.size); if (n == 0) return emptyList()
        val out = ArrayList<Finding>()
        for (f in Fault.entries) {
            val harmed = (0 until n).filter { i ->
                val a = before[i]; val b = after[i]
                when (f) { Fault.Highlights -> b.white - a.white; Fault.Shadows -> b.black - a.black; Fault.Colour -> b.loud - a.loud } > LOST
            }
            if (harmed.size < FEW || harmed.size < SHARE * n) continue
            val bright = harmed.count { before[it].mean > BRIGHT }; val dark = harmed.count { before[it].mean < DARK }
            val mostly = when { bright * 3 >= harmed.size * 2 -> "bright"; dark * 3 >= harmed.size * 2 -> "dark"; else -> null }
            out += Finding(f, harmed.size, n, mostly)
        }
        return out.sortedByDescending { it.count }
    }

    /** [count] photos picked evenly from [all], so the test sees a spread of the library and not one afternoon. */
    fun <T> spread(all: List<T>, count: Int): List<T> = if (all.size <= count) all else List(count) { all[it * all.size / count] }
}
