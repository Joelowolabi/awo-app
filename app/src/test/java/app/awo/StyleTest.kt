package app.awo

import app.awo.edit.Analysis
import app.awo.edit.Band
import app.awo.edit.Curves
import app.awo.edit.Edit
import app.awo.edit.Example
import app.awo.edit.Hsl
import app.awo.edit.Pairing
import app.awo.edit.Param
import app.awo.edit.Pre
import app.awo.edit.Recipe
import app.awo.edit.Scene
import app.awo.edit.Style
import app.awo.edit.ToneCurve
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.abs

class StyleTest {
    private val rnd = Random(7)
    private fun analysis(scene: Scene): Analysis {
        fun f(a: Double, b: Double) = (a + rnd.nextDouble() * (b - a)).toFloat()
        val mean = if (scene == Scene.Night) f(.08, .25) else f(.28, .65)
        return Analysis(mean, mean, f(.12, .3), 0f, 0f, f(-25.0, 25.0), f(-8.0, 8.0), 1f, f(.15, .55), f(.0, .5), List(64) { 156 }, scene, mapOf(scene to .9f))
    }
    /** A user with habits: brightens dark photos, cools warm ones, and treats night differently. */
    private fun owner(a: Analysis): Edit {
        fun r() = rnd.nextGaussian() * 4
        val night = a.scene == Scene.Night
        return Edit().with(Param.Exposure, ((.46 - a.mean) * (if (night) 60 else 130) + r()).toInt()).with(Param.Contrast, ((.2 - a.contrast) * 160 + 8 + r()).toInt())
            .with(Param.Saturation, ((.35 - a.saturation) * 70 - (if (night) 12 else 0) + r()).toInt()).with(Param.Warmth, (6 - a.warm * .5 + r()).toInt()).with(Param.Fade, 12).with(Band.Green, Hsl(8, -20, 0))
    }
    private fun example(i: Int, scene: Scene, tweak: Boolean = false) = analysis(scene).let { Example("$i", i.toLong(), "p$i", it, owner(it), i.toLong(), tweak) }

    @Test fun `with thirty examples, unseen photos are guessed within ten points`() {
        val scenes = listOf(Scene.People, Scene.Landscape, Scene.Night)
        var miss = 0.0; var n = 0
        repeat(6) {
            val s = Style(List(30) { example(it, scenes[it % 3]) }); assertTrue(s.on)
            repeat(20) { i -> val a = analysis(scenes[i % 3]); val want = owner(a); val got = s.predict(a); for (p in Style.CORE) { miss += abs(want[p] - got[p]); n++ } }
        }
        assertTrue("average miss ${miss / n}", miss / n < 10)
    }

    @Test fun `steady habits come back as they are`() {
        val s = Style(List(24) { example(it, Scene.Food) }); val e = s.predict(analysis(Scene.Food))
        assertEquals(12, e[Param.Fade]); assertEquals(Hsl(8, -20, 0), e.hsl(Band.Green)); assertEquals(50, e[Param.GrainSize])
    }

    @Test fun `fewer than twenty is not a style yet, and one scene says nothing about another`() {
        val s = Style(List(19) { example(it, Scene.Food) }); assertFalse(s.on)
        assertNull(s.confidence()[Scene.Night]); assertTrue(s.confidence()[Scene.Food]!! > 40)
        assertTrue(Style(emptyList()).predict(analysis(Scene.Food)).isIdentity)
    }

    @Test fun `curves and tints survive being turned into numbers`() {
        val e = Edit(curves = Curves(master = ToneCurve(listOf(0 to 12, 64 to 60, 128 to 128, 192 to 200, 255 to 248)))).with(Param.ShadowTintHue, 215).with(Param.ShadowTintAmount, 20)
        val back = Style.edit(Style.numbers(e))
        assertEquals(215f, back[Param.ShadowTintHue].toFloat(), 1f); assertEquals(20, back[Param.ShadowTintAmount]); assertEquals(12, back.curves.master.points[0].second); assertEquals(248, back.curves.master.points[4].second)
        val r = Recipe(Edit().with(Param.Exposure, 20).with(Param.Warmth, -10), 50, pre = Pre(.4f, 6f))
        assertEquals(30, Style.flatten(r)[Param.Exposure]); assertEquals(1, Style.flatten(r)[Param.Warmth])
        val x = example(3, Scene.People, true); assertEquals(x, Example.fromJson("3", JSONObject(x.toJson().toString())))
    }

    @Test fun `edited files find their originals`() {
        fun f(id: Long, base: String, at: Long, camera: Boolean = false) = Pairing.File(id, base, if (camera) "DCIM/Camera/" else "Pictures/X/", at, camera)
        val all = listOf(f(1, "PXL_20261201_101010101", 1_000_000, true), f(2, "PXL_20261202_101010101", 2_000_000, true), f(3, "PXL_20261201_101010101-edited", 9_000_000), f(4, "IMG_9931", 2_000_400), f(5, "Screenshot_1", 5_000_000), f(6, "PXL_20261202_101010101~2", 2_000_000, true))
        assertEquals(setOf(3L to 1L, 4L to 2L, 6L to 2L), Pairing.find(all).toSet())
        assertEquals(setOf(4L to 2L), Pairing.find(all, setOf(3, 6)).toSet())
    }
}
