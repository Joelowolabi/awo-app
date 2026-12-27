package app.awo

import app.awo.edit.Edge
import app.awo.edit.Window
import org.junit.Assert.*
import org.junit.Test

class EdgeTest {
    private val w = 200; private val h = 160
    private fun grid(f: (Int, Int) -> Boolean) = BooleanArray(w * h) { f(it % w, it / w) }
    private fun look(f: (Int, Int) -> Float) = Edge.Look(Window(0, 0, w, h), FloatArray(w * h) { f(it % w, it / w) })
    private fun at(a: ByteArray, x: Int, y: Int) = (a[y * w + x].toInt() and 255) / 255f
    private val person = { x: Int, y: Int -> x in 60 until 130 && y >= 40 }
    private val light = FloatArray(w * h) { if (person(it % w, it / w)) .2f else .8f }

    @Test fun believedWhereItAgrees() {
        // The outline reaches four cells too far; the model has the edge right
        val e = Edge.of(w, h, grid { x, y -> x in 56 until 134 && y >= 36 }, light, listOf(look { x, y -> if (person(x, y)) 1f else 0f }))!!
        assertTrue(at(e.trust, 58, 100) > .9f); assertTrue(at(e.alpha, 57, 100) < .1f); assertTrue(at(e.alpha, 64, 100) > .9f)
    }

    @Test fun notBelievedAboutSomethingElse() {
        // It also keeps a boat to the right, which the outline leaves out: there the colours decide, on the left it still counts
        val e = Edge.of(w, h, grid(person), light, listOf(look { x, y -> if (person(x, y) || x >= 130 && y >= 100) 1f else 0f }))!!
        assertTrue(at(e.trust, 160, 140) < .1f); assertTrue(at(e.trust, 60, 70) > .9f)
        assertNull(Edge.of(w, h, grid(person), light, listOf(look { _, _ -> .5f })))
    }

    @Test fun looseHairIsALineAndAnEdgeIsNot() {
        val t = Edge.thin(FloatArray(w * h) { val x = it % w; if (x >= 120 || x == 50 || x == 51) .2f else .8f }, w, h)
        assertTrue(t[80 * w + 50] > .9f); assertTrue(t[80 * w + 30] < .01f)
        for (x in 112..128) assertTrue("the edge at $x", t[80 * w + x] < .01f)
    }

    @Test fun strandsAreOnlyLookedForAtTheHead() {
        val lines = FloatArray(w * h) { val y = it / w; if (y == 60 || y == 61 || y == 140 || y == 141) .1f else .8f }
        val e = Edge.of(w, h, grid(person), lines, listOf(look { x, y -> if (person(x, y)) 1f else 0f }), listOf(Window(40, 20, 150, 90)))!!
        assertTrue(at(e.lines, 50, 60) > .9f); assertEquals(0f, at(e.lines, 50, 140), 0f)
    }

    @Test fun openArmsDontMakeTheHeadLonger() {
        // Standing with the arms out, 20 wide and 100 high: the hip, half way down, is out of reach. Cut off at the waist, it isn't
        val open = grid { x, y -> y in 40 until 140 && (x in 90 until 110 || y in 45 until 60 && x in 50 until 150) }
        assertEquals(82f, Edge.hairline(open, w, 40, 140), .01f)
        assertEquals(100f, Edge.hairline(grid { x, y -> y in 40 until 140 && x in 60 until 140 }, w, 40, 140), .01f)
    }

    @Test fun darkStonesBesideDarkTrousersDontComeAlong() {
        // The model sees this small figure at full size and has it right; the stones touch it and are as dark
        val stones = FloatArray(w * h) { val x = it % w; val y = it / w; if (person(x, y) || (y % 20 in 0..3 && x in 130 until 138 && y > 60)) .2f else .8f }
        val e = Edge.of(w, h, grid(person), stones, listOf(look { x, y -> if (person(x, y)) 1f else 0f }))!!
        assertTrue(at(e.trust, 132, 101) > .9f); for (x in 130..137) assertEquals("at $x", 0f, at(e.alpha, x, 101), .02f)
    }

    @Test fun aLookThatSawNoOneIsDropped() {
        // As at the waterfall: whole, the small figure is seen; cropped close, nobody is
        val small = { x: Int, y: Int -> x in 90 until 110 && y in 40 until 90 }; val near = FloatArray(w * h) { if (small(it % w, it / w)) .2f else .8f }
        val at = Window(70, 25, 130, 75); val e = Edge.of(w, h, grid(small), near, listOf(look { x, y -> if (small(x, y)) 1f else 0f }, Edge.Look(at, FloatArray(at.w * at.h))))!!
        assertTrue(at(e.alpha, 100, 45) > .9f); assertTrue(at(e.trust, 100, 45) > .9f)
    }

    @Test fun whereTwoLooksDisagreeNeitherIsBelieved() {
        val at = Window(40, 20, 150, 120)
        val hole = Edge.Look(at, FloatArray(at.w * at.h) { val x = at.l + it % at.w; val y = at.t + it / at.w; if (person(x, y) && !(x in 60 until 72 && y in 40 until 52)) 1f else 0f })
        val e = Edge.of(w, h, grid(person), light, listOf(look { x, y -> if (person(x, y)) 1f else 0f }, hole))!!
        assertTrue(at(e.trust, 65, 45) < .1f); assertTrue(at(e.trust, 100, 41) > .9f)
    }

    @Test fun aCloserLookFadesAtItsBorder() {
        val whole = look { x, y -> if (person(x, y)) 1f else 0f }; val at = Window(40, 20, 150, 100)
        val close = Edge.Look(at, FloatArray(at.w * at.h) { if (person(at.l + it % at.w, at.t + it / at.w)) 1f else 0f })
        val e = Edge.of(w, h, grid(person), light, listOf(whole, close))!!
        assertTrue(at(e.alpha, 90, 99) > .95f); assertTrue(at(e.alpha, 90, 101) > .95f); assertTrue(at(e.alpha, 41, 60) < .05f)
    }
}
