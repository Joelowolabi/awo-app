package app.awo

import app.awo.edit.Adapt
import app.awo.edit.Analysis
import app.awo.edit.Edit
import app.awo.edit.Group
import app.awo.edit.Look
import app.awo.edit.Match
import app.awo.edit.Scene
import app.awo.edit.Shoot
import app.awo.edit.Sun
import app.awo.edit.SunLight
import app.awo.edit.Tables
import app.awo.edit.Target
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.abs
import kotlin.math.pow

class AdaptTest {
    /** A made-up photo: greys and a few colours around [level], in light that leans [warm]. */
    private fun photo(level: Float, spread: Float, warm: Float = 0f, tint: Float = 0f, seed: Long = 1, scene: Scene = Scene.Other): Analysis {
        val rnd = Random(seed)
        // The app's own white balance, which works in Display P3, applied to sRGB light, with grey's brightness kept
        val m = Tables.mul3(Tables.P3_SRGB, Tables.mul3(Tables.whiteBalance(warm, tint).matrix, Tables.SRGB_P3))
        val k = (0..2).sumOf { i -> (Tables.LUMA_SRGB[i] * (m[i * 3] + m[i * 3 + 1] + m[i * 3 + 2])).toDouble() }.toFloat()
        fun lin(c: Float) = if (c <= .04045f) c / 12.92f else ((c + .055f) / 1.055f).pow(2.4f)
        fun gam(v: Float) = if (v <= .0031308f) v * 12.92f else 1.055f * v.pow(1 / 2.4f) - .055f
        val px = IntArray(128 * 96) {
            val v = (level + rnd.nextGaussian().toFloat() * spread).coerceIn(.02f, .93f); val colour = rnd.nextInt(5) == 0
            val l = FloatArray(3) { lin((v * if (colour) 1 + (rnd.nextFloat() - .5f) * .5f else 1f).coerceIn(0f, 1f)) }
            val c = FloatArray(3) { i -> ((m[i * 3] * l[0] + m[i * 3 + 1] * l[1] + m[i * 3 + 2] * l[2]) / k).coerceIn(0f, 1f) }
            (255 shl 24) or ((gam(c[0]) * 255).toInt() shl 16) or ((gam(c[1]) * 255).toInt() shl 8) or (gam(c[2]) * 255).toInt()
        }
        return Analysis.measure(px, 128).copy(scene = scene)
    }

    /**
     * Adapting aims for 8 percent, and also caps exposure at 1.5 stops. A photo further than that from the target can't
     * meet both; the cap wins. So a miss is allowed only with the cap used up, and the set is chosen so that few need it.
     */
    @Test fun `thirty varied photos land within 8 percent of the target, unless the exposure cap stops them`() {
        val t = Target(.46f, .2f, 5500f); val capped = ArrayList<Int>()
        for (i in 0 until 30) {
            val a = photo(.24f + i * .0165f, .1f + (i % 5) * .025f, warm = (i % 7 - 3) * 8f, seed = i.toLong())
            val p = Adapt.pre(a, t, 100); val got = Adapt.after(a, p.stops, p.contrast)
            if (abs(got.mean - t.brightness) / t.brightness <= .08f) continue
            assertTrue("photo $i: ${a.mean} went to ${got.mean} with $p", abs(p.stops) >= Adapt.STOPS - .01f)
            assertTrue("photo $i moved the wrong way", abs(got.mean - t.brightness) < abs(a.mean - t.brightness))
            capped += i
        }
        assertTrue("out of reach: $capped", capped.size <= 2)
    }

    @Test fun `corrections stay inside the limits`() {
        for (level in listOf(.04f, .1f, .5f, .9f, .97f)) for (w in listOf(-60f, 0f, 60f)) for (s in listOf(.01f, .2f, .35f)) {
            val a = photo(level, s, w); val p = Adapt.pre(a, Target(.5f, .2f, 5500f), 100)
            assertTrue(abs(p.stops) <= 1.5f && abs(p.warmth) <= 25f && abs(p.tint) <= 25f && abs(p.contrast) <= 30f)
            assertTrue("clipped more", Adapt.after(a, p.stops, p.contrast).clipped - Adapt.after(a, 0f, 0f).clipped <= .0105f)
        }
    }

    @Test fun `a dark photo with a bright sky keeps its softer contrast and comes closer`() {
        // Four fifths dark forest, one fifth cloud close to white: the cloud must not blow out, the forest should still lift
        val px = IntArray(128 * 96) { val x = it % 128; val y = it / 128; val v = if (y < 20) 226 + (x + y) % 22 else 24 + (x * 7 + y * 3) % 40; (255 shl 24) or (v shl 16) or (v shl 8) or v }
        val a = Analysis.measure(px, 128); val p = Adapt.pre(a, Target(.46f, .2f, 5500f), 100); val was = Adapt.after(a, 0f, 0f); val got = Adapt.after(a, p.stops, p.contrast)
        assertTrue("$p", p.stops > 0 && p.contrast < 0); assertTrue("clipped ${got.clipped - was.clipped}", got.clipped - was.clipped <= .0105f)
        // The same brightness with less softening clips more: that is why it stays
        assertTrue(Adapt.after(a, p.stops, 0f).clipped >= got.clipped)
        assertTrue("${was.mean} -> ${got.mean} with $p", got.mean > .38f)   // .366 when the softening was held back with the brightness
    }

    @Test fun `reads the light a photo was taken in`() {
        for (w in listOf(-30f, -12f, 0f, 12f, 30f)) { val a = photo(.5f, .15f, w); assertEquals("warm $w", w, a.warm, 6f); assertTrue(a.trust > .6f) }
        for (t in listOf(-18f, 0f, 18f)) assertEquals("tint $t", t, photo(.5f, .15f, 0f, t).tint, 6f)
        assertEquals(-17f, Analysis.warmOf(Analysis.kelvinOf(-17f)), .01f)
    }

    @Test fun `a photo like the reference is left alone, and off means off`() {
        val a = photo(.46f, .2f, 5f); assertTrue(Adapt.pre(a, a.target(), 100).isZero)
        assertTrue(Adapt.pre(photo(.2f, .1f), Target(.5f, .2f, 5500f), 0).isZero)
    }

    @Test fun `strength scales the correction and the reason says what happened`() {
        val a = photo(.25f, .12f, 20f, scene = Scene.Night); val t = Target(.46f, .2f, 5500f)
        val full = Adapt.pre(a, t, 100); val half = Adapt.pre(a, t, 50)
        assertEquals(full.stops / 2, half.stops, .02f)
        assertTrue(full.reason, full.reason.startsWith("Night scene: brightened") && "warmth reduced" in full.reason)
    }

    @Test fun `analysis survives being stored`() {
        val a = photo(.4f, .2f, 10f, scene = Scene.Food).copy(scenes = mapOf(Scene.Food to .9f, Scene.Indoor to .5f), faces = 2, faceArea = .1f)
        assertEquals(a, Analysis.fromJson(JSONObject(a.toJson().toString())))
    }

    @Test fun `looks are ranked by tags, then by what was chosen before`() {
        fun look(id: String, vararg s: Scene) = Look(id = id, name = id, edit = Edit(), groups = Group.entries.toSet(), scenes = s.toSet())
        val night = photo(.15f, .1f, scene = Scene.Night).copy(scenes = mapOf(Scene.Night to .9f)); val food = photo(.5f, .2f, scene = Scene.Food).copy(scenes = mapOf(Scene.Food to .9f))
        val looks = listOf(look("a"), look("b", Scene.Night), look("c", Scene.Food))
        assertNull(Match.score(night, listOf(look("a")), emptyList()))
        assertEquals(1, Match.score(night, looks, emptyList())!!.let { s -> s.indexOf(s.max()) })
        assertEquals(2, Match.score(food, looks, emptyList())!!.let { s -> s.indexOf(s.max()) })
        // Ten food photos saved with "a" outweigh the tag on "c"
        assertEquals(0, Match.score(food, looks, List(10) { Match.Choice("a", food) })!!.let { s -> s.indexOf(s.max()) })
        Match.score(food, looks, List(10) { Match.Choice("a", food) })!!.forEach { assertTrue(it in 3..98) }
    }

    @Test fun `a look fits the photo it was made from best, and its photo teaches more than one save`() {
        fun look(id: String) = Look(id = id, name = id, edit = Edit(), groups = Group.entries.toSet())
        val dusk = photo(.22f, .3f, 35f, scene = Scene.Landscape); val day = photo(.5f, .2f, 0f, scene = Scene.Landscape)
        val looks = listOf(look("sky"), look("dusk"))
        // Ten daytime saves with "sky" can't outrank "dusk" on its own photo
        val past = List(10) { Match.Choice("sky", day) }
        val s = Match.score(dusk, looks, past, madeHere = setOf("dusk"))!!
        assertEquals(1, s.indexOf(s.max())); assertEquals(98, s[1])
        // A photo like the one a look was made on leans to that look
        val near = photo(.25f, .3f, 30f, scene = Scene.Landscape)
        val t = Match.score(near, looks, List(3) { Match.Choice("sky", day) } + Match.Choice("dusk", dusk, Match.MADE))!!
        assertEquals(1, t.indexOf(t.max()))
    }

    @Test fun `golden hour keeps its warmth and blue hour its blue`() {
        val warm = photo(.45f, .2f, 30f, scene = Scene.Landscape); val cool = photo(.45f, .2f, -30f, scene = Scene.Landscape)
        val neutral = Target(.45f, warm.contrast, 5500f)
        val plain = Adapt.pre(warm, neutral, 100).warmth
        val golden = Adapt.pre(warm.copy(sun = SunLight.Golden), neutral, 100).warmth
        assertTrue(plain < -5f); assertTrue("golden $golden against $plain", abs(golden) <= abs(plain) * Adapt.KEEP + 1f)
        assertTrue(Adapt.pre(cool, neutral, 100).warmth > 5f); assertTrue(abs(Adapt.pre(cool.copy(sun = SunLight.Blue), neutral, 100).warmth) <= abs(Adapt.pre(cool, neutral, 100).warmth) * Adapt.KEEP + 1f)
        // Warming a golden photo further, or cooling a blue one, is left alone
        assertEquals(Adapt.pre(cool, neutral, 100).warmth, Adapt.pre(cool.copy(sun = SunLight.Golden), neutral, 100).warmth, 0f)
        // and the sun is stored with the rest
        val a = warm.copy(sun = SunLight.Blue); assertEquals(a, Analysis.fromJson(JSONObject(a.toJson().toString())))
        assertNull(Analysis.fromJson(JSONObject(warm.toJson().toString())).sun)
    }

    @Test fun `one shoot is evened out to one feel`() {
        val min = 60_000L
        // Two shoots an afternoon apart, a photo alone, and one with no time
        assertEquals(listOf(listOf(0, 1, 2), listOf(4, 5)), Shoot.groups(listOf(1000 * min, 1010 * min, 1050 * min, 1300 * min, 1600 * min, 1601 * min, 0L)))
        assertTrue(Shoot.groups(listOf(5 * min, 0L)).isEmpty())
        // The camera judged each photo alone: a little brighter, darker, warmer
        val shoot = listOf(photo(.40f, .2f, 12f, seed = 1), photo(.50f, .2f, -10f, seed = 2), photo(.45f, .2f, 0f, seed = 3))
        val middle = Shoot.middle(shoot)
        val before = shoot.map { it.mean }; val after = shoot.map { a -> Adapt.pre(a, middle, 100, shoot = true).let { p -> Adapt.after(a, p.stops, p.contrast).mean } }
        assertTrue("spread $before -> $after", after.max() - after.min() < (before.max() - before.min()) * .5f)
        val warmth = shoot.map { Adapt.pre(it, middle, 100, shoot = true).warmth }
        assertTrue("warmth $warmth", warmth[0] < 0f && warmth[1] > 0f)
        assertTrue(Adapt.pre(shoot[0], middle, 100, shoot = true).reason.startsWith("Evened with its shoot: "))
        // A photo in other light, a dark room among daylight, is left out
        assertTrue(shoot.all { Shoot.fits(it, middle) }); assertFalse(Shoot.fits(photo(.12f, .1f), middle))
    }

    @Test fun `the sun's height from the time and place`() {
        fun at(y: Int, mo: Int, d: Int, h: Int, mi: Int) = java.time.ZonedDateTime.of(y, mo, d, h, mi, 0, 0, java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
        // London: midsummer and midwinter noon, and midsummer sunset at 20:21 UTC
        assertEquals(61.9, Sun.elevation(at(2026, 6, 21, 12, 0), 51.5, -.13), .3); assertEquals(15.1, Sun.elevation(at(2026, 12, 21, 12, 0), 51.5, -.13), .3)
        assertEquals(-.8, Sun.elevation(at(2026, 6, 21, 20, 21), 51.5, -.13), .3)
        assertEquals(SunLight.Golden, Sun.light(at(2026, 6, 21, 20, 0), 51.5, -.13)); assertEquals(SunLight.Night, Sun.light(at(2026, 6, 21, 23, 0), 51.5, -.13))
        assertEquals(SunLight.Day, Sun.light(at(2026, 3, 20, 12, 10), 6.5, 3.4))
        // Lagos, a December evening at 18:45 local: just after sunset
        assertEquals(SunLight.Golden, Sun.light(at(2026, 12, 19, 17, 45), 6.5, 3.4))
        assertEquals(SunLight.Blue, Sun.light(at(2026, 12, 19, 18, 5), 6.5, 3.4))
    }

    @Test fun `best match says why in one line`() {
        fun look(id: String, vararg s: Scene) = Look(id = id, name = id, edit = Edit(), groups = Group.entries.toSet(), scenes = s.toSet())
        val night = photo(.15f, .1f, scene = Scene.Night).copy(scenes = mapOf(Scene.Night to .9f)); val day = photo(.55f, .2f, scene = Scene.Landscape)
        val ember = look("Ember", Scene.Night)
        // Photos like this one the user gave it come first; the ones that aren't alike don't count
        assertEquals("Chosen because it's a night photo, like 12 you styled with Ember", Match.why(night, ember, List(12) { Match.Choice("Ember", night) } + List(5) { Match.Choice("Ember", day) }))
        assertEquals("Chosen because it's a night photo, like one you styled with Ember", Match.why(night, ember, listOf(Match.Choice("Ember", night))))
        // Then what it's tagged for, then the photo it was made from
        assertEquals("Chosen because it's a night photo, which Ember is for", Match.why(night, ember, emptyList()))
        assertEquals("Chosen because it's like the photo Dusk was made from", Match.why(night, look("Dusk"), listOf(Match.Choice("Dusk", night, Match.MADE))))
        assertEquals("It was made from this photo", Match.why(night, ember, emptyList(), setOf("Ember")))
        assertEquals("Chosen because it's like 2 photos you styled with Ember", Match.why(photo(.55f, .2f), ember, List(2) { Match.Choice("Ember", photo(.55f, .2f)) }))
        // Nothing clear to say: nothing
        assertNull(Match.why(day, ember, emptyList()))
    }
}
