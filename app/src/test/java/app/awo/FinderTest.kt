package app.awo

import app.awo.edit.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class FinderTest {
    private val w = 120; private val h = 90

    /** Eyes that see a made-up photo: [stands] is what stands out, [things] what is under each point. */
    private inner class Made(val stands: (Int, Int) -> Boolean, val things: List<(Int, Int) -> Boolean>, val person: (Int, Int) -> Boolean = { _, _ -> false }, val sure: Float = .95f) : Eyes {
        override fun person(part: Window) = FloatArray(part.w * part.h) { if (person(part.l + it % part.w, part.t + it / part.w)) sure else .02f }
        private fun of(p: Window, f: (Int, Int) -> Boolean) = FloatArray(p.w * p.h) { if (f(p.l + it % p.w, p.t + it / p.w)) .97f else .02f }
        override fun standsOut(part: Window) = of(part, stands)
        override fun under(part: Window, x: Float, y: Float): FloatArray {
            val cx = p(part.l, part.w, x); val cy = p(part.t, part.h, y)
            return of(part, things.firstOrNull { it(cx, cy) } ?: { _, _ -> false })
        }
        private fun p(from: Int, n: Int, at: Float) = from + (at * n).toInt().coerceIn(0, n - 1)
    }
    private fun box(l: Int, t: Int, r: Int, b: Int): (Int, Int) -> Boolean = { x, y -> x in l until r && y in t until b }
    private fun or(vararg f: (Int, Int) -> Boolean): (Int, Int) -> Boolean = { x, y -> f.any { it(x, y) } }
    private fun FloatArray?.at(x: Int, y: Int) = this!![y * w + x] > .5f
    private fun FloatArray?.cells() = this!!.count { it > .5f }
    private val ground = box(0, 60, 120, 90)

    @Test fun findsAThingWithNoFace() {
        val bear = box(70, 40, 95, 62); val m = Finder(w, h, Made(bear, listOf(bear, ground))).auto()
        assertTrue(m.at(80, 50)); assertFalse(m.at(20, 50)); assertFalse(m.at(80, 75)); assertEquals(25 * 22, m.cells())
    }

    @Test fun whatEitherModelMissesTheOtherAdds() {
        val body = box(30, 30, 80, 60); val whole = or(body, box(80, 25, 92, 60))
        val m = Finder(w, h, Made(body, listOf(whole))).auto(); assertTrue(m.at(86, 40))
        // ...but not when the second one means something much bigger than the first
        val all = Finder(w, h, Made(body, listOf { _, _ -> true })).auto(); assertFalse(all.at(5, 5))
    }

    @Test fun theGapUnderAnArmStaysOpen() {
        // 9 cells of 3600: under a hundredth of the subject, but both models are sure it is background
        val gap = box(50, 40, 53, 43); val body = box(30, 20, 90, 80); val m = Finder(w, h, Made({ x, y -> body(x, y) && !gap(x, y) }, listOf { x, y -> body(x, y) && !gap(x, y) })).auto()
        assertFalse(m.at(51, 41)); assertTrue(m.at(60, 41))
        // A pinhole is filled
        val pin = box(50, 40, 51, 41); assertTrue(Finder(w, h, Made({ x, y -> body(x, y) && !pin(x, y) }, listOf { x, y -> body(x, y) && !pin(x, y) })).auto().at(50, 40))
    }

    @Test fun anEmptyLandscapeHasNoSubject() {
        assertNull(Finder(w, h, Made({ _, _ -> false }, listOf(ground))).auto())
        assertNull("a speck", Finder(w, h, Made(box(10, 10, 12, 13), listOf(ground))).auto())
    }

    @Test fun peopleAreTheSubject() {
        val dog = box(20, 40, 40, 60); val people = FloatArray(w * h) { if (box(60, 10, 90, 80)(it % w, it / w)) 1f else 0f }
        val apart = Finder(w, h, Made(dog, listOf(dog)), people).auto(); assertTrue(apart.at(70, 40)); assertFalse(apart.at(30, 50))
        val held = box(80, 40, 110, 70); val both = Finder(w, h, Made(held, listOf(held)), people).auto(); assertTrue(both.at(65, 20)); assertTrue(both.at(105, 60))
        // A passer-by beside something much bigger stays a passer-by
        val far = FloatArray(w * h) { if (box(2, 30, 10, 45)(it % w, it / w)) 1f else 0f }; val car = box(30, 20, 110, 80)
        val m = Finder(w, h, Made(car, listOf(car)), far).auto(); assertTrue(m.at(60, 50)); assertFalse(m.at(5, 35))
    }

    @Test fun aPersonTurnedAwayIsWhole() {
        // The dog and the legs stand out; no face, so no people yet. The rest of the man comes with his legs
        val legs = box(40, 50, 70, 65); val man = or(legs, box(60, 25, 80, 65)); val e = Made(legs, listOf(legs), man)
        val m = Finder(w, h, e).auto(); assertTrue(m.at(70, 30)); assertTrue(m.at(45, 60))
        // A walrus is nearly a person, but not quite
        assertFalse(Finder(w, h, Made(legs, listOf(legs), man, .83f)).auto().at(70, 30))
        // Someone else further off doesn't join
        assertFalse(Finder(w, h, Made(legs, listOf(legs), or(man, box(100, 50, 110, 60)))).auto().at(105, 55))
        assertTrue(Finder(w, h, e).tap(Spot(50f / w, 58f / h), null).at(70, 30))
    }

    @Test fun aLoopThatCutsSomeoneTakesAllOfThemOrNone() {
        val dog = box(40, 45, 56, 62); val man = or(box(54, 25, 70, 60), box(40, 50, 54, 62)); val e = Made(dog, listOf(dog), man)
        assertTrue(Finder(w, h, e).circled(ring(30, 15, 72, 75)).at(69, 27))
        assertFalse(Finder(w, h, e).circled(ring(36, 40, 58, 68)).at(62, 40))
    }

    @Test fun aTapOnTheSubjectMeansAllOfIt() {
        val cup = box(20, 40, 40, 60); val lamp = box(80, 5, 95, 40); val f = Finder(w, h, Made(cup, listOf(cup, lamp)))
        val known = f.auto(); assertSame(known, f.tap(Spot(30f / w, 50f / h), known))
        val m = f.tap(Spot(88f / w, 20f / h), known); assertTrue(m.at(90, 30)); assertFalse(m.at(30, 50))
        assertNull(f.tap(Spot(60f / w, 80f / h), known))
    }

    private fun ring(l: Int, t: Int, r: Int, b: Int) = (0 until 40).map { val a = it / 40f * 2 * Math.PI; Spot(((l + r) / 2f + (r - l) / 2f * kotlin.math.cos(a).toFloat()) / w, ((t + b) / 2f + (b - t) / 2f * kotlin.math.sin(a).toFloat()) / h) }

    @Test fun aLoopHoldsWhatItGoesRound() {
        val dog = box(40, 45, 52, 60); val man = or(box(54, 22, 66, 34), box(52, 34, 72, 62)); val sky = box(0, 0, 120, 20)
        // The dog stands out, the man doesn't: a loop round both is both, and none of the grass behind them
        val grass: (Int, Int) -> Boolean = { x, y -> !dog(x, y) && !man(x, y) && !sky(x, y) }
        val m = Finder(w, h, Made(dog, listOf(dog, man, sky, grass))).circled(ring(30, 12, 82, 72))
        assertTrue(m.at(45, 50)); assertTrue(m.at(60, 28)); assertTrue(m.at(62, 50)); assertFalse(m.at(40, 30)); assertFalse(m.at(10, 40))
        // Grass that keeps to the loop, as Magic Touch often sees it, is still grass: it has the colours of what is outside
        val patch = box(34, 22, 50, 40); val seen = Made(dog, listOf(dog, man, patch, sky))
        val colours = IntArray(w * h) { val x = it % w; val y = it / w; if (dog(x, y)) 0x202020 else if (man(x, y)) 0xc04040 else 0x60a040 + (x % 3) * 0x020200 }
        val f = Finder(w, h, seen, null, colours).circled(ring(30, 12, 82, 72))
        assertTrue(f.at(45, 50)); assertTrue(f.at(62, 50)); assertFalse(f.at(42, 30))
        // Nothing either model knows: what is in the loop itself
        val bare = Finder(w, h, Made({ _, _ -> false }, emptyList())).circled(ring(30, 20, 60, 50)); assertTrue(bare.at(45, 35)); assertFalse(bare.at(80, 35))
        assertNull(Finder(w, h, Made(dog, listOf(dog))).circled(listOf(Spot(.5f, .5f), Spot(.51f, .5f), Spot(.5f, .51f))))
    }

    // ---------------------------------------------------------------- the depth, cut round it

    /** The ground runs from near (bottom) to far, a thing stands on it, a wall far behind. */
    private fun cut(thing: (Int, Int) -> Boolean, near: (Int, Int) -> Int): Cut {
        val d = DepthMap(w, h, ByteArray(w * h) { near(it % w, it / w).toByte() })
        return Cut.of(d, Outline(w, h, ByteArray(w * h) { if (thing(it % w, it / w)) 255.toByte() else 0 }))
    }
    private fun Cut.v(x: Int, y: Int) = (depth.near[y * w + x].toInt() and 255) / 255f

    @Test fun allOfTheSubjectIsSharpAndTheRestIsNot() {
        val man = box(50, 20, 66, 70); val c = cut(man) { x, y -> if (man(x, y)) 120 + (y - 20) else if (y < 60) 30 else 120 + (y - 60) * 4 }
        val l = Lens.cut(60, Portrait.DEPTH, 2000f)
        for (y in 20 until 70) for (x in 50 until 66) assertEquals(0f, l.radius(c.v(x, y)), 0f)
        assertTrue("the wall right beside him", l.radius(c.v(46, 40)) > 8f); assertTrue(l.radius(c.v(10, 10)) > 20f)
        assertEquals("the ground at his feet", 0f, l.radius(c.v(48, 68)), .5f)
        // The ground softens away from him, and never jumps back
        assertTrue(l.radius(c.v(5, 66)) > l.radius(c.v(40, 66)))
        // Depth keeps more round him, and never less than him
        assertEquals(0f, Lens.cut(100, 0, 2000f).radius(c.v(58, 40)), 0f); assertTrue(Lens.cut(60, 100, 2000f).radius(c.v(5, 66)) < l.radius(c.v(5, 66)))
    }

    @Test fun theGroundInFrontGoesOnBlurringSmoothly() {
        // Ground that runs past the feet to the camera: it blurs more and more, with no line where it starts to count as in front
        val man = box(50, 20, 66, 50); val c = cut(man) { x, y -> if (man(x, y)) 120 else if (y < 40) 30 else 106 + (y - 40) * 3 }
        for (depth in listOf(0, 50, 100)) {
            val l = Lens.cut(60, depth, 2000f); val r = (54 until h).map { l.radius(c.v(20, it)) }
            for (i in 1 until r.size) assertTrue("$depth, row ${54 + i}: ${r[i - 1]} to ${r[i]}", r[i] >= r[i - 1] - .5f && r[i] - r[i - 1] < 6f)
            assertTrue(c.v(20, h - 1) > Cut.FOCUS)
        }
    }

    @Test fun aFlatPhotoStillBlurs() {
        // Someone against a wall: hardly any depth. The old rule left all of it sharp
        val her = box(50, 20, 70, 90); val c = cut(her) { x, y -> if (her(x, y)) 130 else 126 }; val l = Lens.cut(50, Portrait.DEPTH, 2000f)
        assertTrue(l.radius(c.v(5, 40)) > 5f); assertEquals(0f, l.radius(c.v(60, 50)), 0f)
    }

    @Test fun theFarEndSoftensLessWithDepth() {
        val far = listOf(0, 50, 100).map { Lens.cut(100, it, 1000f).radius(Cut.FOCUS - Cut.REACH) }; val w = Lens.WIDEST * 1000f
        assertEquals(w * (1 + Lens.MORE), far[0], .5f); assertEquals(w, far[1], .5f); assertEquals(w * (1 - Lens.DEEP), far[2], .5f)
    }

    // ---------------------------------------------------------------- kept in the recipe

    @Test fun aLoopIsKeptAndNeverShared() {
        val p = Portrait(60, null, 50, Portrait.loop(ring(30, 20, 60, 50) + ring(30, 20, 60, 50)))
        assertTrue(p.loop!!.size in 3..Portrait.LOOP); val back = Portrait.fromJson(JSONObject(p.toJson().toString()))
        assertEquals(p.pick, back.pick); assertEquals(p, back)
        val look = Look("id", "Soft", Edit(), emptySet(), portrait = p); assertNull(Look.fromJson(JSONObject(look.toJson().toString()))!!.portrait.loop)
        assertTrue(Portrait.enclosed(ring(30, 20, 60, 50)) > .05f); assertEquals(0f, Portrait.enclosed(listOf(Spot(.1f, .1f), Spot(.5f, .5f), Spot(.9f, .9f))), 1e-5f)
        assertEquals(Portrait(20), Portrait.fromJson(JSONObject("""{"blur":20,"loop":[0.1,0.2,0.3]}""")))
        assertEquals(Pick(Spot(.2f, .3f)), Portrait(5, Spot(.2f, .3f)).pick)
    }

    // ---------------------------------------------------------------- colour grading

    @Test fun gradingStartsAsItWas() {
        assertEquals(.27f, Tables.blendWidth(Param.Blending.default), 1e-6f); assertTrue(Tables.blendWidth(0) > .1f && Tables.blendWidth(100) < .4f)
        val old = Recipe.fromJson(JSONObject("""{"values":{"shadowTintHue":210,"shadowTintAmount":30}}""")).edit
        assertEquals(30, old[Param.ShadowTintAmount]); for (p in listOf(Param.MidTintAmount, Param.ShadowLight, Param.MidLight, Param.HighlightLight)) assertEquals(0, old[p])
        assertEquals(50, old[Param.Blending]); assertTrue(abs(Param.MidLight.min) == 100)
    }
}
