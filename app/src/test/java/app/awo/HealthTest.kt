package app.awo

import app.awo.edit.Edit
import app.awo.edit.Health
import app.awo.edit.Param
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The health check for looks: it says where a look harms photos, and only where it harms enough of them. */
class HealthTest {
    private fun grey(v: Int) = (255 shl 24) or (v shl 16) or (v shl 8) or v

    @Test fun measuringAPicture() {
        // A quarter pure white, a quarter pure black, a quarter pure red, a quarter mid grey
        val px = IntArray(100) { i -> when (i / 25) { 0 -> grey(255); 1 -> grey(0); 2 -> (255 shl 24) or (255 shl 16); else -> grey(128) } }
        val m = Health.measure(px)
        assertEquals(.25f, m.white, 1e-4f); assertEquals(.25f, m.black, 1e-4f); assertEquals(.25f, m.loud, 1e-4f)
    }

    @Test fun aLookThatBlowsOutBrightPhotosIsCaught() {
        // Ten photos: six bright ones lose a tenth of the picture to white, the dark ones are untouched
        val before = List(10) { Health.Measure(if (it < 6) .7f else .2f, .01f, .01f, 0f) }
        val after = before.mapIndexed { i, m -> if (i < 6) m.copy(white = m.white + .1f) else m }
        val f = Health.check(before, after).single()
        assertEquals(Health.Fault.Highlights, f.fault); assertEquals(6, f.count); assertEquals("bright", f.mostly)
        assertEquals("Ember blows out the highlights on 6 of the 10 photos tried, mostly bright ones", f.words("Ember"))
    }

    @Test fun aSliverOrAFewPhotosIsNotAFault() {
        val before = List(10) { Health.Measure(.5f, 0f, 0f, 0f) }
        // A sliver of white on every photo, and a sky lost on only one
        assertTrue(Health.check(before, before.map { it.copy(white = .01f) }).isEmpty())
        assertTrue(Health.check(before, before.mapIndexed { i, m -> if (i == 0) m.copy(white = .3f) else m }).isEmpty())
        // Harm spread over bright and dark photos alike names neither
        val mixed = List(10) { Health.Measure(if (it % 2 == 0) .8f else .1f, 0f, 0f, 0f) }
        assertNull(Health.check(mixed, mixed.map { it.copy(black = .2f) }).single().mostly)
    }

    @Test fun theFixesEaseTheLookInsideItsLimits() {
        val e = Edit().with(Param.Highlights, 20).with(Param.Whites, -95)
        val eased = Health.Fault.Highlights.ease(e)
        assertEquals(-5, eased[Param.Highlights]); assertEquals(-100, eased[Param.Whites])
        assertEquals(20, Health.Fault.Shadows.ease(Edit())[Param.Shadows])
        assertEquals(-15, Health.Fault.Colour.ease(Edit())[Param.Saturation])
        assertEquals(listOf(0, 2, 5, 7), Health.spread(List(10) { it }, 4))
    }
}
