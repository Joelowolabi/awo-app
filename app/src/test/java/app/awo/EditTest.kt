package app.awo

import app.awo.edit.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import app.awo.engine.NOISE_SQUARE
import app.awo.engine.noiseOfSquares
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt

class EditTest {
    private val sample = Edit()
        .with(Param.Exposure, 5).with(Param.Contrast, -8).with(Param.GrainSize, 45).with(Param.ShadowTintHue, 215)
        .with(Band.Green, Hsl(8, -20, -5)).copy(curves = Curves(ToneCurve(listOf(0 to 12, 64 to 60, 192 to 198, 255 to 248))))

    @Test fun jsonRoundTrip() = assertEquals(sample, editFromJson(JSONObject(sample.toJson().toString())))

    @Test fun recipeRoundTrip() {
        val r = Recipe(sample, 80, Geometry(1, true, 2.5f, Crop(.1f, .2f, .9f, .75f), Aspect.FourFive), Pre(.5f, -6f, 2f, 10f, "Night"), "id", "Warm")
        assertEquals(r, Recipe.fromJson(JSONObject(r.toJson().toString())))
    }

    @Test fun defaultsAreIdentity() {
        assertTrue(Edit().with(Param.Exposure, 10).with(Param.Exposure, 0).isIdentity)
        assertTrue(Recipe(sample, 0).isIdentity)
        assertEquals(Edit(), editFromJson(JSONObject("""{"values":{"exposure":0,"grainSize":50,"nonsense":4}}""")))
    }

    @Test fun outOfRangeIsPulledIn() = assertEquals(100, editFromJson(JSONObject("""{"values":{"exposure":900}}"""))[Param.Exposure])

    @Test fun groupsAreRespected() {
        val m = Edit().with(Param.Warmth, 9).with(Param.Exposure, 40).merged(sample, setOf(Group.Light))
        assertEquals(9, m[Param.Warmth]); assertEquals(5, m[Param.Exposure]); assertEquals(50, m[Param.GrainSize]); assertTrue(m.mixer.isEmpty())
    }

    @Test fun curveIsMonotoneAndHitsItsPoints() {
        val c = ToneCurve(listOf(0 to 0, 60 to 20, 70 to 150, 255 to 255)); val t = Tables.curve(c)
        for (i in 1 until 256) assertTrue(t[i] >= t[i - 1] - 1e-6f)
        for ((x, y) in c.points) assertEquals(y / 255f, t[x], .004f)
        assertEquals(.5f, Tables.curve(ToneCurve())[128], .003f)
    }

    @Test fun bandWeightsAddUpToOne() { for (h in 0..359) assertEquals(1f, Tables.bandWeights(h.toFloat()).sum(), 1e-4f) }

    /** Mid grey after the matrix and the exposure's roll-off, as the shader does them. */
    private fun greyAfter(wb: Tables.WhiteBalance): FloatArray = FloatArray(3) { i ->
        val v = (wb.matrix[i * 3] + wb.matrix[i * 3 + 1] + wb.matrix[i * 3 + 2]) * .18f; 1 - (1 - v).pow(2f.pow(wb.stops))
    }

    @Test fun whiteBalanceKeepsGreyBrightness() {
        for (w in listOf(-100f, -30f, 0f, 60f, 100f)) for (t in listOf(-100f, 0f, 45f, 100f)) {
            val wb = Tables.whiteBalance(w, t); val g = greyAfter(wb)
            assertEquals(.18f, g[0] * Tables.LUMA_P3[0] + g[1] * Tables.LUMA_P3[1] + g[2] * Tables.LUMA_P3[2], 1e-4f)
            // Nothing that was white goes past white
            assertEquals(1f, (0..2).maxOf { wb.matrix[it * 3] + wb.matrix[it * 3 + 1] + wb.matrix[it * 3 + 2] }, 1e-5f)
        }
    }

    @Test fun warmthFollowsDaylight() {
        // Linear Display P3 to XYZ
        val toXyz = floatArrayOf(.48657095f, .26566769f, .19821729f, .22897456f, .69173852f, .07928691f, 0f, .04511338f, 1.04394437f)
        for (w in listOf(-100, -50, 25, 100)) {
            val m = Tables.whiteBalance(w.toFloat(), 0f).matrix; val g = FloatArray(3) { m[it * 3] + m[it * 3 + 1] + m[it * 3 + 2] }
            val xyz = FloatArray(3) { toXyz[it * 3] * g[0] + toXyz[it * 3 + 1] * g[1] + toXyz[it * 3 + 2] * g[2] }; val s = xyz.sum()
            val (x, y) = Tables.daylight(1e6 / (1e6 / 6504 + .62 * w))
            assertEquals("x at $w", x.toFloat(), xyz[0] / s, .0015f); assertEquals("y at $w", y.toFloat(), xyz[1] / s, .0015f)
        }
        // The same numbers the shaders give
        val hot = Tables.whiteBalance(100f, 0f)
        assertEquals(.27831f, hot.stops, 2e-3f)
        floatArrayOf(.880743f, .09607f, .023188f, -.011625f, .804323f, .02401f, -.002096f, -.017471f, .586484f).forEachIndexed { i, v -> assertEquals(v, hot.matrix[i], 2e-4f) }
        val pink = Tables.whiteBalance(0f, 100f).matrix
        assertTrue("tint takes green away", pink[4] + pink[3] + pink[5] < pink[0] + pink[1] + pink[2] - .15f)
    }

    @Test fun curveTableKeepsChannelsApart() {
        val c = Curves(master = ToneCurve(listOf(0 to 0, 128 to 160, 255 to 255)), red = ToneCurve(listOf(0 to 40, 255 to 255)))
        val t = Tables.curveLut(c)
        assertEquals(40 / 255f, t[0], .004f); assertEquals(0f, t[1], 1e-6f); assertEquals(160 / 255f, t[128 * 4 + 3], .004f); assertEquals(128 / 255f, t[128 * 4 + 1], .004f)
    }

    @Test fun noiseIsMeasuredNotGuessed() {
        val rnd = java.util.Random(3)
        for (sigma in listOf(.004f, .012f, .03f)) {
            val px = IntArray(64 * NOISE_SQUARE * NOISE_SQUARE) { i ->
                val x = i % (NOISE_SQUARE * 8); val base = .25f + .5f * x / (NOISE_SQUARE * 8f)       // a gentle slope must not count as noise
                val v = ((base + rnd.nextGaussian().toFloat() * sigma) * 255).roundToInt().coerceIn(0, 255); (255 shl 24) or (v shl 16) or (v shl 8) or v
            }
            assertEquals("noise $sigma", sigma, noiseOfSquares(px), sigma * .15f + .0012f)
        }
    }

    @Test fun lmsInverse() { for (p3 in listOf(true, false)) { val (a, b) = Tables.lms(p3); Tables.mul3(a, b).forEachIndexed { i, v -> assertEquals(if (i % 4 == 0) 1f else 0f, v, 1e-3f) } } }

    private fun Geometry.map(x: Float, y: Float, w: Int, h: Int): Pair<Float, Float> { val m = matrix(w, h); return m[0] * x + m[3] * y + m[6] to m[1] * x + m[4] * y + m[7] }
    private fun near(a: Pair<Float, Float>, x: Float, y: Float) { assertEquals(x, a.first, 1e-4f); assertEquals(y, a.second, 1e-4f) }

    @Test fun geometryMapsCorners() {
        near(Geometry().map(0f, 0f, 400, 300), 0f, 0f); near(Geometry().map(1f, 1f, 400, 300), 1f, 1f)
        // One clockwise turn: the picture's new top left is the old bottom left.
        near(Geometry(quarter = 1).map(0f, 0f, 400, 300), 0f, 1f); near(Geometry(quarter = 1).map(1f, 0f, 400, 300), 0f, 0f)
        near(Geometry(quarter = 3).map(0f, 0f, 400, 300), 1f, 0f)
        near(Geometry(quarter = 2).map(0f, 0f, 400, 300), 1f, 1f)
        near(Geometry(flip = true).map(0f, 0f, 400, 300), 1f, 0f)
        near(Geometry(crop = Crop(.25f, .5f, .75f, 1f)).map(0f, 0f, 400, 300), .25f, .5f)
        assertEquals(300 to 400, Geometry(quarter = 1).outputSize(400, 300))
    }

    @Test fun straightenNeverShowsEmptyCorners() {
        for (deg in listOf(-45f, -10f, .5f, 3f, 20f, 45f)) for (a in Aspect.entries) for (q in 0..3) {
            val g = Geometry(quarter = q).withAspect(a, 4000, 3000).straightened(deg, 4000, 3000)
            assertTrue("$deg $a", g.fits(4000, 3000, 2e-3f)); assertTrue(g.crop.w > .2f)
            a.ratio?.let { r -> val (w, h) = g.outputSize(4000, 3000); assertTrue("$a $w x $h", abs(w.toFloat() / h - r) < .01f) }
        }
        assertEquals(Crop.FULL, Geometry().straightened(5f, 400, 300).straightened(0f, 400, 300).crop)
    }

    @Test fun fourTurnsComeBack() {
        var g = Geometry(crop = Crop(.1f, .2f, .6f, .9f)); repeat(4) { g = g.turned() }
        assertEquals(0, g.quarter); assertEquals(.1f, g.crop.l, 1e-5f); assertEquals(.9f, g.crop.b, 1e-5f)
    }
}
