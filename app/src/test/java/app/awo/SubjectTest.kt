package app.awo

import app.awo.edit.Spot
import app.awo.edit.Subject
import app.awo.edit.SubjectBuilder
import org.junit.Assert.*
import org.junit.Test

/** The people in a photo, from the segmenter's answers (edit/Subject.kt). */
class SubjectTest {
    private val n = Subject.SIZE
    private val c = Subject.CLASSES

    /** The segmenter's raw scores for one square: [klass] (x, y in the square's cells) wins clearly, or background. */
    private fun scores(klass: (Int, Int) -> Int): FloatArray = FloatArray(n * n * c).also { s ->
        for (y in 0 until n) for (x in 0 until n) { val k = klass(x, y); for (j in 0 until c) s[(y * n + x) * c + j] = if (j == k) 6f else 0f }
    }

    @Test fun theSquareHoldsAWholeBodyBelowTheFace() {
        // A face 100 px wide in a 3000 × 4000 photo: the square starts above the head and reaches past the feet
        val crop = Subject.cropFor(floatArrayOf(1450f, 500f, 1550f, 620f), 3000, 4000)
        val (x, y, side) = crop.toList()
        assertTrue(y < 500); assertTrue(y + side > 620 + 7 * 120)
        assertEquals(1500f, x + side / 2f, 1f)
        // A face that fills the photo gets the whole photo, centred in its square
        assertArrayEquals(intArrayOf(-500, 0, 4000), Subject.cropFor(floatArrayOf(500f, 500f, 2500f, 3000f), 3000, 4000))
    }

    @Test fun scoresBecomeChancesAndLandWhereTheSquareIs() {
        // A 1000 × 1000 photo; the square is its middle half; the person is the square's left half
        val b = SubjectBuilder(1000, 1000)
        b.add(scores { x, y -> if (x < n / 2) (if (y < n / 4) 3 else 4) else 0 }, intArrayOf(250, 250, 500))
        val s = b.build()
        assertEquals(Subject.GRID, s.w); assertEquals(Subject.GRID, s.h)
        assertTrue(s.person(Spot(.35f, .6f)) > .95f)              // clothes
        assertTrue(s.person(Spot(.35f, .3f)) > .95f); assertTrue(s.face(Spot(.35f, .3f)) > .95f); assertTrue(s.skin(Spot(.35f, .3f)) > .95f)
        assertTrue(s.face(Spot(.35f, .6f)) < .05f)
        assertTrue(s.person(Spot(.65f, .5f)) < .05f)              // the square's background
        assertTrue(s.person(Spot(.1f, .5f)) < .05f)               // outside the square: nobody
        assertFalse(s.isEmpty)
        assertTrue(SubjectBuilder(1000, 1000).build().isEmpty)
    }

    @Test fun overlappingSquaresKeepTheSurerAnswer() {
        val b = SubjectBuilder(800, 600)
        b.add(scores { _, _ -> 4 }, intArrayOf(0, 0, 600))
        b.add(scores { _, _ -> 0 }, intArrayOf(0, 0, 600))
        assertTrue(b.build().person(Spot(.2f, .5f)) > .95f)
    }

    @Test fun aPieceIsOnePersonWhole() {
        // Two people side by side, apart
        val b = SubjectBuilder(1000, 500)
        b.add(scores { x, _ -> if (x in 20..80 || x in 160..230) 4 else 0 }, intArrayOf(0, -250, 1000))
        val s = b.build()
        val left = s.piece(Spot(.2f, .5f))!!
        assertTrue(left[(s.h / 2) * s.w + (s.w * .2f).toInt()])
        assertFalse(left[(s.h / 2) * s.w + (s.w * .75f).toInt()])
        // A tap just beside someone still finds them; a tap far from anyone finds nobody
        assertNotNull(s.piece(Spot(.33f, .5f)))
        assertNull(s.piece(Spot(.5f, .5f)))
    }

    @Test fun theCoreStaysInsideThePersonButNotInsideThePhotosEdge() {
        // A person from column 2 to 7, top to bottom of the photo
        val w = 10; val h = 6
        val person = ByteArray(w * h) { if (it % w in 2..7) 255.toByte() else 0 }
        val none = ByteArray(w * h)
        val s = Subject(w, h, person, none, none, none)
        val c = s.core(Spot(.5f, .5f), cells = 1)!!
        fun at(x: Int, y: Int) = c[y * w + x].toInt() and 255
        assertEquals(0, at(2, 3)); assertEquals(255, at(3, 3)); assertEquals(255, at(6, 3)); assertEquals(0, at(7, 3))
        // The photo's edge cuts the person: they reach it still
        assertEquals(255, at(4, 0)); assertEquals(255, at(4, h - 1))
        assertNull(s.core(Spot(.0f, .5f), cells = 1))
    }

    @Test fun theFirstFocusIsOnTheLargestPerson() {
        val w = 40; val h = 20; val none = ByteArray(w * h)
        // A small person on the left, a large one on the right with an arm held out to the left
        val person = ByteArray(w * h) { i -> val x = i % w; val y = i / w
            if (x in 2..4 && y in 2..8 || x in 26..33 && y in 2..19 || y == 6 && x in 18..25) 255.toByte() else 0 }
        val m = Subject(w, h, person, none, none, none).middle()!!
        assertTrue(m.x * w in 26f..34f)
        assertNull(Subject(w, h, none, none, none, none).middle())
    }

    @Test fun theTextureCarriesEveryPart() {
        val s = Subject(2, 1, byteArrayOf(1, 2), byteArrayOf(3, 4), byteArrayOf(5, 6), byteArrayOf(7, 8))
        assertArrayEquals(byteArrayOf(1, 3, 5, 7, 2, 4, 6, 8), s.rgba())
    }
}
