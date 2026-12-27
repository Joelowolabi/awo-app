package app.awo.edit

import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * A look from any picture: a film still, a screenshot, someone else's photo. Its tones are
 * measured as a photo's are, and the colour of its near-grey shadows and highlights is read, in the OKLab the shader
 * grades in. The draft is a look like any other: it evens each photo out towards the picture's brightness and contrast,
 * then gives it the picture's colour in the shadows and highlights, its saturation against the user's own photos, and
 * its lifted blacks if it has them.
 */
object Borrow {
    /** Colour weaker than this, in OKLab, is near grey: where grading shows, and where a subject's own colour doesn't. */
    const val NEAR = .06f
    /** Shadows and highlights, by OKLab lightness, matched to where the shader's tints act. */
    const val SHADOW = .5f; const val HIGHLIGHT = .72f
    /** A share of the picture this small says nothing about its colour. */
    const val FEW = .005f

    /** The picture as a look sees it: its tones, the colour of its shadows and highlights (OKLab a, b), and its blackest black. */
    class Read(val tones: Analysis, val shadow: Pair<Float, Float>, val highlight: Pair<Float, Float>, val floor: Float)

    /** From a small copy of the picture: [px] are its ARGB pixels, [w] to a row. */
    fun read(px: IntArray, w: Int): Read {
        val tones = Analysis.measure(px, w)
        val sa = ArrayList<Float>(); val sb = ArrayList<Float>(); val ha = ArrayList<Float>(); val hb = ArrayList<Float>()
        for (c in px) {
            val (l, a, b) = Tables.oklab(linear((c shr 16 and 255) / 255f), linear((c shr 8 and 255) / 255f), linear((c and 255) / 255f))
            if (hypot(a, b) > NEAR) continue
            if (l < SHADOW && l > .08f) { sa += a; sb += b } else if (l > HIGHLIGHT && l < .985f) { ha += a; hb += b }
        }
        val few = px.size * FEW
        fun colour(a: List<Float>, b: List<Float>) = if (a.size < few) 0f to 0f else median(a) to median(b)
        // The blackest black: the brightness below which the darkest 1 % of the picture lies
        var seen = 0; val enough = tones.bars.sum() * .01f; var floor = 0f
        for ((i, n) in tones.bars.withIndex()) { seen += n; if (seen >= enough) { floor = i.toFloat() / tones.bars.size; break } }
        return Read(tones, colour(sa, sb), colour(ha, hb), floor)
    }

    /** The draft: [yours] are analyses of the user's own photos, so "as vivid as the picture" is measured against them. */
    fun look(r: Read, yours: List<Analysis>, name: String): Look {
        val vivid = yours.map { it.saturation }.filter { it > 0f }.let { if (it.isEmpty()) .3f else median(it) }
        var e = Edit()
        // A black-and-white picture makes a black-and-white look
        val sat = if (r.tones.saturation < .03f) -100 else ((r.tones.saturation / vivid - 1f) * 100f).roundToInt().coerceIn(-70, 40)
        if (sat <= -6 || sat >= 6) e = e.with(Param.Saturation, sat)
        e = grade(e, r.shadow, Param.ShadowTintHue, Param.ShadowTintAmount)
        e = grade(e, r.highlight, Param.HighlightTintHue, Param.HighlightTintAmount)
        // Lifted blacks, as on matte film: the shader's Fade raises black to .148 of its amount
        if (r.floor > .035f) e = e.with(Param.Fade, (r.floor / .148f * 100f).roundToInt().coerceIn(0, 80))
        val groups = Group.entries.filter { e.changed(it) > 0 }.toSet().ifEmpty { setOf(Group.Light) }
        // Photos are evened out to the picture's brightness and contrast, on a neutral white: the colour comes from the grading
        return Look(name = name, edit = e, groups = groups, adaptive = Adaptive(true, 80, Target(r.tones.mean, r.tones.contrast, 5500f, 0f)))
    }

    /** The hue on the grading wheel that points closest to OKLab ([a], [b]). */
    fun hueOf(a: Float, b: Float): Int = (0 until 360).maxBy { val (x, y) = Tables.hueDirection(it); x * a + y * b }

    private fun grade(e: Edit, ab: Pair<Float, Float>, hue: Param, amount: Param): Edit {
        val c = hypot(ab.first, ab.second); if (c < .006f) return e
        // The shader moves grey by a tenth of OKLab's colour for each full step of tint
        return e.with(hue, hueOf(ab.first, ab.second)).with(amount, (c / .10f * 100f).roundToInt().coerceIn(1, 60))
    }

    private fun median(v: List<Float>): Float { val s = v.sorted(); return s[s.size / 2] }
}
