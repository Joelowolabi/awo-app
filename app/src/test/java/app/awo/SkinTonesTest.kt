package app.awo

import app.awo.edit.SkinTones
import app.awo.ui.components.readNumber
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** Skin tone reads the skin from the faces found, and knows where each person is; typed values read safely. */
class SkinTonesTest {
    private fun argb(r: Int, g: Int, b: Int) = (255 shl 24) or (r shl 16) or (g shl 8) or b

    /** A made-up portrait in plain colours: a face against a wall of much the same hue, dark clothes below it. */
    private fun staircase(): Pair<IntArray, Int> {
        val w = 200; val h = 300; val px = IntArray(w * h) { argb(163, 129, 94) }
        for (y in 60 until 100) for (x in 90 until 120) px[y * w + x] = argb(96, 70, 55)
        for (y in 100 until 300) for (x in 80 until 130) px[y * w + x] = argb(30, 36, 46)
        return px to w
    }

    @Test fun readsTheSkinFromTheFaceNotTheWall() {
        val (px, w) = staircase()
        val t = SkinTones.of(px, w, listOf(floatArrayOf(90 / 200f, 60 / 300f, 120 / 200f, 100 / 300f)), p3 = false).tones.single()
        val skin = SkinTones.lab(argb(96, 70, 55), false); val wall = SkinTones.lab(argb(163, 129, 94), false)
        assertEquals(skin[0], t.l, 1e-3f); assertEquals(skin[1], t.a, 1e-3f); assertEquals(skin[2], t.b, 1e-3f)
        // The wall is far outside the reach in lightness: it can't count as this skin
        assertTrue(abs(wall[0] - t.l) > 2 * t.reachL)
    }

    @Test fun thePersonIsBelowTheirFace() {
        val (px, w) = staircase()
        val z = SkinTones.of(px, w, listOf(floatArrayOf(.45f, .2f, .6f, .33f)), p3 = false).tones.single().zone
        assertTrue(z[0] < .45f && z[2] > .6f)                 // wider than the face
        assertTrue(z[1] < .2f && z[3] > .9f)                  // from above the head to the feet
    }

    @Test fun noFacesNoSkin() {
        val (px, w) = staircase()
        assertTrue(SkinTones.of(px, w, emptyList(), p3 = false).isEmpty)
    }

    @Test fun atMostFourPeopleLargestFirst() {
        val (px, w) = staircase()
        val faces = (0 until 6).map { i -> floatArrayOf(.45f, .2f, .45f + .02f * (i + 1), .2f + .02f * (i + 1)) }
        val t = SkinTones.of(px, w, faces, p3 = false).tones
        assertEquals(4, t.size)
        assertTrue(t[0].zone[2] - t[0].zone[0] > t[3].zone[2] - t[3].zone[0])
    }

    @Test fun typedValues() {
        assertEquals(12, readNumber("12")); assertEquals(12, readNumber("+12"))
        assertEquals(-8, readNumber("−8")); assertEquals(-8, readNumber("-8"))
        assertNull(readNumber("")); assertNull(readNumber("-")); assertNull(readNumber("1-2"))
    }
}
