package app.awo.engine

import android.graphics.Bitmap
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.ColorSpace
import android.graphics.Paint
import android.graphics.Rect
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.GLES30.*
import android.opengl.GLUtils
import app.awo.edit.Area
import app.awo.edit.Connect
import app.awo.edit.Curves
import app.awo.edit.Cut
import app.awo.edit.DepthMap
import app.awo.edit.Edge
import app.awo.edit.Edit
import app.awo.edit.Lens
import app.awo.edit.Outline
import app.awo.edit.Param
import app.awo.edit.plus
import app.awo.edit.Portrait
import app.awo.edit.Parts
import app.awo.edit.Pick
import app.awo.edit.Recipe
import app.awo.edit.Spot
import app.awo.edit.SkinTones
import app.awo.edit.Subject
import app.awo.edit.Tables
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * A decoded photo the engine can draw from. [fullW] × [fullH] is the original's size, which the engine
 * needs so that grain, sharpening and noise reduction look the same at every output size.
 */
class Picture(val bitmap: Bitmap, val fullW: Int = bitmap.width, val fullH: Int = bitmap.height) {
    val isP3 = bitmap.colorSpace == ColorSpace.get(ColorSpace.Named.DISPLAY_P3)

    /** The camera's depth map, upright like [bitmap], when the photo carries one (data/DepthMaps.kt). Portrait blur needs it. */
    @Volatile var depth: DepthMap? = null

    /** The skin of the people in it, once looked for (engine/Skins.kt). Skin tone changes only that. */
    @Volatile var skin: SkinTones? = null

    /** The people in it, whole, once looked for (data/Subjects.kt). A tap on one keeps all of them sharp in portrait blur. */
    @Volatile var subject: Subject? = null

    /** The subjects found in it so far, each by what asked for it (data/Outlines.kt); a pick that found nothing is in [missed]. */
    val outlines = java.util.concurrent.ConcurrentHashMap<Pick, Outline>()
    val missed: MutableSet<Pick> = java.util.Collections.synchronizedSet(HashSet())
    private var cutFor: Triple<Pick, Outline, DepthMap>? = null
    private var cutWas: Cut? = null

    /** No depth at all: where the subject is cut out only to be edited, how far things are doesn't matter. */
    private val level by lazy { val k = 256f / max(fullW, fullH); val w = max(8, (fullW * k).roundToInt()); val h = max(8, (fullH * k).roundToInt()); DepthMap(w, h, ByteArray(w * h)) }

    /**
     * The photo cut round the subject [pick] means, once that has been found. Its depth counts only for [blur]: a part that
     * is only edited is cut the same whether the depth is known or not, as the editor may know it and a save not. The last
     * one is kept.
     */
    @Synchronized fun cut(pick: Pick, blur: Boolean): Cut? {
        val o = outlines[pick] ?: return null; val d = depth?.takeIf { blur } ?: level
        cutFor?.let { if (it.first == pick && it.second === o && it.third === d) return cutWas }
        return Cut.of(d, o).also { cutWas = it; cutFor = Triple(pick, o, d) }
    }

    /** How strong this copy's own noise is, in brightness steps where white is 1. Measured once, on 64 small squares. */
    val noise: Float by lazy {
        val n = NOISE_SQUARE; val w = bitmap.width; val h = bitmap.height
        if (w < n || h < n) return@lazy .003f
        val px = IntArray(64 * n * n)
        for (a in 0 until 8) for (b in 0 until 8) bitmap.getPixels(px, a * n * n * 8 + b * n, n * 8, ((w - n) * (b + .5f) / 8).toInt(), ((h - n) * (a + .5f) / 8).toInt(), n, n)
        noiseOfSquares(px)
    }
}

internal const val NOISE_SQUARE = 24

/**
 * Noise from 8 × 8 squares laid side by side in [px]. In each, a filter that cancels flat areas, slopes and straight edges
 * leaves mostly the noise (Immerkær's method); the calmest quarter of the squares is taken, because a busy one has texture too.
 */
internal fun noiseOfSquares(px: IntArray): Float {
    val n = NOISE_SQUARE; val row = n * 8; val found = ArrayList<Float>(); val y = FloatArray(n * n)
    for (a in 0 until 8) for (b in 0 until 8) {
        var mean = 0f
        for (i in 0 until n * n) { val c = px[(a * n + i / n) * row + b * n + i % n]; y[i] = ((c shr 16 and 255) * .25f + (c shr 8 and 255) * .5f + (c and 255) * .25f) / 255f; mean += y[i] }
        mean /= n * n; if (mean <= .06f || mean >= .94f) continue
        var sum = 0.0
        for (j in 1 until n - 1) for (i in 1 until n - 1) {
            val k = j * n + i
            val v = y[k - n - 1] - 2 * y[k - n] + y[k - n + 1] - 2 * y[k - 1] + 4 * y[k] - 2 * y[k + 1] + y[k + n - 1] - 2 * y[k + n] + y[k + n + 1]
            sum += v * v
        }
        found += (sqrt(sum / ((n - 2) * (n - 2))) / 6).toFloat()
    }
    if (found.size < 6) return .003f
    found.sort(); return found[found.size / 4]
}

/** Draws recipes on the GPU. One thread, one context, shared by the preview, thumbnails and exports. */
object Engine {
    private val gl = Executors.newSingleThreadExecutor { Thread(it, "awo-gl").apply { priority = Thread.MAX_PRIORITY } }.asCoroutineDispatcher()
    private var ready = false
    private var maxTexture = 4096
    private val programs = HashMap<String, Int>()

    private class Tex(val id: Int, val w: Int, val h: Int)
    /** A texture to draw into, with its framebuffer. [used] is the draw that last used it. */
    private class Slot(val tex: Tex, val fbo: Int, val bytes: Long) { var used = 0L }
    private val sources = LinkedHashMap<Picture, Tex>(8, .75f, true)
    private val targets = LinkedHashMap<String, Slot>()
    private var targetBytes = 0L
    /** Counts the draws, so that a texture the current draw still needs is never let go. */
    private var drawn = 0L
    private var curveFor: Any? = null
    private var curveTex = 0
    private var mixerFor: Any? = null
    private var mixerTex = 0
    private var pixels: ByteBuffer = ByteBuffer.allocateDirect(0)

    /** The size a recipe comes out at, fitted inside [maxW] × [maxH] and never larger than the original. */
    fun sizeFor(p: Picture, r: Recipe, maxW: Int, maxH: Int): Pair<Int, Int> {
        val (w, h) = r.geometry.outputSize(p.fullW, p.fullH)
        val k = min(1f, min(maxW.toFloat() / w, maxH.toFloat() / h))
        return max(1, Math.round(w * k)) to max(1, Math.round(h * k))
    }

    /** A finished picture that fits inside [maxW] × [maxH]; with [zebra], what is pure white or black is striped. */
    suspend fun render(p: Picture, r: Recipe, maxW: Int, maxH: Int = maxW, zebra: Boolean = false): Bitmap { val (w, h) = sizeFor(p, r, maxW, maxH); faces(p, r); return draw(p, r, w, h, zebra) }

    /** The finished picture at the original's full size. */
    suspend fun export(p: Picture, r: Recipe): Bitmap { val (w, h) = r.geometry.outputSize(p.fullW, p.fullH); faces(p, r); return draw(p, r, w, h) }

    /** Skin tone needs to know whose skin it is: the faces are found the first time it's used on a photo. */
    private suspend fun faces(p: Picture, r: Recipe) { if (r.intensity != 0 && Area.entries.any { r.edit(it)[Param.SkinTone] != 0 }) Skins.attach(p) }

    /** Frees what a photo holds on the GPU. */
    suspend fun forget(p: Picture) = withContext(gl) {
        for (k in listOfNotNull(p, smalls.remove(p))) sources.remove(k)?.let { glDeleteTextures(1, intArrayOf(it.id), 0) }
        portrayals.remove(p)?.let { free(it) }
        SubjectTextures.free(p)
        if (keptFor === p) { kept?.let { free(it) }; kept = null; keptKey = null; keptFor = null }
    }

    private suspend fun draw(p: Picture, r: Recipe, w: Int, h: Int, zebra: Boolean = false): Bitmap = withContext(gl) {
        if (!zebra && r.isIdentity && p.bitmap.width == w && p.bitmap.height == h) return@withContext p.bitmap
        start()
        drawn++
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888, true, p.bitmap.colorSpace ?: ColorSpace.get(ColorSpace.Named.SRGB))
        val job = Job(p, r, w, h, zebra)
        job.surroundings()
        job.portrait()
        val step = if (max(w, h) <= WHOLE) max(w, h) else TILE
        for (y in 0 until h step step) for (x in 0 until w step step) {
            ensureActive()
            job.tile(Rect(x, y, min(w, x + step), min(h, y + step)), out)
        }
        if (max(w, h) > WHOLE) { clearTargets(); freeLayers() }
        out
    }

    private class Job(val p: Picture, val r: Recipe, val w: Int, val h: Int, val zebra: Boolean = false) {
        val e: Edit = if (r.intensity == 0) Edit() else r.edit
        private val parts = if (r.intensity == 0) Parts() else r.parts
        val geo = r.geometry.matrix(p.fullW, p.fullH)
        /** Output pixels per original pixel. */
        val scale = w / (r.geometry.crop.w * r.geometry.frame(p.fullW, p.fullH).first)
        /** Everything is worked out in linear Display P3, and goes back to the file's own colours at the very end. */
        val toWork = if (p.isP3) Tables.IDENTITY else Tables.SRGB_P3
        val toFile = if (p.isP3) Tables.IDENTITY else Tables.P3_SRGB
        val fileLuma = if (p.isP3) Tables.LUMA_P3 else Tables.LUMA_SRGB
        /** Original pixels per pixel of the copy being drawn from, over output pixels per original pixel: above 1 is shrinking. */
        val shrink = p.bitmap.width.toFloat() / p.fullW / scale
        /** Shrinking averages noise away too. */
        val noise = max(p.noise, .0012f) / max(1f, shrink)
        /** Anything that the main pass has to do; the rest lives in the first and last passes. */
        val styled = !e.copy(values = e.values.filterKeys { it !in OUTSIDE }).isIdentity
        val preWb = if (r.pre.warmth == 0f && r.pre.tint == 0f) null else Tables.whiteBalance(r.pre.warmth, r.pre.tint)
        fun f(x: Param) = e[x] / 100f

        /**
         * Portrait blur's lens, when the recipe asks for blur and the photo has depth. Its blur is counted in output
         * pixels, from the uncropped photo's long side, so the preview and every size of save look the same.
         */
        private val cut: Cut? = if (r.portrait.isOff && parts.isOff) null else p.cut(r.portrait.pick, blur = !r.portrait.isOff)
        val lens: Lens? = if (r.portrait.isOff || p.depth == null) null else if (cut != null) Lens.cut(r.portrait.blur, r.portrait.depth, max(p.fullW, p.fullH) * scale).takeIf { it.widest >= .5f } else p.depth?.let { d ->
            // The whole subject at the focus, front to back: a tap on the hip keeps the face sharp too
            val span = d.span(r.portrait.focus ?: d.auto, p.subject)
            Lens.of(d.stats, span, r.portrait.blur, r.portrait.depth, max(p.fullW, p.fullH) * scale).takeIf { it.widest >= .5f }
        }
        /** The tapped person, whole (edit/Subject.kt), kept sharp along with the depth band at every Depth. */
        private val person: Pair<Subject, Spot>? = if (lens == null || cut != null) null else
            p.subject?.let { s -> p.depth?.let { d -> s to (r.portrait.focus ?: d.auto) } }
        /** The subject and the background each have tools of their own (edit/Parts.kt). Without a subject there is only the whole. */
        private val split = !parts.isOff && cut != null
        private val cutLens = lens ?: PART

        /** The tone and colour tools' values for all of the photo, or for one part of it, with what they need to know of it. */
        inner class Tone(private val e: Edit, private val curves: List<Curves>, private val tag: String) {
            private val local = LOCAL.any { e[it] != 0 }
            private val wb = if (e[Param.Warmth] == 0 && e[Param.Tint] == 0) null else Tables.whiteBalance(e[Param.Warmth].toFloat(), e[Param.Tint].toFloat())
            private var guide: Tex? = null
            private var hazeMap: Tex? = null
            private var air: Tex? = null
            private fun f(x: Param) = e[x] / 100f

            fun early(g: Int) {
                set3(g, "uLuma", Tables.LUMA_P3); mat(g, "uEdge", toFile)
                mat(g, "uPreWb", preWb?.matrix ?: Tables.IDENTITY); set1(g, "uPreEv", r.pre.stops + (preWb?.stops ?: 0f)); set1(g, "uPreCon", r.pre.contrast / 100f)
                mat(g, "uWb", wb?.matrix ?: Tables.IDENTITY); set1(g, "uEv", f(Param.Exposure) * 2f); set1(g, "uCon", f(Param.Contrast))
            }

            /** The 512 px copy that tells the local tools what surrounds each pixel, and for Dehaze, how much air is in front of it. */
            fun surroundings() {
                if (!local) return
                val k = PROXY / max(w, h).toFloat(); val pw = max(8, Math.round(w * k)); val ph = max(8, Math.round(h * k))
                val src = small(p)
                val a = pass("p0$tag", pw, ph, Shaders.PROXY) { g -> bind(g, "uTex", 0, src); setGeo(g, geo); mat(g, "uIn", toWork); early(g) }
                // The air's colour comes from the haziest places; then darkness is judged against it, so a blue haze counts as haze
                val first = if (e[Param.Dehaze] != 0) darkest("dk0$tag", a, null) else null
                val sky = first?.let { d -> pass("air0$tag", 1, 1, Shaders.AIR) { g -> bind(g, "uTex", 0, a); bind(g, "uDark", 1, d); set3(g, "uLuma", Tables.LUMA_P3) } }
                val dark = if (sky != null) darkest("dk$tag", a, sky) else a
                val st = pass("st$tag", pw, ph, Shaders.STATS) { g -> bind(g, "uTex", 0, a); bind(g, "uDark", 1, dark) }
                val far = blur("wide$tag", st, 15f); val near = blur("near$tag", st, 5f)
                val ab = pass("ab$tag", pw, ph, Shaders.GUIDE) { g -> bind(g, "uWide", 0, far); bind(g, "uNear", 1, near) }
                guide = blur("guide$tag", ab, 5f)
                if (sky != null) {
                    val hz = pass("hz0$tag", pw, ph, Shaders.HAZE) { g -> bind(g, "uTex", 0, far) }
                    val map = blur("haze$tag", hz, 8f); hazeMap = map
                    air = pass("air$tag", 1, 1, Shaders.LIFT) { g -> bind(g, "uTex", 0, a); bind(g, "uHazeMap", 1, map); bind(g, "uAir", 2, sky); set3(g, "uLuma", Tables.LUMA_P3); set1(g, "uHaze", f(Param.Dehaze)) }
                }
            }

            /** The darkest channel near each pixel, across then down, then grown back to its edges; measured against the air's colour once [sky] is known. */
            private fun darkest(name: String, t: Tex, sky: Tex?): Tex {
                fun step(n: String, from: Tex, across: Boolean, first: Boolean, grow: Boolean) = pass(n, t.w, t.h, Shaders.DARK) { g ->
                    bind(g, "uTex", 0, from); bind(g, "uAir", 1, sky ?: t); set2(g, "uDir", if (across) 1f / t.w else 0f, if (across) 0f else 1f / t.h)
                    seti(g, "uFirst", first); seti(g, "uAirOn", sky != null); seti(g, "uGrow", grow)
                }
                val least = step(name + "y", step(name + "x", t, true, true, false), false, false, false)
                return step(name, step(name + "gx", least, true, false, true), false, false, true)
            }

            private fun blur(name: String, t: Tex, sigma: Float) = gauss(name, t, sigma)

            fun main(g: Int, body: Tex, tile: FloatArray) {
                bind(g, "uTex", 0, body); early(g); set4(g, "uTile", tile)
                bind(g, "uGuide", 1, guide ?: body); bind(g, "uHazeMap", 2, hazeMap ?: body); bind(g, "uAir", 5, air ?: body)
                set1(g, "uHigh", f(Param.Highlights)); set1(g, "uShad", f(Param.Shadows)); set1(g, "uWhite", f(Param.Whites)); set1(g, "uBlack", f(Param.Blacks))
                set1(g, "uHaze", f(Param.Dehaze)); set1(g, "uClar", f(Param.Clarity)); set1(g, "uFade", f(Param.Fade)); set1(g, "uVig", f(Param.Vignette))
                val mix = e.mixer.isNotEmpty()
                seti(g, "uCurveOn", curves.any { !it.isLine }); seti(g, "uMixOn", mix)
                bindId(g, "uCurve", 3, curveTexture(curves)); bindId(g, "uMixer", 4, mixerTexture(e))
                set1(g, "uSat", f(Param.Saturation)); set1(g, "uVib", f(Param.Vibrance)); set1(g, "uSkin", f(Param.SkinTone)); set1(g, "uBlue", f(Param.BlueTone)); set1(g, "uBal", f(Param.Balance))
                fun tint(name: String, hue: Param, amount: Param) { val (a, b) = Tables.hueDirection(e[hue]); val k = f(amount) * .10f; set2(g, name, a * k, b * k) }
                tint("uShTint", Param.ShadowTintHue, Param.ShadowTintAmount); tint("uMdTint", Param.MidTintHue, Param.MidTintAmount); tint("uHiTint", Param.HighlightTintHue, Param.HighlightTintAmount)
                set3(g, "uZoneLight", floatArrayOf(f(Param.ShadowLight), f(Param.MidLight), f(Param.HighlightLight))); set1(g, "uBlendW", Tables.blendWidth(e[Param.Blending]))
                seti(g, "uLabOn", mix || COLOUR.any { e[it] != 0 })
                val (to, from) = Tables.lms(true); mat(g, "uToLms", to); mat(g, "uFromLms", from)
                mat(g, "uToFile", toFile); set3(g, "uFileLuma", fileLuma)
                // The people's skin, and where in the source photo each of them is
                val skin = p.skin?.tones.orEmpty(); setn(g, "uSkinN", skin.size); setGeo(g, geo)
                skin.forEachIndexed { i, t ->
                    glUniform4f(glGetUniformLocation(g, "uSkinAt[$i]"), t.l, t.a, t.b, t.reachL); glUniform1f(glGetUniformLocation(g, "uSkinReach[$i]"), t.reachC)
                    glUniform4f(glGetUniformLocation(g, "uSkinZone[$i]"), t.zone[0], t.zone[1], t.zone[2], t.zone[3])
                }
            }
        }
        private fun part(x: Edit, tag: String) = Tone(e + x, listOf(e.curves, x.curves), tag)
        private val all = Tone(e, listOf(e.curves), "")
        private val subject = if (split) part(parts.subject, ".s") else null
        private val back = if (split) part(parts.background, ".b") else null

        /** What the local tools need to know, looked at once per picture. */
        fun surroundings() = (if (split) listOfNotNull(subject, back) else listOf(all)).forEach { it.surroundings() }

        /** The blurred photo is kept between pictures drawn whole while only the later tools change. */
        private val keepAs: Any? = lens?.let { listOf(p, r.geometry, w, h, r.portrait, it, cut, e[Param.Denoise]) }
        private var reuse = false
        private var portrayal: Portrayal? = null
        private val lw = (w + K - 1) / K
        private val lh = (h + K - 1) / K
        private var farF: Tex? = null
        private var nearL: Tex? = null
        private var backF: Tex? = null

        private fun lensU(g: Int, l: Lens, radius: Float) {
            set1(g, "uF", l.focus); set1(g, "uRange", l.band); set1(g, "uR", radius); set1(g, "uSlack", l.slack)
            set1(g, "uCap", if (l.cap == Float.MAX_VALUE || l.kappa <= 0f) 0f else l.cap * radius / l.kappa)   // in the same pixels as [radius]
        }

        /**
         * Portrait blur, the part drawn once per picture (engine/PortraitShaders.kt): the matte, kept per
         * photo and focus, then what lies behind the focus and what lies in front, each gathered K times smaller.
         */
        fun portrait() {
            // The subject cut out, whether it is to be blurred round or only edited
            if (split) portrayal = matte(p, cut!!.depth, cutLens, null, cut, toWork, toFile, fileLuma)
            val l = lens ?: return
            val d = cut?.depth ?: p.depth ?: return
            reuse = max(w, h) <= WHOLE && keepAs == keptKey && kept?.let { it.tex.w == w && it.tex.h == h } == true
            if (reuse) return
            val pp = matte(p, d, l, person, cut, toWork, toFile, fileLuma); portrayal = pp
            val src = small(p)
            val set = layers(lw, lh)
            // The source's pixels per sample: four samples cross each block of K output pixels
            val lod = max(0f, log2(src.w.toFloat() / p.fullW / scale * K / 4f))
            draw(set.fbo, lw, lh, PortraitShaders.DOWN, "portrait down") { g ->
                bind(g, "uSrc", 0, src); bind(g, "uDep", 1, pp.depth); matteU(g, pp, 2)
                setGeo(g, geo); mat(g, "uIn", toWork); mat(g, "uToFile", toFile); set3(g, "uFileLuma", fileLuma); set2(g, "uOut", w.toFloat(), h.toFloat())
                setn(g, "uK", K); set1(g, "uLod", lod); set1(g, "uBoost", BOOST); lensU(g, l, l.kappa)
            }
            for (t in listOf(set.far, set.near, set.dep)) { glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, t.id); glGenerateMipmap(GL_TEXTURE_2D) }
            val tw = (lw + 15) / 16; val th = (lh + 15) / 16; val grow = ceil(l.widest / K / 16f).toInt() + 1
            fun gather(far: Boolean): Tex {
                val lay = if (far) set.far else set.near; val n = if (far) "p.far" else "p.near"
                val t0 = pass("$n.t0", tw, th, PortraitShaders.TILE) { g -> bind(g, "uDep", 0, set.dep); bind(g, "uLay", 1, lay); setn(g, "uSel", if (far) 0 else 1); lensU(g, l, l.kappa / K) }
                val tiles = pass("$n.t", tw, th, PortraitShaders.GROW) { g -> bind(g, "uTex", 0, t0); setn(g, "uN", grow) }
                return pass(n, lw, lh, PortraitShaders.GATHER) { g ->
                    bind(g, "uLay", 0, lay); bind(g, "uLD", 1, set.dep); bind(g, "uTile", 2, tiles); set2(g, "uPx", 1f / lw, 1f / lh); seti(g, "uFar", far); lensU(g, l, l.kappa / K)
                }
            }
            farF = pushPull("p.farF", gather(true)); nearL = gather(false); backF = pushPull("p.backF", set.back)
        }

        /** Portrait blur at full size, per tile: the small blurs near the focus, then the layers laid back to front. */
        private fun portraitTile(body: Tex, tile: FloatArray, tw: Int, th: Int, whole: Boolean): Tex {
            val l = lens!!; val pp = portrayal!!
            val mid = pass("p.mid", tw, th, PortraitShaders.MID) { g ->
                bind(g, "uImg", 0, body); bind(g, "uDep", 1, pp.depth); bind(g, "uTri", 2, pp.tri!!.tex)
                setGeo(g, geo); mat(g, "uToFile", toFile); set3(g, "uFileLuma", fileLuma); set4(g, "uTile", tile); set2(g, "uPx", 1f / tw, 1f / th); set1(g, "uExt", K.toFloat()); set1(g, "uBoost", BOOST); lensU(g, l, l.kappa)
            }
            val set: (Int) -> Unit = { g ->
                bind(g, "uImg", 0, body); bind(g, "uDep", 1, pp.depth); bind(g, "uMid", 2, mid); bind(g, "uFarF", 3, farF!!); bind(g, "uNearL", 4, nearL!!); bind(g, "uBackF", 5, backF!!); matteU(g, pp, 6)
                setGeo(g, geo); set4(g, "uTile", tile); set2(g, "uOut", w.toFloat(), h.toFloat()); set2(g, "uLowScale", w.toFloat() / (K * lw), h.toFloat() / (K * lh))
                set1(g, "uK", K.toFloat()); set1(g, "uNoise", noise * (1 - .75f * f(Param.Denoise))); lensU(g, l, l.kappa)
            }
            if (!whole) return pass("p.out", tw, th, PortraitShaders.COMPOSE, set = set)
            val dest = own(kept, tw, th).also { kept = it }
            draw(dest.fbo, tw, th, PortraitShaders.COMPOSE, "p.out", set)
            keptKey = keepAs; keptFor = p
            return dest.tex
        }

        fun tile(part: Rect, out: Bitmap) {
            val whole = part.width() == w && part.height() == h
            // Neighbouring pixels that sharpening and noise reduction look at, cut off again afterwards
            val pad = if (whole) 0 else PAD
            val x0 = part.left - pad; val y0 = part.top - pad; val tw = part.width() + pad * 2; val th = part.height() + pad * 2
            val tile = floatArrayOf(x0.toFloat() / w, y0.toFloat() / h, tw.toFloat() / w, th.toFloat() / h)
            val px = max(1f, scale)
            // The photo as light, cleaned of noise, and blurred for portrait: everything the later tools start from
            val body = if (reuse) kept!!.tex else {
                val (src, sub, temp) = source(tile)
                // Enlarged, or straightened at about full size: the sharper filter. Shrunk: light is averaged.
                val smooth = shrink < .99f || (r.geometry.angle != 0f && shrink < 1.4f)
                val lin = pass("lin", tw, th, Shaders.GEOMETRY) { g ->
                    bind(g, "uTex", 0, src); setGeo(g, geo); mat(g, "uIn", toWork); set4(g, "uTile", tile); set4(g, "uSub", sub); seti(g, "uSmooth", smooth); set1(g, "uShrink", max(1f, shrink))
                }
                if (temp) glDeleteTextures(1, intArrayOf(src.id), 0)
                val clean = if (e[Param.Denoise] == 0) lin else {
                    val look = pass("look", tw, th, Shaders.DENOISE_LOOK) { g -> bind(g, "uTex", 0, lin); set2(g, "uPx", px / tw, px / th) }
                    pass("denoise", tw, th, Shaders.DENOISE) { g -> bind(g, "uTex", 0, lin); bind(g, "uLook", 1, look); set2(g, "uPx", px / tw, px / th); set1(g, "uAmt", f(Param.Denoise)); set1(g, "uNoise", noise) }
                }
                val pp = portrayal
                if (pp == null) clean else if (lens != null) portraitTile(clean, tile, tw, th, whole) else pass("p.cover", tw, th, PortraitShaders.COVER) { g ->
                    bind(g, "uImg", 0, clean); bind(g, "uDep", 1, pp.depth); matteU(g, pp, 2); setGeo(g, geo); set4(g, "uTile", tile); lensU(g, cutLens, 0f)
                }
            }
            val main = if (split) joined(body, tile, tw, th) else if (!styled) body else pass("main", tw, th, Shaders.MAIN) { g -> all.main(g, body, tile) }
            pass("out", tw, th, Shaders.FINISH, GL_RGBA8) { g ->
                bind(g, "uTex", 0, main); bind(g, "uOrig", 1, body); all.early(g); set4(g, "uTile", tile); set2(g, "uOut", w.toFloat(), h.toFloat())
                seti(g, "uStyled", styled || split); seti(g, "uBlend", r.intensity < 100 && (split || !e.isIdentity)); set1(g, "uMix", r.intensity / 100f); seti(g, "uZebra", zebra)
                set2(g, "uPx", px / tw, px / th)
                // A small preview shows less of the fine detail that sharpening works on, so it gets less
                set1(g, "uSharp", f(Param.Sharpen) * 4f * min(1f, scale).pow(2)); set1(g, "uNoise", noise * (1 - .75f * f(Param.Denoise)))
                mat(g, "uToFile", toFile); set3(g, "uFileLuma", fileLuma)
                // Grain is drawn in cells counted along the long edge, so it looks the same at any size
                val cells = 2300f * .35f.pow(f(Param.GrainSize)); val long = max(w, h).toFloat()
                set1(g, "uGrain", f(Param.GrainAmount) * .058f); set1(g, "uRough", f(Param.GrainRoughness)); set1(g, "uCellPx", long / cells); set2(g, "uCells", w / long * cells, h / long * cells)
            }
            read(out, part, pad)
        }

        /** The subject and the background, each taken out of [body], given its own tools, and laid together again. */
        private fun joined(body: Tex, tile: FloatArray, tw: Int, th: Int): Tex {
            val pp = portrayal!!
            fun one(t: Tone, fore: Boolean, n: String): Tex {
                val lay = pass("part$n", tw, th, PortraitShaders.SPLIT) { g ->
                    bind(g, "uImg", 0, body); bind(g, "uPF", 1, pp.fg!!.tex); bind(g, "uPB", 2, pp.bg!!.tex); setGeo(g, geo); set4(g, "uTile", tile); seti(g, "uFore", fore)
                }
                return pass("main$n", tw, th, Shaders.MAIN) { g -> t.main(g, lay, tile) }
            }
            val s = one(subject!!, true, ".s"); val b = one(back!!, false, ".b")
            return pass("join", tw, th, PortraitShaders.JOIN) { g -> bind(g, "uImg", 0, body); bind(g, "uSub", 1, s); bind(g, "uBack", 2, b) }
        }

        /** The whole photo when it fits on the GPU, otherwise just the piece this tile needs. */
        private fun source(tile: FloatArray): Triple<Tex, FloatArray, Boolean> {
            val b = p.bitmap
            if (max(b.width, b.height) <= min(maxTexture, WHOLE_SOURCE)) return Triple(upload(p), floatArrayOf(0f, 0f, 1f, 1f), false)
            var x0 = 1f; var y0 = 1f; var x1 = 0f; var y1 = 0f
            for (u in 0..1) for (v in 0..1) {
                val ox = tile[0] + u * tile[2]; val oy = tile[1] + v * tile[3]
                val sx = geo[0] * ox + geo[3] * oy + geo[6]; val sy = geo[1] * ox + geo[4] * oy + geo[7]
                x0 = min(x0, sx); x1 = max(x1, sx); y0 = min(y0, sy); y1 = max(y1, sy)
            }
            val l = floor(x0 * b.width - 3).toInt().coerceIn(0, b.width - 1); val t = floor(y0 * b.height - 3).toInt().coerceIn(0, b.height - 1)
            val rr = ceil(x1 * b.width + 3).toInt().coerceIn(l + 1, b.width); val bb = ceil(y1 * b.height + 3).toInt().coerceIn(t + 1, b.height)
            val piece = Bitmap.createBitmap(b, l, t, rr - l, bb - t)
            val tex = texture(piece, mips = shrink >= 1.9f)
            if (piece !== b) piece.recycle()
            return Triple(tex, floatArrayOf(l.toFloat() / b.width, t.toFloat() / b.height, (rr - l).toFloat() / b.width, (bb - t).toFloat() / b.height), true)
        }
    }

    // ---------------------------------------------------------------- portrait blur, once per photo

    /** The blurred layers are this many times smaller than the output. */
    private const val K = 4
    /** How much light a small clipped spot gets back before it is blurred (the lab: within 7 % of the true light). */
    private const val BOOST = 8f
    /** The matte is made on the upright photo at most this long. */
    private const val MATTE = 1536
    private val WHOLE_UV = floatArrayOf(0f, 0f, 1f, 1f)
    /** Cutting a subject out only to edit it takes the same cut as blurring round it does, so one is kept for both. */
    private val PART = Lens.cut(Portrait.START, Portrait.DEPTH, 1f)

    /** What portrait blur keeps for a photo: its depth on the GPU, and the matte for one focus. */
    private class Portrayal(var depth: Tex, var map: DepthMap) {
        var key: Any? = null
        var tri: Slot? = null
        var fg: Slot? = null
        var bg: Slot? = null
        var keep: Tex? = null
        var spread = 1f
        /** A person's own edge from the model, and how far to believe it (edit/Edge.kt); one empty cell for anything else. */
        var net: Tex? = null
        /** The finished cut, 0–255, [keep]'s size, and the subject it is of: what the blur leaves sharp. */
        var cover: ByteArray? = null
        var of: Outline? = null
    }
    private val portrayals = LinkedHashMap<Picture, Portrayal>(4, .75f, true)

    private fun free(pp: Portrayal) {
        glDeleteTextures(1, intArrayOf(pp.depth.id), 0); pp.keep?.let { glDeleteTextures(1, intArrayOf(it.id), 0) }; pp.net?.let { glDeleteTextures(1, intArrayOf(it.id), 0) }
        listOfNotNull(pp.tri, pp.fg, pp.bg).forEach { free(it) }
    }

    /** The far, near and behind-the-near layers, drawn in one go, with the two depths; kept for the next picture of the same size. */
    private class Layers(val w: Int, val h: Int, val far: Tex, val near: Tex, val back: Tex, val dep: Tex, val fbo: Int)
    private var layerSet: Layers? = null

    private fun layers(w: Int, h: Int): Layers {
        layerSet?.let { if (it.w == w && it.h == h) return it; freeLayers() }
        val all = floor(log2(max(w, h).toFloat())).toInt() + 1
        fun tex(levels: Int): Tex {
            val a = IntArray(1); glGenTextures(1, a, 0); glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, a[0])
            glTexStorage2D(GL_TEXTURE_2D, levels, GL_RGBA16F, w, h); params(if (levels > 1) GL_LINEAR_MIPMAP_LINEAR else GL_LINEAR)
            return Tex(a[0], w, h)
        }
        val far = tex(all); val near = tex(all); val back = tex(1); val dep = tex(all)
        val f = IntArray(1); glGenFramebuffers(1, f, 0); glBindFramebuffer(GL_FRAMEBUFFER, f[0])
        listOf(far, near, back, dep).forEachIndexed { i, t -> glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0 + i, GL_TEXTURE_2D, t.id, 0) }
        glDrawBuffers(4, intArrayOf(GL_COLOR_ATTACHMENT0, GL_COLOR_ATTACHMENT1, GL_COLOR_ATTACHMENT2, GL_COLOR_ATTACHMENT3), 0)
        check(glCheckFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE) { "No room on the GPU for the portrait layers at $w × $h" }
        return Layers(w, h, far, near, back, dep, f[0]).also { layerSet = it }
    }

    private fun freeLayers() {
        val l = layerSet ?: return; layerSet = null
        glDeleteFramebuffers(1, intArrayOf(l.fbo), 0); glDeleteTextures(4, intArrayOf(l.far.id, l.near.id, l.back.id, l.dep.id), 0)
    }

    /** The last picture's blurred photo, drawn whole, and what it was drawn from. */
    private var kept: Slot? = null
    private var keptKey: Any? = null
    private var keptFor: Picture? = null

    private fun depthTexture(d: DepthMap): Tex {
        val a = IntArray(1); glGenTextures(1, a, 0); glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, a[0])
        val b = ByteBuffer.allocateDirect(d.w * d.h * 4).order(ByteOrder.nativeOrder()); b.put(d.rgba()); b.position(0)
        glPixelStorei(GL_UNPACK_ALIGNMENT, 4)
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, d.w, d.h, 0, GL_RGBA, GL_UNSIGNED_BYTE, b); params(GL_LINEAR)
        return Tex(a[0], d.w, d.h)
    }

    private fun netTexture(e: Edge?): Tex {
        val w = e?.w ?: 1; val h = e?.h ?: 1; val a = IntArray(1); glGenTextures(1, a, 0); glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, a[0])
        val px = ByteArray(w * h * 4); if (e != null) for (i in 0 until w * h) { px[i * 4] = e.alpha[i]; px[i * 4 + 1] = e.trust[i]; px[i * 4 + 2] = e.lines[i] }
        val b = ByteBuffer.allocateDirect(px.size).order(ByteOrder.nativeOrder()); b.put(px); b.position(0)
        glPixelStorei(GL_UNPACK_ALIGNMENT, 4); glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, w, h, 0, GL_RGBA, GL_UNSIGNED_BYTE, b); params(GL_LINEAR)
        return Tex(a[0], w, h)
    }

    /**
     * What portrait blur leaves sharp in [p] when its subject is [o], exactly as it was last cut: everything else as black
     * cover, to darken it for a moment. A pixel half covered goes dark too, or a bright sky would leave a pale line round
     * a dark sleeve. Cut now if no picture has needed it yet. Null when [pick] means another subject by now.
     */
    suspend fun veil(p: Picture, pick: Pick, o: Outline): Bitmap? = withContext(gl) {
        val pp = portrayals[p]?.takeIf { it.of === o } ?: run {
            val c = p.cut(pick, blur = false)?.takeIf { it.outline === o } ?: return@withContext null
            start(); drawn++
            matte(p, c.depth, PART, null, c, if (p.isP3) Tables.IDENTITY else Tables.SRGB_P3, if (p.isP3) Tables.IDENTITY else Tables.P3_SRGB, if (p.isP3) Tables.LUMA_P3 else Tables.LUMA_SRGB)
        }
        val c = pp.cover ?: return@withContext null; val k = pp.keep ?: return@withContext null
        Bitmap.createBitmap(IntArray(c.size) { val v = (((c[it].toInt() and 255) / 255f - .5f) / .5f).coerceIn(0f, 1f); ((1 - v * v * (3 - 2 * v)) * 255).toInt() shl 24 }, k.w, k.h, Bitmap.Config.ARGB_8888)
    }

    /** The matte's textures, for any portrait shader that includes it, from texture unit [unit] on. */
    private fun matteU(g: Int, pp: Portrayal, unit: Int, fg: Tex = pp.fg!!.tex, bg: Tex = pp.bg!!.tex, keepOn: Boolean = true) {
        bind(g, "uPF", unit, fg); bind(g, "uPB", unit + 1, bg); bind(g, "uTri", unit + 2, pp.tri!!.tex)
        bindId(g, "uKeep", unit + 3, if (keepOn) pp.keep!!.id else pp.tri!!.tex.id)
        bind(g, "uNet", unit + 4, pp.net!!); set1(g, "uSpread", pp.spread); seti(g, "uKeepOn", keepOn)
    }

    /** A texture of its own, kept by whoever asked for it, at [w] × [h] (a size it already has is reused). */
    private fun own(old: Slot?, w: Int, h: Int): Slot = old?.takeIf { it.tex.w == w && it.tex.h == h } ?: run { old?.let { free(it) }; target(w, h, GL_RGBA16F) }

    /**
     * The matte for [p] focused as [l] says (PortraitShaders, MATTE): which pixels are the subject, softly in the hair,
     * with the subject's and the background's colours around each. Made again only when the focus moves.
     */
    private fun matte(p: Picture, d: DepthMap, l: Lens, person: Pair<Subject, Spot>?, cut: Cut?, toWork: FloatArray, toFile: FloatArray, fileLuma: FloatArray): Portrayal {
        val pp = portrayals[p] ?: run {
            while (portrayals.size >= 3) portrayals.remove(portrayals.keys.first())?.let { free(it) }
            Portrayal(depthTexture(d), d).also { portrayals[p] = it }
        }
        // Another subject has another depth map round it
        if (pp.map !== d) { glDeleteTextures(1, intArrayOf(pp.depth.id), 0); pp.depth = depthTexture(d); pp.map = d; pp.key = null }
        val key = listOf(l.focus, l.band, l.subject, l.spread, person?.first, person?.second, cut)
        if (pp.key == key && pp.keep != null) return pp
        pp.net?.let { glDeleteTextures(1, intArrayOf(it.id), 0) }; pp.net = netTexture(cut?.outline?.edge)
        val src = small(p)
        val k = min(1f, MATTE.toFloat() / max(src.w, src.h)); val mw = max(1, Math.round(src.w * k)); val mh = max(1, Math.round(src.h * k))
        val tw = (mw + 1) / 2; val th = (mh + 1) / 2
        fun lensU(g: Int) { set1(g, "uF", l.focus); set1(g, "uRange", l.band) }
        val lin = pass("m.lin", mw, mh, Shaders.GEOMETRY) { g ->
            bind(g, "uTex", 0, src); setGeo(g, Tables.IDENTITY); mat(g, "uIn", toWork); set4(g, "uTile", WHOLE_UV); set4(g, "uSub", WHOLE_UV); seti(g, "uSmooth", false); set1(g, "uShrink", max(1f, src.w.toFloat() / mw))
        }
        // The subject's outline is the band; without one, the tapped person, a little inside theirs, joins it (PortraitShaders, BAND)
        val shape = cut?.outline?.let { Triple(it.w, it.h, it.core()) } ?: person?.let { (s, at) -> s.core(at)?.let { Triple(s.w, s.h, it) } }
        val piece = shape?.let { (sw, sh, m) ->
            val a = IntArray(1); glGenTextures(1, a, 0); glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, a[0])
            val b = ByteBuffer.allocateDirect(m.size).order(ByteOrder.nativeOrder()); b.put(m); b.position(0)
            glPixelStorei(GL_UNPACK_ALIGNMENT, 1); glTexImage2D(GL_TEXTURE_2D, 0, GL_R8, sw, sh, 0, GL_RED, GL_UNSIGNED_BYTE, b); params(GL_LINEAR); glPixelStorei(GL_UNPACK_ALIGNMENT, 4)
            a[0]
        }
        val band = pass("m.band", tw, th, PortraitShaders.BAND) { g ->
            bind(g, "uLin", 0, lin); bind(g, "uDep", 1, pp.depth); bindId(g, "uPiece", 2, piece ?: pp.depth.id); seti(g, "uHasPiece", piece != null); seti(g, "uOnlyPiece", cut != null)
            set1(g, "uBandW", l.subject); mat(g, "uToFile", toFile); set3(g, "uFileLuma", fileLuma); lensU(g)
        }
        piece?.let { glDeleteTextures(1, intArrayOf(it), 0) }
        // Sure subject: a little inside the band. Sure background: further from it than hair reaches. Shares of the matte's size.
        val long = max(tw, th); val inner = max(1, Math.round(long * .004f)); val reach = max(4, Math.round(long * .031f))
        fun minmax(name: String, from: Tex, n: Int, most: Boolean): Tex {
            val x = pass("$name.x", tw, th, PortraitShaders.MINMAX) { g -> bind(g, "uTex", 0, from); set2(g, "uDir", 1f / tw, 0f); setn(g, "uN", n); seti(g, "uMax", most) }
            return pass(name, tw, th, PortraitShaders.MINMAX) { g -> bind(g, "uTex", 0, x); set2(g, "uDir", 0f, 1f / th); setn(g, "uN", n); seti(g, "uMax", most) }
        }
        val ero = minmax("m.ero", band, inner, false); val dil = minmax("m.dil", band, reach, true); val soft = gauss("m.soft", band, long * .0045f)
        val tri = own(pp.tri, tw, th).also { pp.tri = it }
        into(tri, PortraitShaders.TRI) { g -> bind(g, "uEro", 0, ero); bind(g, "uDil", 1, dil); bind(g, "uSoft", 2, soft) }
        fun seed(fore: Boolean) = pass(if (fore) "m.seedF" else "m.seedB", tw, th, PortraitShaders.SEED) { g -> bind(g, "uLin", 0, lin); bind(g, "uTri", 1, tri.tex); seti(g, "uFore", fore) }
        val first = pushPull("m.first", seed(true)); val back = pushPull("m.back", seed(false))
        pp.spread = l.spread
        // The subject's colour learnt again from the strands the first guess is sure of: hair is not the face's colour
        val again = pass("m.again", tw, th, PortraitShaders.REFINE) { g -> bind(g, "uLin", 0, lin); bind(g, "uDep", 1, pp.depth); matteU(g, pp, 2, fg = first, bg = back, keepOn = false); lensU(g) }
        val learnt = pushPull("m.learnt", again)
        // Near the edge, the pair of colours that best explains each pixel, looked for along rays (PortraitShaders, PAIRS)
        fun pairs(slot: Slot?, subject: Boolean) = own(slot, tw, th).also { into(it, PortraitShaders.PAIRS) { g ->
            bind(g, "uLin", 0, lin); bind(g, "uTri", 1, tri.tex); bind(g, "uPF", 2, learnt); bind(g, "uPB", 3, back); seti(g, "uFore", subject) } }
        pp.fg = pairs(pp.fg, true); pp.bg = pairs(pp.bg, false)
        // The matte as it stands, read back: only what hangs together with the subject is kept (edit/Portrait.kt, Connect)
        pass("m.alpha", mw, mh, PortraitShaders.ALPHA, GL_RGBA8) { g -> bind(g, "uLin", 0, lin); bind(g, "uDep", 1, pp.depth); matteU(g, pp, 2, keepOn = false); lensU(g) }
        val n = mw * mh * 4
        if (pixels.capacity() < n) pixels = ByteBuffer.allocateDirect(n).order(ByteOrder.nativeOrder())
        pixels.clear(); pixels.limit(n)
        glReadPixels(0, 0, mw, mh, GL_RGBA, GL_UNSIGNED_BYTE, pixels)
        check(glGetError() == GL_NO_ERROR) { "Couldn't read the matte" }
        val alpha = ByteArray(mw * mh); val sure = ByteArray(mw * mh); val depthSays = ByteArray(mw * mh)
        for (i in 0 until mw * mh) { alpha[i] = pixels.get(i * 4); sure[i] = pixels.get(i * 4 + 1); depthSays[i] = pixels.get(i * 4 + 2) }
        val keep = Connect.keep(alpha, sure, mw, mh, depth = depthSays)
        pp.cover = ByteArray(mw * mh) { ((alpha[it].toInt() and 255) * (keep[it].toInt() and 255) / 255).toByte() }; pp.of = cut?.outline
        val id = pp.keep?.takeIf { it.w == mw && it.h == mh }?.id ?: run { pp.keep?.let { glDeleteTextures(1, intArrayOf(it.id), 0) }; val a = IntArray(1); glGenTextures(1, a, 0); a[0] }
        glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, id)
        val b = ByteBuffer.allocateDirect(keep.size).order(ByteOrder.nativeOrder()); b.put(keep); b.position(0)
        glPixelStorei(GL_UNPACK_ALIGNMENT, 1)
        glTexImage2D(GL_TEXTURE_2D, 0, GL_R8, mw, mh, 0, GL_RED, GL_UNSIGNED_BYTE, b); params(GL_LINEAR)
        glPixelStorei(GL_UNPACK_ALIGNMENT, 4)
        check(glGetError() == GL_NO_ERROR) { "Couldn't keep the matte" }
        pp.keep = Tex(id, mw, mh); pp.key = key
        return pp
    }

    /** Fills the gaps in [src] (where its alpha is low) from ever smaller copies of itself; into [into] when given. */
    private fun pushPull(name: String, src: Tex, dest: Slot? = null): Tex {
        val levels = ArrayList<Tex>(); var prev = src
        while (max(prev.w, prev.h) > 8) { val from = prev; prev = pass("$name.h${levels.size}", (from.w + 1) / 2, (from.h + 1) / 2, PortraitShaders.HALF) { g -> bind(g, "uTex", 0, from) }; levels += prev }
        var coarse = prev
        for (j in levels.size - 2 downTo 0) { val fine = levels[j]; val c = coarse; coarse = pass("$name.f$j", fine.w, fine.h, PortraitShaders.FILL) { g -> bind(g, "uTex", 0, fine); bind(g, "uCoarse", 1, c) } }
        val c = coarse
        val set: (Int) -> Unit = { g -> bind(g, "uTex", 0, src); bind(g, "uCoarse", 1, c) }
        if (dest == null) return pass(name, src.w, src.h, PortraitShaders.FILL, set = set)
        into(dest, PortraitShaders.FILL, set); return dest.tex
    }

    /** A Gaussian blur, [sigma] in pixels, across then down. */
    private fun gauss(name: String, t: Tex, sigma: Float): Tex {
        val x = pass(name + "x", t.w, t.h, Shaders.BLUR) { g -> bind(g, "uTex", 0, t); set2(g, "uDir", sigma / t.w, 0f) }
        return pass(name, t.w, t.h, Shaders.BLUR) { g -> bind(g, "uTex", 0, x); set2(g, "uDir", 0f, sigma / t.h) }
    }

    // ---------------------------------------------------------------- plumbing

    private const val WHOLE = 2600          // outputs up to this size are drawn in one go
    private const val TILE = 2048
    private const val WHOLE_SOURCE = 4096
    private const val PAD = 16
    private const val PROXY = 512
    private val OUTSIDE = setOf(Param.GrainAmount, Param.GrainSize, Param.GrainRoughness, Param.Sharpen, Param.Denoise)
    private val LOCAL = listOf(Param.Highlights, Param.Shadows, Param.Dehaze, Param.Clarity)
    private val COLOUR = listOf(Param.Saturation, Param.Vibrance, Param.SkinTone, Param.BlueTone, Param.ShadowTintAmount, Param.MidTintAmount, Param.HighlightTintAmount, Param.ShadowLight, Param.MidLight, Param.HighlightLight)

    private fun start() {
        if (ready) return
        val d = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        check(EGL14.eglInitialize(d, IntArray(1), 0, IntArray(1), 0)) { "EGL won't start" }
        val cfg = arrayOfNulls<EGLConfig>(1)
        EGL14.eglChooseConfig(
            d, intArrayOf(EGL14.EGL_RENDERABLE_TYPE, 0x40, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT, EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8, EGL14.EGL_NONE),
            0, cfg, 0, 1, IntArray(1), 0,
        )
        val ctx = EGL14.eglCreateContext(d, cfg[0], EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0)
        val s = EGL14.eglCreatePbufferSurface(d, cfg[0], intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
        check(EGL14.eglMakeCurrent(d, s, s, ctx)) { "No OpenGL ES 3" }
        val v = IntArray(1); glGetIntegerv(GL_MAX_TEXTURE_SIZE, v, 0); maxTexture = v[0]
        glDisable(GL_DITHER); glDisable(GL_BLEND); glDisable(GL_DEPTH_TEST); glPixelStorei(GL_PACK_ALIGNMENT, 4)
        glGenVertexArrays(1, v, 0); glBindVertexArray(v[0])
        ready = true
    }

    private fun program(fragment: String): Int = programs.getOrPut(fragment) {
        val p = glCreateProgram()
        for ((type, code) in listOf(GL_VERTEX_SHADER to Shaders.VERTEX, GL_FRAGMENT_SHADER to fragment)) {
            val s = glCreateShader(type); glShaderSource(s, code); glCompileShader(s)
            val ok = IntArray(1); glGetShaderiv(s, GL_COMPILE_STATUS, ok, 0)
            check(ok[0] != 0) { "Shader: " + glGetShaderInfoLog(s) }
            glAttachShader(p, s)
        }
        glLinkProgram(p)
        val ok = IntArray(1); glGetProgramiv(p, GL_LINK_STATUS, ok, 0); check(ok[0] != 0) { "Link: " + glGetProgramInfoLog(p) }
        p
    }

    private inline fun pass(name: String, w: Int, h: Int, fragment: String, format: Int = GL_RGBA16F, set: (Int) -> Unit): Tex {
        val key = "$name/$w/$h"
        val t = targets.remove(key) ?: target(w, h, format).also { targetBytes += it.bytes }
        t.used = drawn; targets[key] = t
        // Dragging a crop asks for many sizes; past the budget the ones unused longest go, never one this picture still needs
        if (targetBytes > TARGET_BYTES) trimTargets()
        draw(t.fbo, w, h, fragment, name, set)
        return t.tex
    }

    private inline fun into(t: Slot, fragment: String, set: (Int) -> Unit) = draw(t.fbo, t.tex.w, t.tex.h, fragment, "into", set)

    private inline fun draw(fbo: Int, w: Int, h: Int, fragment: String, name: String, set: (Int) -> Unit) {
        val g = program(fragment); glUseProgram(g); set(g)
        glBindFramebuffer(GL_FRAMEBUFFER, fbo); glViewport(0, 0, w, h)
        glDrawArrays(GL_TRIANGLES, 0, 3)
        val err = glGetError(); check(err == GL_NO_ERROR) { "GL error $err in $name" }
    }

    private fun target(w: Int, h: Int, format: Int): Slot {
        val t = IntArray(1); glGenTextures(1, t, 0); glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, t[0]); glTexStorage2D(GL_TEXTURE_2D, 1, format, w, h); params(GL_LINEAR)
        val f = IntArray(1); glGenFramebuffers(1, f, 0); glBindFramebuffer(GL_FRAMEBUFFER, f[0])
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, t[0], 0)
        check(glCheckFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE) { "No room on the GPU for $w × $h" }
        return Slot(Tex(t[0], w, h), f[0], w.toLong() * h * (if (format == GL_RGBA8) 4 else 8))
    }

    /** What the textures drawn into may take before the oldest are let go: about four editor pictures' worth of passes. */
    private const val TARGET_BYTES = 640_000_000L

    private fun free(t: Slot) { glDeleteFramebuffers(1, intArrayOf(t.fbo), 0); glDeleteTextures(1, intArrayOf(t.tex.id), 0) }
    private fun clearTargets() { targets.values.forEach { free(it) }; targets.clear(); targetBytes = 0 }
    private fun trimTargets() {
        val it = targets.entries.iterator()
        while (targetBytes > TARGET_BYTES * 3 / 4 && it.hasNext()) {
            val (_, t) = it.next()
            if (t.used == drawn) continue
            free(t); targetBytes -= t.bytes; it.remove()
        }
    }

    private fun params(minFilter: Int, wrapS: Int = GL_CLAMP_TO_EDGE) {
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, minFilter); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, wrapS); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
    }

    private fun texture(b: Bitmap, mips: Boolean): Tex {
        val t = IntArray(1); glGenTextures(1, t, 0); glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, t[0])
        // Stored as sRGB, so the GPU hands the shaders light, and averages light when it filters and makes the smaller copies
        try { GLUtils.texImage2D(GL_TEXTURE_2D, 0, GL_SRGB8_ALPHA8, b, GL_UNSIGNED_BYTE, 0) } catch (_: IllegalArgumentException) {
            val buf = ByteBuffer.allocateDirect(b.byteCount).order(ByteOrder.nativeOrder()); b.copyPixelsToBuffer(buf); buf.position(0)
            glTexImage2D(GL_TEXTURE_2D, 0, GL_SRGB8_ALPHA8, b.width, b.height, 0, GL_RGBA, GL_UNSIGNED_BYTE, buf)
        }
        if (mips) glGenerateMipmap(GL_TEXTURE_2D)
        params(if (mips) GL_LINEAR_MIPMAP_LINEAR else GL_LINEAR)
        val err = glGetError(); check(err == GL_NO_ERROR) { "GL error $err loading ${b.width} × ${b.height}" }
        return Tex(t[0], b.width, b.height)
    }

    private fun upload(p: Picture): Tex {
        sources[p]?.let { return it }
        val t = texture(p.bitmap, mips = true)
        sources[p] = t
        // About 60 MP of photos stay loaded; the ones not touched for longest go first.
        var total = sources.values.sumOf { it.w.toLong() * it.h }
        val it = sources.entries.iterator()
        while (total > 60_000_000 && it.hasNext()) {
            val (k, v) = it.next()
            if (k !== p) { total -= v.w.toLong() * v.h; glDeleteTextures(1, intArrayOf(v.id), 0); it.remove() }
        }
        return t
    }

    private val smalls = LinkedHashMap<Picture, Picture>()

    /** A copy small enough to keep on the GPU while a huge photo is drawn in tiles. */
    private fun small(p: Picture): Tex {
        val long = max(p.bitmap.width, p.bitmap.height)
        if (long <= min(maxTexture, WHOLE_SOURCE)) return upload(p)
        val s = smalls.getOrPut(p) {
            if (smalls.size > 1) smalls.remove(smalls.keys.first())
            val k = 2048f / long
            Picture(Bitmap.createScaledBitmap(p.bitmap, Math.round(p.bitmap.width * k), Math.round(p.bitmap.height * k), true), p.fullW, p.fullH)
        }
        return upload(s)
    }

    private fun lut(id: Int, data: FloatArray, wrap: Int): Int {
        var t = id
        if (t == 0) { val a = IntArray(1); glGenTextures(1, a, 0); t = a[0] }
        // Loaded while the main pass is being set up, so it must stay off the slots that pass uses: 0 holds the photo
        glActiveTexture(GL_TEXTURE0 + 7); glBindTexture(GL_TEXTURE_2D, t)
        val b = ByteBuffer.allocateDirect(data.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        b.put(data); b.position(0)
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA16F, data.size / 4, 1, 0, GL_RGBA, GL_FLOAT, b); params(GL_LINEAR, wrap)
        return t
    }
    private fun curveTexture(c: List<Curves>): Int { if (curveFor != c) { curveTex = lut(curveTex, Tables.curveLut(c), GL_CLAMP_TO_EDGE); curveFor = c }; return curveTex }
    private fun mixerTexture(e: Edit): Int { if (mixerFor != e.mixer) { mixerTex = lut(mixerTex, Tables.mixerLut(e), GL_REPEAT); mixerFor = e.mixer }; return mixerTex }

    private fun bind(g: Int, name: String, unit: Int, t: Tex) = bindId(g, name, unit, t.id)
    private fun bindId(g: Int, name: String, unit: Int, id: Int) { glActiveTexture(GL_TEXTURE0 + unit); glBindTexture(GL_TEXTURE_2D, id); glUniform1i(glGetUniformLocation(g, name), unit) }
    private fun set1(g: Int, n: String, v: Float) = glUniform1f(glGetUniformLocation(g, n), v)
    private fun set2(g: Int, n: String, x: Float, y: Float) = glUniform2f(glGetUniformLocation(g, n), x, y)
    private fun set3(g: Int, n: String, v: FloatArray) = glUniform3f(glGetUniformLocation(g, n), v[0], v[1], v[2])
    private fun set4(g: Int, n: String, v: FloatArray) = glUniform4f(glGetUniformLocation(g, n), v[0], v[1], v[2], v[3])
    private fun seti(g: Int, n: String, v: Boolean) = glUniform1i(glGetUniformLocation(g, n), if (v) 1 else 0)
    private fun setn(g: Int, n: String, v: Int) = glUniform1i(glGetUniformLocation(g, n), v)
    /** A row-major 3 × 3. */
    private fun mat(g: Int, n: String, m: FloatArray) = glUniformMatrix3fv(glGetUniformLocation(g, n), 1, true, m, 0)
    private fun setGeo(g: Int, m: FloatArray) = glUniformMatrix3fv(glGetUniformLocation(g, "uGeo"), 1, false, m, 0)

    /** Copies the drawn tile, without its border, into place. */
    private fun read(out: Bitmap, part: Rect, pad: Int) {
        val w = part.width(); val h = part.height(); val n = w * h * 4
        if (pixels.capacity() < n) pixels = ByteBuffer.allocateDirect(n).order(ByteOrder.nativeOrder())
        pixels.clear(); pixels.limit(n)
        glReadPixels(pad, pad, w, h, GL_RGBA, GL_UNSIGNED_BYTE, pixels)
        check(glGetError() == GL_NO_ERROR) { "Couldn't read the result" }
        pixels.position(0)
        if (w == out.width && h == out.height) { out.copyPixelsFromBuffer(pixels); return }
        val t = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888, true, out.colorSpace!!)
        t.copyPixelsFromBuffer(pixels)
        Canvas(out).drawBitmap(t, part.left.toFloat(), part.top.toFloat(), Paint().apply { blendMode = BlendMode.SRC })
        t.recycle()
    }
}
