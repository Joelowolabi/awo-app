package app.awo

import app.awo.data.exifTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/** A photo shared to the app keeps the time it was taken, read from its EXIF date, so its copy sorts where it belongs. */
class SharedTest {
    private val lagos = ZoneId.of("Africa/Lagos")

    @Test fun readsTheDateInThePhonesZone() {
        assertEquals(ZonedDateTime.of(2026, 12, 19, 14, 3, 22, 0, lagos).toInstant().toEpochMilli(), exifTime("2026:12:19 14:03:22", null, lagos))
    }

    @Test fun anOffsetTheCameraWroteWins() {
        val utc = ZonedDateTime.of(2026, 12, 19, 13, 3, 22, 0, ZoneId.of("UTC")).toInstant().toEpochMilli()
        assertEquals(utc, exifTime("2026:12:19 14:03:22", "+01:00", ZoneId.of("Asia/Tokyo")))
        assertEquals(utc, exifTime(" 2026:12:19 14:03:22 ", " +01:00", ZoneId.of("Asia/Tokyo")))
    }

    @Test fun aBrokenOffsetFallsBackToThePhonesZone() {
        assertEquals(exifTime("2026:12:19 14:03:22", null, lagos), exifTime("2026:12:19 14:03:22", "soon", lagos))
    }

    @Test fun noDateOrABrokenOneIsNull() {
        assertNull(exifTime(null, null, lagos))
        assertNull(exifTime("", "+01:00", lagos))
        assertNull(exifTime("0000:00:00 00:00:00", null, lagos))
        assertNull(exifTime("2026-12-19T14:03:22", null, lagos))
    }
}
