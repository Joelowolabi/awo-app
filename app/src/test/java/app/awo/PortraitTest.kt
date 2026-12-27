package app.awo

import app.awo.edit.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream

class PortraitTest {
    // ---------------------------------------------------------------- the settings

    @Test fun settingsRoundTrip() {
        val p = Portrait(63, Spot(.25f, .7f))
        assertEquals(p, Portrait.fromJson(JSONObject(p.toJson().toString())))
        assertEquals(Portrait(40), Portrait.fromJson(JSONObject(Portrait(40).toJson().toString())))
    }

    @Test fun aFocusWithNothingBlurredChangesNothing() {
        val off = Recipe(portrait = Portrait(0, Spot(.3f, .6f)))
        assertEquals(Recipe(), off.seen)
        assertNotEquals(Recipe(), Recipe(portrait = Portrait(20, Spot(.3f, .6f))).seen)
        assertTrue(off.isIdentity)
    }

    @Test fun recipeKeepsPortrait() {
        val r = Recipe(Edit().with(Param.Exposure, 10), portrait = Portrait(50, Spot(.5f, .4f)))
        assertEquals(r, Recipe.fromJson(JSONObject(r.toJson().toString())))
        assertFalse(r.copy(edit = Edit()).isIdentity)
        assertTrue(r.copy(edit = Edit(), portrait = Portrait(0, Spot(.5f, .4f))).isIdentity)
    }

    @Test fun oldRecipesStillRead() {
        val r = Recipe.fromJson(JSONObject("""{"values":{"exposure":12},"intensity":90}"""))
        assertEquals(Portrait(), r.portrait); assertEquals(12, r.edit[Param.Exposure])
    }

    @Test fun badValuesArePulledIn() {
        assertEquals(Portrait(100, Spot(1f, 0f)), Portrait.fromJson(JSONObject("""{"blur":400,"focus":[3,-1]}""")))
        assertEquals(Portrait(0), Portrait.fromJson(JSONObject("""{"blur":-5,"focus":[1]}""")))
        assertEquals(Portrait(), Portrait.fromJson(JSONObject("""{"blur":"lots"}""")))
    }

    @Test fun aLookKeepsItsBlurAndSharesItWithoutTheFocus() {
        val look = Look("id", "Warm", Edit().with(Param.Warmth, 20), Group.entries.toSet(), portrait = Portrait(70, Spot(.3f, .4f), 35), everywhere = true)
        val stored = Look.fromJson(JSONObject(look.toStored().toString()), look.pos)!!
        assertEquals(look.portrait, stored.portrait); assertTrue(stored.everywhere)
        // The focus is one photo's own subject, so a file for someone else's photos leaves it out
        val shared = Look.fromJson(JSONObject(look.toJson().toString()))!!
        assertEquals(Portrait(70, null, 35), shared.portrait); assertTrue(shared.everywhere)
        // The colours alone never blur: which photos the blur goes on is decided photo by photo
        assertEquals(Portrait(), look.recipe().portrait)
    }

    @Test fun aLookSavedBeforeThisHasNoBlur() {
        val old = Look("id", "Warm", Edit().with(Param.Warmth, 20), Group.entries.toSet())
        assertFalse(old.toJson().has("portrait"))
        val l = Look.fromJson(JSONObject(old.toStored().toString()), old.pos)!!
        assertTrue(l.portrait.isOff); assertFalse(l.everywhere)
    }

    @Test fun aLookCanBeOnlyBlur() {
        val l = Look.fromJson(JSONObject(Look("id", "Soft", Edit(), emptySet(), portrait = Portrait(50)).toJson().toString()))
        assertEquals(50, l?.portrait?.blur); assertTrue(l!!.applied.isIdentity)
    }

    // ---------------------------------------------------------------- the lens

    private val stats = DepthStats(.1f, .9f)

    @Test fun nothingBlursAtZero() {
        val l = Lens.of(stats, .8f, 0, 4080f)
        for (i in 0..100) assertEquals(0f, l.radius(i / 100f), 0f)
    }

    @Test fun theSubjectStaysSharp() {
        val l = Lens.of(stats, .8f, 50, 4080f)
        assertEquals(0f, l.radius(.8f), 0f)
        assertEquals(0f, l.radius(.8f - l.band + 1e-4f), 0f); assertEquals(0f, l.radius(.8f + l.band - 1e-4f), 0f)
        assertTrue(l.radius(.8f - l.band - .05f) > 0f)
    }

    @Test fun blurGrowsInAStraightLineOutsideTheBand() {
        val l = Lens.of(stats, .8f, 50, 4080f)
        val a = l.radius(.6f); val b = l.radius(.4f); val c = l.radius(.2f)
        assertEquals(b - a, c - b, 1e-3f)
        assertEquals(l.radius(.8f + .1f), l.radius(.8f - .1f), 1e-4f)
    }

    @Test fun theFarEndReachesTheSameShareOfThePictureOnEveryPhoto() {
        // Two maps with different scales: the far end blurs by the same share of the long side at the same setting
        for ((s, f) in listOf(DepthStats(.1f, .9f) to .85f, DepthStats(.4f, .6f) to .58f)) {
            val l = Lens.of(s, f, 100, 1000f)
            assertEquals(Lens.WIDEST * 1000f, l.radius(s.far), 1e-2f)
        }
    }

    @Test fun previewAndSaveLookTheSame() {
        // The blur is the same share of the picture at the editor's 2000 px and at 50 MP
        val small = Lens.of(stats, .8f, 70, 2000f); val big = Lens.of(stats, .8f, 70, 8160f)
        for (i in 0..20) { val d = i / 20f; assertEquals(small.radius(d) / 2000f, big.radius(d) / 8160f, 1e-6f) }
    }

    @Test fun strengthScalesTheBlur() {
        val half = Lens.of(stats, .8f, 50, 4080f); val full = Lens.of(stats, .8f, 100, 4080f)
        assertEquals(2 * half.radius(.2f), full.radius(.2f), 1e-3f)
    }

    // ---------------------------------------------------------------- the depth map

    private fun map(w: Int, h: Int, f: (Int, Int) -> Int) = DepthMap(w, h, ByteArray(w * h) { f(it % w, it / w).toByte() })

    @Test fun statsSkipTheExtremes() {
        val m = map(100, 100) { x, _ -> if (x == 0) 0 else if (x == 99) 255 else 50 + x }
        assertEquals(51 / 255f, m.stats.far, 2 / 255f); assertEquals(148 / 255f, m.stats.near, 2 / 255f)
    }

    @Test fun focusReadsTheMedianAroundThePoint() {
        val m = map(200, 100) { x, _ -> if (x < 100) 40 else 220 }
        assertEquals(40 / 255f, m.at(Spot(.2f, .5f)), 1e-6f); assertEquals(220 / 255f, m.at(Spot(.8f, .5f)), 1e-6f)
    }

    @Test fun nearestFindsTheSubject() {
        // A near blob on the right third over a far background
        val m = map(120, 90) { x, y -> if ((x - 90) * (x - 90) + (y - 50) * (y - 50) < 15 * 15) 230 else 30 + (y / 10) }
        val s = m.nearest()
        assertEquals(90 / 120f, s.x, .03f); assertEquals(50 / 90f, s.y, .03f)
    }

    @Test fun nearestReadsTheSubjectsOwnDepth() {
        // Two people side by side: the middle of all that is near lies between them, on the background. The focus must sit
        // well inside one of them, so the depth read around it is theirs and not half the background's (seen on the emulator).
        val m = map(240, 200) { x, y -> if ((x - 60) * (x - 60) + (y - 100) * (y - 100) < 30 * 30 || (x - 180) * (x - 180) + (y - 100) * (y - 100) < 30 * 30) 200 else 30 }
        val s = m.nearest()
        assertEquals(200 / 255f, m.at(s), .5f / 255)
        val off = minOf(Math.hypot(s.x * 240.0 - 60, s.y * 200.0 - 100), Math.hypot(s.x * 240.0 - 180, s.y * 200.0 - 100))
        assertTrue("$off px from a middle", off < 5)
    }

    @Test fun nearestPrefersTheMiddleToALeafAtTheEdge() {
        // A leaf nearer the lens in a corner, more of it in the frame than of the person in the middle: the person is the subject
        val m = map(240, 200) { x, y ->
            if ((x - 20) * (x - 20) + (y - 180) * (y - 180) < 70 * 70) 250 else if ((x - 120) * (x - 120) + (y - 100) * (y - 100) < 40 * 40) 180 else 30
        }
        val s = m.nearest()
        assertEquals(120 / 240f, s.x, .03f); assertEquals(100 / 200f, s.y, .03f)
    }

    @Test fun lowStoredValuesAreNear() {
        val m = DepthMap.fromCamera(2, 1, byteArrayOf(10, 240.toByte()), null, 1)
        assertTrue((m.near[0].toInt() and 255) > (m.near[1].toInt() and 255))
    }

    @Test fun mapsTurnWithThePhoto() {
        // Stored 3 × 2: 0 1 2 / 3 4 5. Orientation 6 is a quarter turn clockwise: 3 0 / 4 1 / 5 2.
        val a = ByteArray(6) { it.toByte() }
        val (w, h, o) = DepthMap.upright(3, 2, a, 6)
        assertEquals(2, w); assertEquals(3, h); assertArrayEquals(byteArrayOf(3, 0, 4, 1, 5, 2), o)
        assertArrayEquals(byteArrayOf(5, 4, 3, 2, 1, 0), DepthMap.upright(3, 2, a, 3).third)
        assertArrayEquals(byteArrayOf(2, 1, 0, 5, 4, 3), DepthMap.upright(3, 2, a, 2).third)
        assertArrayEquals(byteArrayOf(2, 5, 1, 4, 0, 3), DepthMap.upright(3, 2, a, 8).third)
        for (k in 1..8) { val (ww, hh, t) = DepthMap.upright(3, 2, a, k); assertEquals(6, ww * hh); assertEquals(15, t.sumOf { it.toInt() }) }
    }

    // ---------------------------------------------------------------- keeping what hangs together

    @Test fun specksOnTheirOwnAreDropped() {
        val w = 20; val h = 10
        val sure = ByteArray(w * h); val alpha = ByteArray(w * h)
        for (y in 3..6) for (x in 2..5) sure[y * w + x] = 255.toByte()
        for (x in 6..9) alpha[4 * w + x] = 120.toByte()             // a strand from the subject
        alpha[2 * w + 16] = 200.toByte()                              // a speck far away
        val k = Connect.keep(alpha, sure, w, h)
        assertEquals(255.toByte(), k[4 * w + 9]); assertEquals(255.toByte(), k[4 * w + 10])     // the strand, grown by one
        assertEquals(0.toByte(), k[2 * w + 16]); assertEquals(0.toByte(), k[8 * w + 15])
    }

    @Test fun colourOverrulesTheDepthOnlyForWhatIsThin() {
        val w = 1536; val h = 120                                      // at 1536 px, patches over 10 px wide are the depth's
        val sure = ByteArray(w * h); val alpha = ByteArray(w * h); val depth = ByteArray(w * h)
        for (y in 0 until h) for (x in 0 until 200) { sure[y * w + x] = 255.toByte(); alpha[y * w + x] = 255.toByte(); depth[y * w + x] = 255.toByte() }
        for (y in 60..61) for (x in 200..400) alpha[y * w + x] = 200.toByte()          // a strand of hair, too thin for the depth map
        for (y in 10..40) for (x in 200..260) { alpha[y * w + x] = 200.toByte(); depth[y * w + x] = 64 }    // a grey patch the depth calls background
        for (y in 80..110) for (x in 200..260) { alpha[y * w + x] = 200.toByte(); depth[y * w + x] = 200.toByte() }  // one the depth agrees with
        val k = Connect.keep(alpha, sure, w, h, depth = depth)
        assertEquals(255, k[60 * w + 300].toInt() and 255)
        assertEquals(82, k[25 * w + 230].toInt() and 255)                                // the depth's own say, 64 of 200
        assertEquals(255, k[95 * w + 230].toInt() and 255)
        assertEquals(255, k[50 * w + 100].toInt() and 255)
        val same = Connect.keep(alpha, sure, w, h)
        assertEquals(255, same[25 * w + 230].toInt() and 255)                            // without the depth, as before
    }

    @Test fun openingKeepsWhatIsWideEnough() {
        val w = 40; val h = 30; val m = BooleanArray(w * h)
        for (y in 5..25) for (x in 5..25) m[y * w + x] = true                          // 21 wide
        for (x in 26..39) { m[15 * w + x] = true; m[16 * w + x] = true }               // 2 wide
        val o = Connect.opened(m, w, h, 3)
        assertTrue(o[15 * w + 15]); assertTrue(o[15 * w + 6]); assertFalse(o[15 * w + 33]); assertFalse(o[2 * w + 2])
    }

    // ---------------------------------------------------------------- reading the container

    private fun segment(marker: Int, body: ByteArray) = byteArrayOf(0xFF.toByte(), marker.toByte(), ((body.size + 2) shr 8).toByte(), (body.size + 2).toByte()) + body

    /** A JPEG-shaped file: the photo with its XMP, then each item's bytes in order, as Pixel cameras write them. */
    private fun file(xmp: String, vararg items: ByteArray, padding: Int = 0): ByteArray {
        val o = ByteArrayOutputStream()
        o.write(byteArrayOf(0xFF.toByte(), 0xD8.toByte()))
        o.write(segment(0xE1, "http://ns.adobe.com/xap/1.0/\u0000".toByteArray() + xmp.toByteArray()))
        o.write(segment(0xDA, ByteArray(10)))
        o.write(ByteArray(300) { 7 }); o.write(byteArrayOf(0xFF.toByte(), 0xD9.toByte()))
        for (it in items) { o.write(it); o.write(ByteArray(padding)) }
        return o.toByteArray()
    }
    private fun jpeg(n: Int, fill: Int) = byteArrayOf(0xFF.toByte(), 0xD8.toByte()) + ByteArray(n - 2) { fill.toByte() }

    private fun dir(vararg items: Triple<String, String, Int>, padding: Int = 0) = """<x:xmpmeta xmlns:x="adobe:ns:meta/"><rdf:RDF><rdf:Description><Container:Directory><rdf:Seq>""" +
        items.joinToString("") { (sem, mime, len) -> """<rdf:li rdf:parseType="Resource"><Container:Item Item:Mime="$mime" Item:Semantic="$sem" Item:Length="$len"${if (padding > 0 && sem != "Primary") " Item:Padding=\"$padding\"" else ""}/></rdf:li>""" } +
        "</rdf:Seq></Container:Directory></rdf:Description></rdf:RDF></x:xmpmeta>"

    @Test fun findsTheDepthItem() {
        val gain = jpeg(500, 1); val depth = jpeg(800, 2); val conf = jpeg(300, 3)
        val f = file(dir(Triple("Primary", "image/jpeg", 0), Triple("GainMap", "image/jpeg", 500), Triple("Depth", "image/jpeg", 800), Triple("Confidence", "image/jpeg", 300)), gain, depth, conf)
        assertEquals(listOf("Primary", "GainMap", "Depth", "Confidence"), DepthFile.items(f).map { it.semantic })
        assertArrayEquals(depth, DepthFile.item(f, "Depth")); assertArrayEquals(conf, DepthFile.item(f, "Confidence"))
    }

    @Test fun readsPaddingAndChildElements() {
        val depth = jpeg(64, 9)
        val f = file(dir(Triple("Primary", "image/jpeg", 0), Triple("Depth", "image/jpeg", 64), padding = 4), depth, padding = 4)
        assertArrayEquals(depth, DepthFile.item(f, "Depth"))
        val x = """<GContainer:Directory><rdf:Seq><rdf:li><GContainer:Item><Item:Mime>image/jpeg</Item:Mime><Item:Semantic>Primary</Item:Semantic></GContainer:Item></rdf:li>""" +
            """<rdf:li><GContainer:Item><Item:Mime>image/jpeg</Item:Mime><Item:Semantic>Depth</Item:Semantic><Item:Length>64</Item:Length></GContainer:Item></rdf:li></rdf:Seq></GContainer:Directory>"""
        assertArrayEquals(depth, DepthFile.item(file(x, depth), "Depth"))
    }

    @Test fun noDepthOrBrokenOnesGiveNothing() {
        val gain = jpeg(500, 1)
        assertNull(DepthFile.item(file(dir(Triple("Primary", "image/jpeg", 0), Triple("GainMap", "image/jpeg", 500)), gain), "Depth"))
        // A length longer than the file, a depth item that isn't a JPEG, a file with no XMP, not a JPEG at all
        assertNull(DepthFile.item(file(dir(Triple("Primary", "image/jpeg", 0), Triple("Depth", "image/jpeg", 90000)), gain), "Depth"))
        assertNull(DepthFile.item(file(dir(Triple("Primary", "image/jpeg", 0), Triple("Depth", "image/jpeg", 500)), ByteArray(500) { 4 }), "Depth"))
        assertNull(DepthFile.item(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xD9.toByte()), "Depth"))
        assertNull(DepthFile.item(ByteArray(100), "Depth"))
        assertTrue(DepthFile.items(ByteArray(3)).isEmpty())
    }

    @Test fun theItemsOwnXmpIsNotTheDirectory() {
        // The gain map carries XMP of its own after the photo; only the photo's counts
        val inner = segment(0xE1, "http://ns.adobe.com/xap/1.0/\u0000<Container:Item Item:Semantic=\"Depth\" Item:Length=\"5\"/>".toByteArray())
        val gain = byteArrayOf(0xFF.toByte(), 0xD8.toByte()) + inner + ByteArray(40)
        val f = file(dir(Triple("Primary", "image/jpeg", 0), Triple("GainMap", "image/jpeg", gain.size)), gain)
        assertEquals(listOf("Primary", "GainMap"), DepthFile.items(f).map { it.semantic }); assertNull(DepthFile.item(f, "Depth"))
    }

    // ---------------------------------------------------------------- the whole subject, and Depth

    @Test fun depthIsKeptAndPulledIn() {
        val p = Portrait(60, Spot(.4f, .5f), 80)
        assertEquals(p, Portrait.fromJson(JSONObject(p.toJson().toString())))
        assertEquals(Portrait.DEPTH, Portrait.fromJson(JSONObject("""{"blur":30}""")).depth)
        assertEquals(100, Portrait.fromJson(JSONObject("""{"blur":30,"depth":900}""")).depth)
        assertEquals(Portrait.DEPTH, Portrait.fromJson(JSONObject("""{"blur":30,"depth":"deep"}""")).depth)
        assertEquals(0, Portrait(0, null, 80).changed); assertEquals(1, Portrait(30).changed); assertEquals(2, Portrait(30, null, 20).changed)
        // Off with any depth is still nothing
        assertEquals(Recipe(), Recipe(portrait = Portrait(0, Spot(.3f, .6f), 90)).seen)
    }

    @Test fun theWholeSpanStaysSharpAtEveryDepth() {
        val span = Span(.6f, .8f, .65f)
        for (depth in listOf(0, 25, 50, 75, 100)) {
            val l = Lens.of(stats, span, 50, depth, 4080f)
            for (i in 0..20) assertEquals("Depth $depth", 0f, l.radius(.6f + i / 20f * .2f), 0f)
        }
        assertTrue(Lens.of(stats, span, 50, Portrait.DEPTH, 4080f).radius(.6f - Lens.BAND * stats.spread - .05f) > 0f)
        // A point span is exactly the old lens
        val old = Lens.of(stats, .7f, 50, 4080f); val now = Lens.of(stats, Span.at(.7f), 50, Portrait.DEPTH, 4080f)
        assertEquals(old, now)
    }

    @Test fun depthIsALensesDepthOfField() {
        val span = Span(.6f, .8f, .65f); val at = { depth: Int, d: Float -> Lens.of(stats, span, 100, depth, 1000f).radius(d) }
        for (d in listOf(.1f, .25f, .4f)) {
            // Every step of ten takes blur away, wherever there is any: the control never does nothing, and never turns back
            for (t in 10..100 step 10) assertTrue("$d at $t", at(t, d) < at(t - 10, d) || at(t - 10, d) == 0f)
        }
        // The far end: more than at the middle at 0, the middle's own at 50, and hardly any at 100 (it was the same at all three)
        assertEquals(Lens.WIDEST * 1000f * (1 + Lens.MORE), at(0, stats.far), .1f); assertEquals(Lens.WIDEST * 1000f, at(50, stats.far), .1f)
        assertEquals(Lens.WIDEST * 1000f * (1 - Lens.DEEP), at(100, stats.far), .1f)
        // Close to the subject the blur comes on sooner at 0, and at 100 there is none
        assertTrue(at(0, .45f) > 2f * at(50, .45f)); assertEquals(0f, at(100, .4f), 0f)
        // The part of the photo the matte calls the subject is the same at every Depth
        for (d in listOf(0, 100)) { val l = Lens.of(stats, span, 50, d, 4080f); assertEquals(Lens.of(stats, span, 50, 50, 4080f).band, l.band, 0f) }
        assertEquals(0f, Lens.of(stats, span, 0, 0, 4080f).widest, 0f)
    }

    @Test fun theCacheKnowsAPhotoByWhatItHolds() {
        fun key(bytes: ByteArray): String {
            val f = java.io.File.createTempFile("awo", ".jpg"); f.deleteOnExit(); f.writeBytes(bytes)
            return java.io.RandomAccessFile(f, "r").use { app.awo.data.contentKey(it.channel, sample = 64) }
        }
        val photo = ByteArray(1000) { (it * 31 % 251).toByte() }
        // The same photo copied anywhere, under any name
        assertEquals(key(photo), key(photo.copyOf()))
        // A change at the start or the end, or in the length, is another photo
        assertNotEquals(key(photo), key(photo.copyOf().also { it[3] = 9 }))
        assertNotEquals(key(photo), key(photo.copyOf().also { it[it.size - 2] = 9 }))
        assertNotEquals(key(photo), key(photo.copyOf(999)))
        // A file smaller than the sample is read whole
        assertEquals(40, key(byteArrayOf(1, 2, 3)).length)
    }

    /** A made-up scene: a far wall, a floor coming nearer down the picture, and a person standing on it, head to toe. */
    private fun stairs(w: Int = 120, h: Int = 200): DepthMap = map(w, h) { x, y ->
        val floor = 40 + y * 120 / h                                   // the floor nears the camera lower down
        val person = x in 50..70 && y in 30..170
        if (person) 150 + (y - 30) * 30 / 140 else if (y > h / 2) floor else 30
    }

    @Test fun aTapOnTheHipKeepsTheFace() {
        val d = stairs()
        val hip = Spot(60 / 120f, 110 / 200f); val face = Spot(60 / 120f, 40 / 200f); val feet = Spot(60 / 120f, 165 / 200f)
        val span = d.span(hip)
        for (s in listOf(hip, face, feet)) assertTrue("${d.at(s)} in $span", d.at(s) in span.lo..span.hi)
        // and the wall behind is not part of it
        assertTrue(d.at(Spot(.1f, .1f)) < span.lo)
        val l = Lens.of(d.stats, span, 60, Portrait.DEPTH, 2000f)
        assertEquals(0f, l.radius(d.at(face)), 0f); assertEquals(0f, l.radius(d.at(hip)), 0f)
        assertTrue(l.radius(d.at(Spot(.1f, .1f))) > 0f)
    }

    @Test fun aPersonFromTheMaskIsTakenWholeEvenWhereTheirDepthJumps() {
        // Depth that breaks the person in two (an arm held out towards the camera): growing alone would stop at the jump
        val w = 100; val h = 100
        val d = map(w, h) { x, y -> if (x in 40..60 && y in 10..90) (if (y < 50) 160 else 220) else 40 }
        val grown = d.span(Spot(.5f, .7f))
        assertTrue(grown.lo > 200 / 255f)
        val mask = ByteArray(Subject.GRID * Subject.GRID / 4)
        val sw = Subject.GRID / 2; val sh = Subject.GRID / 2
        for (y in 0 until sh) for (x in 0 until sw) if (x * w / sw in 40..60 && y * h / sh in 10..90) mask[y * sw + x] = 255.toByte()
        val subject = Subject(sw, sh, mask, ByteArray(sw * sh), ByteArray(sw * sh), ByteArray(sw * sh))
        val whole = d.span(Spot(.5f, .7f), subject)
        assertEquals(160 / 255f, whole.lo, 2 / 255f); assertEquals(220 / 255f, whole.hi, 2 / 255f)
        assertEquals(d.at(Spot(.5f, .7f)), whole.at, 1e-6f)
    }

    @Test fun aThingGrowsNoFurtherThanItsOwnDepth() {
        // A vase on a table running away from the camera: the table's slope is gentle, so the growth is capped
        val d = map(100, 100) { x, y -> if (x in 45..55 && y in 30..60) 200 else 60 + y }
        val span = d.span(Spot(.5f, .45f))
        assertEquals(200 / 255f, span.lo, 1 / 255f); assertEquals(200 / 255f, span.hi, 1 / 255f)
        val floor = d.span(Spot(.1f, .5f))
        assertTrue(floor.hi - floor.lo <= 2 * DepthMap.GROW * d.stats.spread + 2 / 255f)
    }

    @Test fun theModelsDepthIsTurnedIntoNearness() {
        // Larger is further for the model; the map has the nearest at 255
        val w = 50; val h = 40
        val depth = FloatArray(w * h) { i -> 1f + (i % w) / 5f }          // nearer to the left
        val m = DepthMap.fromModel(w, h, depth)
        assertTrue(m.estimated)
        assertEquals(255, m.near[0].toInt() and 255); assertEquals(0, m.near[w - 1].toInt() and 255)
        assertTrue(m.at(Spot(.02f, .5f)) > m.at(Spot(.5f, .5f))); assertTrue(m.at(Spot(.5f, .5f)) > m.at(Spot(.98f, .5f)))
        for (x in 1 until w) assertTrue((m.near[x].toInt() and 255) <= (m.near[x - 1].toInt() and 255))
        // What can't be read counts as furthest, and doesn't stretch the rest
        val bad = depth.copyOf().also { it[0] = Float.NaN; it[1] = 0f; it[2] = -3f }
        val n = DepthMap.fromModel(w, h, bad)
        assertEquals(0, n.near[0].toInt() and 255); assertEquals(0, n.near[2].toInt() and 255)
        assertEquals((m.near[w * 20 + 10].toInt() and 255).toFloat(), (n.near[w * 20 + 10].toInt() and 255).toFloat(), 3f)
    }
}
