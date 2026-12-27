package app.awo

import app.awo.edit.Burst
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** The best of a burst: the same picture a moment apart is one burst, and the sharpest, best-lit shot is kept. */
class BurstTest {
    private val w = 96

    /** A made-up picture: soft shapes and fine texture, [blur] times softened, [gain] times as bright. */
    private fun picture(seed: Int = 1, blur: Int = 0, gain: Float = 1f, shift: Int = 0): IntArray {
        val r = Random(seed)
        var v = FloatArray(w * w) { i -> val x = i % w + shift; val y = i / w; .45f + .25f * kotlin.math.sin(x / 9f) * kotlin.math.cos(y / 13f) + r.nextFloat() * .12f }
        repeat(blur) { val b = v.copyOf(); for (y in 1 until w - 1) for (x in 1 until w - 1) { val i = y * w + x; b[i] = (v[i] * 4 + v[i - 1] + v[i + 1] + v[i - w] + v[i + w]) / 8 }; v = b }
        return IntArray(v.size) { i -> val g = (v[i] * gain * 255).toInt().coerceIn(0, 255); (255 shl 24) or (g shl 16) or (g shl 8) or g }
    }

    @Test fun theSharpestOfABurstIsKept() {
        val s = listOf(Burst.judge(1000, picture(blur = 2), w), Burst.judge(1400, picture(), w), Burst.judge(1800, picture(blur = 1), w))
        assertEquals(listOf(listOf(0, 1, 2)), Burst.groups(s))
        assertEquals(1, Burst.best(s, listOf(0, 1, 2)))
    }

    @Test fun aShotBlownToWhiteLosesToASlightlySofterOne() {
        val s = listOf(Burst.judge(1000, picture(gain = 2.4f), w), Burst.judge(1500, picture(blur = 1), w))
        assertTrue(s[0].clipped > .3f)
        assertEquals(1, Burst.best(s, listOf(0, 1)))
    }

    @Test fun anotherPictureOrAnotherMomentIsNotTheSameBurst() {
        // A different scene a second later, the same scene a minute later, and a cloud passing over the same scene
        val a = Burst.judge(1000, picture(1), w)
        assertTrue(Burst.groups(listOf(a, Burst.judge(2000, picture(7, shift = 40), w))).isEmpty())
        assertTrue(Burst.groups(listOf(a, Burst.judge(61_000, picture(1), w))).isEmpty())
        assertEquals(1, Burst.groups(listOf(a, Burst.judge(2000, picture(1, gain = .8f), w))).size)
        // A shot with no time is never part of one
        assertTrue(Burst.groups(listOf(a, Burst.judge(0, picture(1), w))).isEmpty())
    }
}
