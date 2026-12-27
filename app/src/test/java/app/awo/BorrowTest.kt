package app.awo

import app.awo.edit.Analysis
import app.awo.edit.Borrow
import app.awo.edit.Group
import app.awo.edit.Param
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A look from any picture: its shadows' and highlights' colour, its saturation and its lifted blacks come across. */
class BorrowTest {
    private fun rgb(r: Int, g: Int, b: Int) = (255 shl 24) or (r shl 16) or (g shl 8) or b
    private val w = 60

    @Test fun aTealAndOrangeStillGivesTealShadowsAndWarmHighlights() {
        // A third teal-grey shadow, a third mid grey, a third warm-white highlight, with a little texture
        val px = IntArray(w * w) { i -> val k = (i % 7) - 3; when (i / w / (w / 3)) { 0 -> rgb(38 + k, 58 + k, 62 + k); 1 -> rgb(128 + k, 128 + k, 128 + k); else -> rgb(235 + k, 214 + k, 196 + k) } }
        val r = Borrow.read(px, w)
        val e = Borrow.look(r, emptyList(), "Still").edit
        assertTrue("shadow hue ${e[Param.ShadowTintHue]}", e[Param.ShadowTintHue] in 185..205)
        assertTrue("highlight hue ${e[Param.HighlightTintHue]}", e[Param.HighlightTintHue] in 8..30)
        assertTrue("amounts ${e[Param.ShadowTintAmount]} ${e[Param.HighlightTintAmount]}", e[Param.ShadowTintAmount] in 18..34 && e[Param.HighlightTintAmount] in 25..43)
        // Its darkest is a lifted teal grey, so the blacks are lifted too
        assertTrue("fade ${e[Param.Fade]}", e[Param.Fade] > 40)
        val l = Borrow.look(r, emptyList(), "Still")
        assertTrue(Group.Grading in l.groups && l.adaptive.enabled)
        assertEquals(r.tones.mean, l.adaptive.target!!.brightness, 1e-6f)
    }

    @Test fun aGreyPictureMakesABlackAndWhiteLookAndNoGrading() {
        val px = IntArray(w * w) { i -> val v = (i % w) * 255 / (w - 1); rgb(v, v, v) }
        val e = Borrow.look(Borrow.read(px, w), emptyList(), "Grey").edit
        assertEquals(-100, e[Param.Saturation]); assertEquals(0, e[Param.ShadowTintAmount]); assertEquals(0, e[Param.HighlightTintAmount]); assertEquals(0, e[Param.Fade])
    }

    @Test fun saturationIsMeasuredAgainstYourOwnPhotos() {
        val px = IntArray(w * w) { i -> if (i % 2 == 0) rgb(200, 80, 60) else rgb(60, 120, 200) }
        val r = Borrow.read(px, w)
        fun yours(s: Float) = List(3) { Analysis.measure(IntArray(16 * 16) { rgb(120, 120, 120) }, 16).copy(saturation = s) }
        val calm = Borrow.look(r, yours(r.tones.saturation * 2f), "A").edit[Param.Saturation]
        val loud = Borrow.look(r, yours(r.tones.saturation / 1.5f), "B").edit[Param.Saturation]
        assertTrue("calm $calm loud $loud", calm < 0 && loud > 0)
        assertEquals(0, Borrow.look(r, yours(r.tones.saturation), "C").edit[Param.Saturation])
    }
}
