package app.awo

import app.awo.ui.gallery.dayRows
import org.junit.Assert.assertEquals
import org.junit.Test

class DayRowsTest {
    private val any = { _: Int -> true }

    @Test fun smallDaysShareARowWhileTheyFit() {
        // Three columns: 1 + 1, then a full day, then 2 + 1, then a 1 that can't join the 3 after it
        assertEquals(listOf(0..1, 2..2, 3..4, 5..5, 6..6), dayRows(listOf(1, 1, 5, 2, 1, 1, 3), 3, any))
    }

    @Test fun aDayThatFillsARowKeepsItsOwn() {
        assertEquals(listOf(0..0, 1..1, 2..2), dayRows(listOf(3, 3, 6), 3, any))
    }

    @Test fun aLoneSmallDayStaysAsItWas() {
        assertEquals(listOf(0..0, 1..1), dayRows(listOf(1, 4), 3, any))
    }

    @Test fun aRowNeverTakesMoreThanItHolds() {
        // Four columns: 2 + 2, then 1 + 2 (a third day of 2 would make 5)
        assertEquals(listOf(0..1, 2..3, 4..4), dayRows(listOf(2, 2, 1, 2, 2), 4, any))
    }

    @Test fun aDayTooNarrowForItsDateStandsAlone() {
        // At four columns one photo is too narrow for a date; two are wide enough
        val counts = listOf(1, 2, 2, 1)
        assertEquals(listOf(0..0, 1..2, 3..3), dayRows(counts, 4) { d -> counts[d] >= 2 })
    }

    @Test fun aDayWithMoreToSayKeepsItsOwnRow() {
        // Day 1 has new Auto-style copies to mention, so days 0 and 2 can't reach each other past it
        assertEquals(listOf(0..0, 1..1, 2..3), dayRows(listOf(1, 1, 1, 1), 3) { d -> d != 1 })
    }

    @Test fun noDaysNoRows() {
        assertEquals(emptyList<IntRange>(), dayRows(emptyList(), 3, any))
    }
}
