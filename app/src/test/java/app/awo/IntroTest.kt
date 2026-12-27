package app.awo

import app.awo.ui.intro.Ease
import app.awo.ui.intro.Mark
import app.awo.ui.intro.Name
import app.awo.ui.intro.Timeline
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.ln

/** The opening animation's clock: where it starts and ends, the order of its steps, and that nothing jumps. */
class IntroTest {
    private val zEnd = Timeline.zoomEnd(10.8f, 1080f, 2404f)

    @Test fun startsAsTheSplashScreenLeftIt() {
        // The whole word, its six lines inside the o, the blades open out of sight
        val f = Timeline.at(0f, zEnd)
        assertEquals(1f, f.letters, 0f); assertEquals(0f, f.aGo, 0f); assertEquals(0f, f.wGo, 0f); assertEquals(0f, f.move, 0f); assertEquals(1f, f.edges, 0f)
        assertEquals(Timeline.OPEN_DEG, f.theta, 0f); assertEquals(0f, f.turn, 0f)
        assertEquals(0f, f.accentY, 0f); assertEquals(0f, f.dotY, 0f); assertEquals(1f, f.accentScale, 0f)
        assertEquals(1f, f.zoom, 0f); assertEquals(0f, f.reveal, 0f); assertFalse(f.opening); assertFalse(f.covered)
        // and holds it for a moment, to be read
        assertEquals(0f, Timeline.at(Timeline.A_FROM, zEnd).aGo, 0f); assertEquals(0f, Timeline.at(Timeline.MOVE_FROM, zEnd).move, 0f)
    }

    @Test fun theLettersAndTheOGoTogether() {
        // The À, the w and the ọ̀ don't wait for each other: they set off together
        assertTrue(Timeline.W_FROM - Timeline.A_FROM <= 100f && Timeline.MOVE_FROM - Timeline.A_FROM <= 100f)
        val early = Timeline.at(Timeline.A_FROM + 150f, zEnd)
        assertTrue(early.aGo > 0f && early.wGo > 0f && early.move > 0f)
        // The À, which has least far to go, is out of sight first, then the w with it, both before the ọ̀ is in the middle
        assertTrue(Timeline.A_TO < Timeline.W_TO && Timeline.W_TO < Timeline.MOVE_TO)
        assertEquals(1f, Timeline.at(Timeline.A_TO, zEnd).aGo, 0f); assertEquals(0f, Timeline.at(Timeline.W_TO, zEnd).letters, 0f)
        // Each is half its size by the time it is out of sight
        assertEquals(Timeline.SHRINK, Timeline.at(Timeline.A_TO, zEnd).aSize, 1e-6f); assertEquals(Timeline.SHRINK, Timeline.at(Timeline.W_TO, zEnd).wSize, 1e-6f)
    }

    @Test fun theAGoesUnderTheWNotAboveIt() {
        // The À goes out of sight behind the w's first stroke and straight up from its top, where nothing covers it. So by
        // the time any of it, its tone mark too, passes that line, it is small enough to be below the w's top.
        val ax = Name.a.filterIndexed { i, _ -> i % 2 == 0 }; val mid = (ax.min() + ax.max()) / 2
        val base = Name.a.filterIndexed { i, _ -> i % 2 == 1 }.max()
        val wx = Name.w.filterIndexed { i, _ -> i % 2 == 0 }; val wMid = (wx.min() + wx.max()) / 2
        val edgeX = Name.w[0]; val top = Name.w[1]
        for (t in Timeline.A_FROM.toInt()..Timeline.A_TO.toInt()) {
            val f = Timeline.at(t.toFloat(), zEnd)
            for (v in listOf(Name.a, Name.aTone)) for (i in v.indices step 2) {
                val x = mid + (v[i] - mid) * f.aSize + (wMid - mid) * f.aGo; val y = base + (v[i + 1] - base) * f.aSize
                assertFalse("À above the w at $t", y < top - .01f && x > edgeX)
            }
        }
    }

    @Test fun theNameBecomesTheMark() {
        // The letters have gone well before the ọ̀ reaches the middle
        assertEquals(0f, Timeline.at(Timeline.MOVE_TO - 200f, zEnd).letters, 0f)
        // In the middle it is the icon's mark: lines gone, blades shut, before its tone marks move in
        val f = Timeline.at(Timeline.MOVE_TO, zEnd)
        assertEquals(1f, f.move, 0f); assertEquals(0f, f.edges, 0f); assertEquals(0f, f.theta, 0f)
        assertTrue(Timeline.at(Timeline.ACCENT_FROM, zEnd).move > .98f)
        // The lines go while the blades close over them, never with neither showing
        for (t in Timeline.MOVE_FROM.toInt()..Timeline.MOVE_TO.toInt()) {
            val g = Timeline.at(t.toFloat(), zEnd)
            assertTrue("lines and blades at $t", g.edges > .02f || g.theta > -25f)
        }
    }

    @Test fun endsOnTheAppAtItsSize() {
        val f = Timeline.at(Timeline.LAND_TO, zEnd)
        assertTrue(f.covered && f.done); assertEquals(1f, f.land, 0f); assertEquals(1f, f.swap, 0f)
        assertEquals(Timeline.OPEN_DEG, f.theta, 1e-4f); assertEquals(Timeline.TURN_DEG, f.turn, 1e-4f)
        assertEquals(zEnd, f.zoom, zEnd * 1e-4f)
        assertEquals(1f, f.move, 0f); assertEquals(0f, f.letters, 0f)
    }

    @Test fun theLensEndsPastTheCorners() {
        for ((w, h, unit) in listOf(Triple(1080f, 2404f, 10.8f), Triple(1344f, 2992f, 12.3f), Triple(1440f, 3120f, 9f))) {
            val r = Mark.LENS * unit * Timeline.GROW * Timeline.zoomEnd(unit, w, h)
            assertTrue("lens $r for $w×$h", r >= hypot(w, h) / 2 * 1.1f)
        }
    }

    @Test fun stepsComeInOrder() {
        // The tone marks are one dot in the middle before the shutter snaps
        val snap = Timeline.at(Timeline.CLICK_FROM, zEnd)
        assertEquals(0f, snap.accentScale, 1e-6f); assertEquals(-16f, snap.dotY, 1e-4f); assertEquals(16f, snap.accentY, 1e-4f)
        // The iris is open before the lens grows past the ring's size, and light comes through before the zoom
        assertTrue(Timeline.at(Timeline.ZOOM_FROM, zEnd).theta < -35f)
        assertEquals(1f, Timeline.at(Timeline.ZOOM_FROM, zEnd).reveal, 0f)
        // The accent keeps its size while it can be seen above the ring: it shrinks only once it is inside
        for (t in 0..Timeline.CLICK_FROM.toInt()) {
            val f = Timeline.at(t.toFloat(), zEnd)
            if (f.accentScale < 1f) assertTrue("accent shrinks at $t, at ${f.accentY - 16f}", abs(f.accentY - 16f) < Mark.INSIDE - 3f)
        }
        // A lens off the screen's middle still ends past the farthest corner
        val r = Mark.LENS * 10.8f * Timeline.GROW * Timeline.zoomEnd(10.8f, 1080f, 2404f, 540f, 1300f)
        assertTrue(r >= hypot(540f, 1300f) * 1.1f)
    }

    @Test fun nothingJumps() {
        // Per millisecond, at most: a snap of the shutter is the one quick move, and it is meant
        var last = Timeline.at(0f, zEnd)
        for (i in 1..Timeline.LAND_TO.toInt() + 200) {
            val f = Timeline.at(i.toFloat(), zEnd)
            assertTrue("name at $i", abs(f.move - last.move) < .005f && abs(f.letters - last.letters) < .013f && abs(f.edges - last.edges) < .03f)
            assertTrue("letters at $i", abs(f.aGo - last.aGo) < .013f && abs(f.wGo - last.wGo) < .013f && abs(f.aSize - last.aSize) < .01f && abs(f.wSize - last.wSize) < .01f)
            assertTrue("accent at $i", abs(f.accentY - last.accentY) < .05f && abs(f.dotY - last.dotY) < .05f)
            assertTrue("blades at $i", abs(f.theta - last.theta) < .7f && abs(f.turn - last.turn) < .1f)
            assertTrue("zoom at $i", abs(ln(f.zoom) - ln(last.zoom)) < .01f)
            assertTrue("gallery at $i", abs(f.land - last.land) < .001f && abs(f.swap - last.swap) < .01f && abs(f.reveal - last.reveal) < .01f)
            last = f
        }
    }

    @Test fun aTapFadesItOut() {
        for (tap in listOf(0f, 800f, 1400f, 2000f, 3000f, 4000f, 5200f)) {
            // Nothing jumps at the tap
            val before = Timeline.at(tap, zEnd); val now = Timeline.at(tap, zEnd, tap)
            assertEquals(1f, now.shown, 0f); assertEquals(before.land, now.land, 1e-6f); assertFalse(now.done)
            // A fade later it is over, with the gallery at its size
            val end = Timeline.end(tap)
            assertEquals(tap + Timeline.SKIP_MS, end, 1e-3f)
            val f = Timeline.at(end, zEnd, tap)
            assertTrue(f.done && f.covered); assertEquals(0f, f.shown, 0f); assertEquals(1f, f.land, 1e-6f)
            var last = now
            for (i in 1..Timeline.SKIP_MS) {
                val g = Timeline.at(tap + i, zEnd, tap)
                assertTrue("fade at $tap + $i", g.shown <= last.shown && abs(g.land - last.land) < .01f); last = g
            }
        }
        assertEquals(Timeline.LAND_TO, Timeline.end(null), 0f)
    }

    @Test fun curves() {
        for (e in listOf(Ease.decel, Ease.accel, Ease.std, Ease.inout, Ease.iris, Ease.zoom)) {
            assertEquals(0f, e(0f), 0f); assertEquals(1f, e(1f), 0f)
            var y = 0f; for (i in 1..100) { val v = e(i / 100f); assertTrue(v >= y - 1e-6f); y = v }
        }
        assertEquals(.5f, Ease.inout(.5f), 1e-4f)
        // The design system's spring: overshoots a little, then settles
        val peak = (1..2000).maxOf { Ease.spring(it.toFloat()) }
        assertTrue(peak > 1.005f && peak < 1.03f); assertEquals(1f, Ease.spring(2000f), 1e-3f)
    }
}
