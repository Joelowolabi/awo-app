package app.awo

import app.awo.edit.Area
import app.awo.edit.Band
import app.awo.edit.Curves
import app.awo.edit.Edit
import app.awo.edit.Hsl
import app.awo.edit.Param
import app.awo.edit.Parts
import app.awo.edit.Portrait
import app.awo.edit.Recipe
import app.awo.edit.Spot
import app.awo.edit.Tables
import app.awo.edit.ToneCurve
import app.awo.edit.plus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Editing one part of a photo (edit/Parts.kt). */
class PartsTest {
    @Test fun aPartGoesOnFromTheWholePhoto() {
        val e = Edit().with(Param.Shadows, 30).with(Param.Exposure, 80).with(Band.Blue, Hsl(0, -40, 0)) + Edit().with(Param.Shadows, 90).with(Param.Exposure, 70).with(Param.Blending, 70).with(Band.Blue, Hsl(5, 40, 0))
        assertEquals("held at the end of its range", 100, e[Param.Shadows]); assertEquals("light only adds up", 150, e[Param.Exposure])
        assertEquals("from its own middle", 70, e[Param.Blending]); assertEquals(Hsl(5, 0, 0), e.hsl(Band.Blue))
        val back = Edit().with(Param.Contrast, 25) + Edit().with(Param.Contrast, -25)
        assertTrue("undone is untouched", back.isIdentity); assertEquals(e, e + Edit())
    }

    @Test fun twoTintsAddLikeColours() {
        fun tint(hue: Int, n: Int) = Edit().with(Param.MidTintHue, hue).with(Param.MidTintAmount, n)
        val same = tint(40, 20) + tint(40, 30); assertEquals(50, same[Param.MidTintAmount]); assertEquals(40, same[Param.MidTintHue])
        assertEquals("opposites cancel", 0, (tint(40, 30) + tint(220, 30))[Param.MidTintAmount])
        val turned = tint(0, 30) + tint(90, 30); assertEquals(45, turned[Param.MidTintHue]); assertEquals(42, turned[Param.MidTintAmount])
    }

    @Test fun curvesRunOneAfterTheOther() {
        val up = Curves(ToneCurve(listOf(0 to 0, 128 to 170, 255 to 255))); val down = Curves(ToneCurve(listOf(0 to 0, 170 to 128, 255 to 255)))
        val a = Tables.curveLut(up); val both = Tables.curveLut(listOf(up, Curves(), down))
        assertTrue(a[128 * 4 + 3] > .64f); assertEquals("there and back", 128 / 255f, both[128 * 4 + 3], .01f)
        for (i in 0 until 1024) assertEquals(a[i], Tables.curveLut(listOf(Curves(), up))[i], 0f)
    }

    @Test fun partsAreKeptWithThePhoto() {
        val r = Recipe(Edit().with(Param.Contrast, 10), portrait = Portrait(0, Spot(.3f, .4f))).with(Area.Subject, Edit().with(Param.Exposure, 25)).with(Area.Background, Edit().with(Param.Saturation, -60).with(Param.Vignette, -40))
        assertEquals("a vignette belongs to the whole picture", 0, r.edit(Area.Background)[Param.Vignette]); assertEquals(10, r.edit(Area.Photo)[Param.Contrast])
        assertEquals(r, Recipe.fromJson(r.toJson())); assertFalse(r.isIdentity); assertTrue(r.cuts)
        assertEquals("which subject matters now, blur or not", r, r.seen)
        val none = r.copy(parts = Parts()); assertFalse(none.cuts); assertEquals(Portrait(), none.seen.portrait); assertFalse(none.toJson().has("parts"))
        assertTrue("strength 0 takes the edit off, parts and all", r.copy(edit = Edit(), portrait = Portrait(), intensity = 0).isIdentity)
    }
}
