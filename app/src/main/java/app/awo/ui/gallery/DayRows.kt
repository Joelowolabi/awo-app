package app.awo.ui.gallery

/**
 * Which days of the grid share a row. Days with fewer photos than a row go side by side while they fit, each keeping
 * its date over its own photos, so a day of one or two photos doesn't leave most of its row empty. A day that fills a
 * row keeps its own, and so does any day [canShare] turns down: one too narrow for its date, or one whose header has
 * more to say than its date.
 *
 * [counts] is each day's number of photos, newest day first. Returns runs of day indices in order: a run of two or
 * more days shares a row; a run of one is a day as before, its date across the whole width.
 */
internal fun dayRows(counts: List<Int>, columns: Int, canShare: (day: Int) -> Boolean): List<IntRange> {
    val out = ArrayList<IntRange>(counts.size)
    var d = 0
    while (d < counts.size) {
        var e = d; var sum = 0
        while (e < counts.size) {
            val n = counts[e]
            if (n >= columns || !canShare(e) || sum + n > columns) break
            sum += n; e++
        }
        if (e - d >= 2) { out += d until e; d = e } else { out += d..d; d++ }
    }
    return out
}
