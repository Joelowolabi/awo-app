package app.awo.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import app.awo.R
import app.awo.ui.theme.Awo
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * The glass folders of the look stack and the empty states. Both are the same folder: a frosted back,
 * papers, and a front with a tab, drawn flat at 170 × 210 and then projected with the perspective
 * matrices taken from the design system's own page. The empty states draw it facing front ([frontFolder]).
 */
internal const val FOLDER_W = 170f
internal const val FOLDER_H = 210f
/** Facing front the folder is wider: 170 suits the angled look stack, but head-on it reads as squeezed. */
private const val FRONT_W = 236f

internal enum class Glass { Left, Active, Right, Real, Ghost, Error }

internal class FolderPaint(
    val glass: Glass, val frontH: Float, val label: String, val count: String, val icon: Drawable?, val labelSize: Float, val iconSize: Float,
    val iconBottom: Float, val papers: Papers, val backShift: Pair<Float, Float> = 0f to 0f, val brightness: Float = 1f, val alpha: Float = 1f,
    val photos: List<Bitmap> = emptyList(), val flat: Boolean = false,
)

internal enum class Papers { None, LinesLeft, LinesRight, Blank, Dash, Pair, Photos }

private fun a(alpha: Float, l: Int = 255) = android.graphics.Color.argb((alpha * 255).toInt().coerceIn(0, 255), l, l, l)

private fun css(deg: Float, w: Float, h: Float, stops: List<Pair<Float, Int>>): Shader {
    val r = Math.toRadians(deg.toDouble()); val dx = sin(r).toFloat(); val dy = -cos(r).toFloat()
    val half = (abs(w * dx) + abs(h * dy)) / 2
    return LinearGradient(w / 2 - dx * half, h / 2 - dy * half, w / 2 + dx * half, h / 2 + dy * half,
        stops.map { it.second }.toIntArray(), stops.map { it.first }.toFloatArray(), Shader.TileMode.CLAMP)
}

private fun ell(cx: Float, cy: Float, rx: Float, ry: Float, vararg stops: Pair<Float, Int>): Shader =
    RadialGradient(0f, 0f, 1f, stops.map { it.second }.toIntArray(), stops.map { it.first }.toFloatArray(), Shader.TileMode.CLAMP)
        .apply { setLocalMatrix(Matrix().apply { setScale(rx, ry); postTranslate(cx, cy) }) }

/** The front's outline: rounded, with the tab step along the top. */
internal fun frontPath(h: Float, w: Float = FOLDER_W) = Path().apply {
    moveTo(0f, 20f); quadTo(0f, 0f, 20f, 0f); lineTo(60f, 0f); quadTo(67f, 0f, 71f, 3f); lineTo(74f, 5f); quadTo(78f, 7f, 86f, 7f)
    lineTo(w - 20, 7f); quadTo(w, 7f, w, 27f); lineTo(w, h - 20); quadTo(w, h, w - 20, h); lineTo(20f, h); quadTo(0f, h, 0f, h - 20); close()
}

/** Draws one folder. [m] is a row-major 3×3 projection in dp; the canvas is already scaled to dp. */
internal fun Canvas.folder(m: FloatArray, f: FolderPaint, type: Typeface, scratch: FolderScratch) {
    val p = scratch.p
    val layered = f.brightness != 1f || f.alpha != 1f
    if (layered) {
        val lp = Paint()
        if (f.brightness != 1f) lp.colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setScale(f.brightness, f.brightness, f.brightness, 1f) })
        lp.alpha = (f.alpha * 255).toInt()
        saveLayer(null, lp)
    }
    save()
    concat(Matrix().apply { setValues(m) })

    // ---- back
    save(); translate(f.backShift.first, f.backShift.second)
    val back = RectF(0f, 0f, FOLDER_W, FOLDER_H)
    fun fill(s: Shader) { p.reset(); p.isAntiAlias = true; p.shader = s; drawRoundRect(back, 20f, 20f, p) }
    when (f.glass) {
        Glass.Left -> fill(css(176f, FOLDER_W, FOLDER_H, listOf(0f to a(.26f, 220), .4f to a(.17f, 170), .78f to a(.12f, 100), 1f to a(.24f, 150))))
        Glass.Right -> {
            fill(css(176f, FOLDER_W, FOLDER_H, listOf(0f to a(.20f, 200), .45f to a(.12f, 150), 1f to a(.12f, 110))))
            fill(ell(FOLDER_W, 0f, 153f, 147f, 0f to a(.55f, 0), .72f to a(0f, 0), 1f to a(0f, 0)))
        }
        Glass.Active -> {
            fill(css(176f, FOLDER_W, FOLDER_H, listOf(0f to a(.82f, 244), .55f to a(.74f, 203), 1f to a(.80f, 106))))
            fill(ell(FOLDER_W, 0f, 178f, 157f, 0f to a(.95f, 0), .5f to a(.40f, 0), .8f to a(0f, 0), 1f to a(0f, 0)))
        }
        Glass.Real, Glass.Error -> fill(css(176f, FOLDER_W, FOLDER_H, listOf(0f to a(.42f, 240), .4f to a(.26f, 200), .78f to a(.16f, 140), 1f to a(.30f, 180))))
        Glass.Ghost -> fill(css(176f, FOLDER_W, FOLDER_H, listOf(0f to a(.08f), .5f to a(.02f), 1f to a(.05f))))
    }
    when (f.glass) {
        Glass.Left -> fill(css(96f, FOLDER_W, FOLDER_H, listOf(.18f to a(0f), .34f to a(.46f), .50f to a(.08f), .60f to a(0f))))
        Glass.Active -> fill(css(96f, FOLDER_W, FOLDER_H, listOf(.20f to a(0f), .36f to a(.16f), .52f to a(0f))))
        Glass.Ghost -> fill(css(96f, FOLDER_W, FOLDER_H, listOf(.20f to a(0f), .34f to a(.08f), .48f to a(0f))))
        else -> fill(css(96f, FOLDER_W, FOLDER_H, listOf(.18f to a(0f), .32f to a(.3f), .46f to a(0f), .76f to a(0f), .88f to a(.5f), .96f to a(.1f), 1f to a(.1f))))
    }
    // light from inside
    if (f.glass == Glass.Real || f.glass == Glass.Error) {
        val c = if (f.glass == Glass.Error) 0xFF5A4F else 0xFFFFFF
        fun t(al: Float) = ((al * 255).toInt() shl 24) or c
        p.reset(); p.isAntiAlias = true
        val hi = if (f.glass == Glass.Error) .95f else .7f; val mid = if (f.glass == Glass.Error) .3f else .18f
        p.shader = ell(FOLDER_W / 2, 88f, 86f, 50f, 0f to t(hi), .55f to t(mid), 1f to t(0f))
        drawOval(RectF(-2f, 36f, 172f, 140f), p)
    }
    // edges: bright on the lit side
    p.reset(); p.isAntiAlias = true; p.style = Paint.Style.STROKE
    val (w, ea, eb) = when (f.glass) { Glass.Left -> Triple(2f, .85f, .30f); Glass.Active -> Triple(2f, .7f, .35f); Glass.Ghost -> Triple(2f, .38f, .10f); else -> Triple(2.5f, .9f, .45f) }
    p.strokeWidth = w
    p.shader = LinearGradient(0f, 0f, 120f, 170f, intArrayOf(a(ea), a(eb), a(if (f.glass == Glass.Ghost) .10f else .5f)), floatArrayOf(0f, .6f, 1f), Shader.TileMode.CLAMP)
    drawRoundRect(RectF(w / 2, w / 2, FOLDER_W - w / 2, FOLDER_H - w / 2), 19f, 19f, p)

    papers(f, p)
    restore()

    // ---- front
    val top = FOLDER_H - f.frontH
    save(); translate(0f, top)
    val fp = scratch.path(f.frontH); val h = f.frontH
    fun front(s: Shader) { p.reset(); p.isAntiAlias = true; p.shader = s; drawPath(fp, p) }
    when (f.glass) {
        Glass.Left -> {
            front(css(180f, FOLDER_W, h, listOf(0f to a(.84f, 226), .30f to a(.76f, 202), .64f to a(.68f, 178), .80f to a(.56f, 92), .95f to a(.50f, 48), 1f to a(.70f, 120))))
            front(css(105f, FOLDER_W, h, listOf(0f to a(.45f), .34f to a(0f))))
        }
        Glass.Active -> {
            front(css(180f, FOLDER_W, h, listOf(0f to a(.60f, 244), .42f to a(.66f, 203), .72f to a(.78f, 106), 1f to a(.95f, 106))))
            front(css(105f, FOLDER_W, h, listOf(0f to a(.30f), .40f to a(0f))))
            front(ell(FOLDER_W, h, FOLDER_W, h * .9f, 0f to a(.92f, 4), .5f to a(.40f, 4), .78f to a(0f, 4), 1f to a(0f, 4)))
        }
        Glass.Ghost -> front(css(180f, FOLDER_W, h, listOf(0f to a(.12f), .6f to a(.04f), 1f to a(.08f))))
        else -> {
            front(css(180f, FOLDER_W, h, listOf(0f to a(.86f, 228), .35f to a(.80f, 204), .66f to a(.70f, 170), .88f to a(.58f, 96), 1f to a(.70f, 130))))
            front(ell(FOLDER_W, h, 102f, h * .5f, 0f to a(.28f, 0), .7f to a(0f, 0), 1f to a(0f, 0)))
            front(css(105f, FOLDER_W, h, listOf(0f to a(.40f), .34f to a(0f))))
            front(css(90f, FOLDER_W, h, listOf(0f to a(.55f, 30), .09f to a(.15f, 30), .14f to a(0f, 30))))
            front(css(100f, FOLDER_W, h, listOf(.45f to a(0f, 40), .85f to a(.28f, 40))))
        }
    }
    p.reset(); p.isAntiAlias = true; p.style = Paint.Style.STROKE; p.strokeWidth = 2.4f
    val (r0, r1, r2) = if (f.glass == Glass.Ghost) Triple(.6f, .18f, .5f) else Triple(1f, .35f, .85f)
    val tone = if (f.glass == Glass.Error) 0xFFC9C4 else 0xFFFFFF
    fun rc(al: Float) = ((al * 255).toInt() shl 24) or tone
    p.shader = LinearGradient(0f, 0f, FOLDER_W * .6f, h, intArrayOf(rc(r0), rc(r1), rc(r2)), floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP)
    if (f.glass == Glass.Error) { val g = Paint(p); g.shader = null; g.color = 0xB3FF5A4F.toInt(); g.maskFilter = BlurMaskFilter(4f, BlurMaskFilter.Blur.NORMAL); drawPath(fp, g) }
    drawPath(fp, p)

    // ---- what the front says
    if (f.glass != Glass.Ghost) {
        val ink = if (f.glass == Glass.Real || f.glass == Glass.Error) 0xFF0D0D0D.toInt() else 0xFF111111.toInt()
        p.reset(); p.isAntiAlias = true; p.typeface = type; p.color = ink; p.letterSpacing = -.01f
        val iy = h - f.iconBottom - f.iconSize
        f.icon?.let {
            it.setTint(ink)
            it.setBounds(18, iy.toInt(), (18 + f.iconSize).toInt(), (iy + f.iconSize).toInt()); it.draw(this)
        }
        if (f.count.isNotEmpty()) { p.textSize = maxOf(12f, f.iconSize * .78f); drawText(f.count, 18 + f.iconSize + 2, iy + f.iconSize / 2 - (p.ascent() + p.descent()) / 2, p) }
        p.textSize = f.labelSize
        val rotated = f.glass != Glass.Left && !f.flat
        val lx = if (rotated && f.glass != Glass.Active) 22f else 18f
        val by = h - (if (rotated && f.glass != Glass.Active) 16f else 20f) - p.descent()
        save()
        if (rotated && f.glass != Glass.Active) rotate(-24f, lx, by + p.descent())
        val max = if (rotated) 122f else 138f
        drawText(android.text.TextUtils.ellipsize(f.label, android.text.TextPaint(p), max, android.text.TextUtils.TruncateAt.END).toString(), lx, by, p)
        restore()
    }
    restore()
    restore()
    if (layered) restore()
}

private fun Canvas.papers(f: FolderPaint, p: Paint, width: Float = FOLDER_W) {
    val wide = width > FOLDER_W; val c = width / 2                                      // facing front the papers spread to fill the wider folder
    fun sheet(x: Float, y: Float, rot: Float, w: Float, h: Float, draw: (RectF) -> Unit) {
        save(); rotate(rot, x + w / 2, y + h / 2)
        draw(RectF(x, y, x + w, y + h)); restore()
    }
    fun paper(r: RectF, alpha: Float, l: Int) { p.reset(); p.isAntiAlias = true; p.color = a(alpha, l); p.setShadowLayer(4f, -2f, 0f, a(.14f, 0)); drawRoundRect(r, 9f, 9f, p); p.clearShadowLayer() }
    when (f.papers) {
        Papers.None -> {}
        Papers.LinesLeft -> for ((x, y, rot) in listOf(Triple(12f, 54f, -2f), Triple(30f, 49f, 0f), Triple(48f, 44f, 1.5f))) sheet(x, y, rot, 80f, 118f) { r ->
            if (f.glass == Glass.Active) paper(r, .34f, 255) else paper(r, .9f, 232)
            p.reset(); p.color = if (f.glass == Glass.Active) a(.6f, 203) else a(1f, 198)
            var ly = r.top + 13; while (ly < r.top + 97) { drawRect(r.left + 12, ly, r.right - 12, ly + 6, p); ly += 12 }
        }
        Papers.LinesRight -> for ((x, y, rot) in if (wide) listOf(Triple(c - 100f, 40f, -2.5f), Triple(c - 47f, 35f, 0f), Triple(c + 6f, 30f, 2f)) else listOf(Triple(12f, 40f, -2f), Triple(30f, 35f, 0f), Triple(48f, 30f, 1.5f))) sheet(x, y, rot, 94f, 132f) { r ->
            paper(r, .85f, 228)
            p.reset(); p.color = a(1f, 195)
            var ly = r.top + 13; val w = r.width() - 24
            while (ly < r.top + 113) { drawRect(r.left + 12, ly, r.left + 12 + w * .4f, ly + 7, p); drawRect(r.left + 12 + w * .48f, ly, r.right - 12, ly + 7, p); ly += 13 }
        }
        Papers.Blank -> if (wide) for ((x, y, rot) in listOf(Triple(c - 100f, 44f, -3f), Triple(c - 4f, 38f, 1.5f))) sheet(x, y, rot, 104f, 140f) { paper(it, .85f, 228) }
            else for ((x, y, rot) in listOf(Triple(14f, 44f, -2f), Triple(40f, 38f, 0f))) sheet(x, y, rot, 94f, 132f) { paper(it, .85f, 228) }
        Papers.Dash, Papers.Pair -> for ((x, y, sw) in when {
            f.papers == Papers.Dash -> listOf(Triple(if (wide) c - 52f else 30f, 34f, if (wide) 104f else 94f))
            wide -> listOf(Triple(c - 94f, 40f, 86f), Triple(c + 8f, 34f, 86f))
            else -> listOf(Triple(14f, 40f, 70f), Triple(72f, 34f, 70f))
        }) sheet(x, y, 0f, sw, 132f) { r ->
            p.reset(); p.isAntiAlias = true; p.color = a(.06f); drawRoundRect(r, 9f, 9f, p)
            p.style = Paint.Style.STROKE; p.strokeWidth = 1.5f; p.color = a(.8f); p.pathEffect = DashPathEffect(floatArrayOf(4.5f, 4f), 0f)
            drawRoundRect(RectF(r.left + .75f, r.top + .75f, r.right - .75f, r.bottom - .75f), 9f, 9f, p)
        }
        Papers.Photos -> (if (wide) listOf(Triple(c - 106f, 42f, -4f), Triple(c - 47f, 30f, 1f), Triple(c + 12f, 36f, 4f)) else listOf(Triple(10f, 42f, -4f), Triple(36f, 30f, 1f), Triple(64f, 36f, 4f))).forEachIndexed { i, (x, y, rot) ->
            sheet(x, y, rot, 94f, 132f) { r ->
                val b = f.photos.getOrNull(i)
                if (b == null) paper(r, .85f, 228) else {
                    p.reset(); p.isAntiAlias = true; p.isFilterBitmap = true
                    val s = maxOf(r.width() / b.width, r.height() / b.height)
                    p.shader = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                        setLocalMatrix(Matrix().apply { setScale(s, s); postTranslate(r.centerX() - b.width * s / 2, r.centerY() - b.height * s / 2) })
                    }
                    drawRoundRect(r, 9f, 9f, p)
                }
            }
        }
    }
}

internal class FolderScratch {
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val paths = HashMap<Pair<Float, Float>, Path>()
    fun path(h: Float, w: Float = FOLDER_W) = paths.getOrPut(h to w) { frontPath(h, w) }
}

// ---------------------------------------------------------------- the standing folder for empty, permission and error states

enum class FolderKind(internal val papers: Papers, internal val icon: Int, internal val label: String, internal val count: String, internal val ghosts: Int, internal val error: Boolean = false, internal val tall: Boolean = false) {
    Looks(Papers.None, R.drawable.ic_awo_looks, "Your looks", "0", 2),
    Photos(Papers.Dash, R.drawable.ic_awo_camera, "Camera", "0", 2),
    Copies(Papers.Blank, R.drawable.ic_awo_edit, "Pictures/Awo", "0", 2),
    Style(Papers.Pair, R.drawable.ic_awo_style, "Style pairs", "0", 2),
    Search(Papers.None, R.drawable.ic_awo_filter, "No matches", "0", 2),
    Lock(Papers.LinesRight, R.drawable.ic_awo_lock, "Photos", "", 0, tall = true),
    Error(Papers.LinesRight, R.drawable.ic_awo_warning, "Not saved", "", 0, error = true),
    Saved(Papers.Photos, R.drawable.ic_awo_check, "Pictures/Awo", "", 0),
}

// Facing front: the folder stands upright with two faint outlines stepped
// up and to the right behind it, clipped so they never cross it. Drawn plainly, without the angled view's glare.
private const val K = .86f
private const val MX = -4f
private const val MY = 42f

private fun Canvas.ghostFolder(x: Float, y: Float, al: Float, light: Boolean, scratch: FolderScratch) {
    val p = scratch.p
    save()
    clipOutPath(Path().apply { addRoundRect(RectF(MX, MY - 2f, MX + FRONT_W * K, MY + (FOLDER_H + 2f) * K), 20f * K, 20f * K, Path.Direction.CW) })
    translate(x, y); scale(K, K)
    val path = scratch.path(FOLDER_H, FRONT_W)
    p.reset(); p.isAntiAlias = true; p.color = if (light) a(.035f * al, 0) else a(.05f * al); drawPath(path, p)
    p.style = Paint.Style.STROKE; p.strokeWidth = 1.6f; p.color = if (light) a(.16f * al, 0) else a(.26f * al); drawPath(path, p)
    restore()
}

private fun Canvas.frontFolder(f: FolderPaint, light: Boolean, type: Typeface, scratch: FolderScratch) {
    val p = scratch.p
    val error = f.glass == Glass.Error
    fun red(al: Float) = ((al * 255).toInt() shl 24) or 0xFF5A4F
    save(); translate(MX, MY); scale(K, K)
    val back = RectF(0f, 0f, FRONT_W, FOLDER_H)
    val backPath = Path().apply { addRoundRect(back, 20f, 20f, Path.Direction.CW) }
    // its shadow
    p.reset(); p.isAntiAlias = true; p.color = if (light) 0xFFDDDDDD.toInt() else 0xFF151515.toInt()
    p.setShadowLayer(24f, 0f, 12f, if (light) a(.16f, 0) else a(.7f, 0)); drawPath(backPath, p); p.clearShadowLayer()
    // the back, lit softly from inside so it reads as glass
    p.reset(); p.isAntiAlias = true
    p.shader = LinearGradient(0f, 0f, 0f, FOLDER_H, if (light) 0xFFE2E2E2.toInt() else 0xFF3A3A3A.toInt(), if (light) 0xFFD2D2D2.toInt() else 0xFF232323.toInt(), Shader.TileMode.CLAMP)
    drawPath(backPath, p)
    save(); clipPath(backPath)
    p.reset(); p.isAntiAlias = true
    p.shader = RadialGradient(FRONT_W / 2, 70f, 110f * FRONT_W / FOLDER_W, if (error) red(if (light) .35f else .45f) else a(if (light) .55f else .16f), if (error) red(0f) else a(0f), Shader.TileMode.CLAMP)
    drawRect(back, p); restore()
    p.reset(); p.isAntiAlias = true; p.style = Paint.Style.STROKE; p.strokeWidth = 1.5f
    if (light) p.color = a(.08f, 0) else p.shader = LinearGradient(0f, 0f, 0f, FOLDER_H, a(.42f), a(.08f), Shader.TileMode.CLAMP)
    drawRoundRect(RectF(.75f, .75f, FRONT_W - .75f, FOLDER_H - .75f), 19.5f, 19.5f, p)
    papers(f, p, FRONT_W)

    // the front: milky, with a sheen across the top and an even edge
    val h = f.frontH
    save(); translate(0f, FOLDER_H - h)
    val fp = scratch.path(h, FRONT_W)
    p.reset(); p.isAntiAlias = true
    p.shader = LinearGradient(0f, 0f, 0f, h, if (light) 0xFFFFFFFF.toInt() else 0xFFEDEDED.toInt(), if (light) 0xFFF0F0F0.toInt() else 0xFFC9C9C9.toInt(), Shader.TileMode.CLAMP)
    p.setShadowLayer(13f, 0f, -3f, if (light) a(.12f, 0) else a(.45f, 0)); drawPath(fp, p); p.clearShadowLayer()
    save(); clipPath(fp)
    p.reset(); p.isAntiAlias = true; p.shader = LinearGradient(0f, 0f, 0f, h * .45f, a(if (light) .9f else .55f), a(0f), Shader.TileMode.CLAMP)
    drawRect(0f, 0f, FRONT_W, h, p); restore()
    p.reset(); p.isAntiAlias = true; p.style = Paint.Style.STROKE; p.strokeWidth = 1.6f
    if (error) {
        val g = Paint(p); g.color = red(.7f); g.maskFilter = BlurMaskFilter(4f, BlurMaskFilter.Blur.NORMAL); drawPath(fp, g)
        p.color = red(.9f)
    } else if (light) p.color = a(.10f, 0) else p.shader = LinearGradient(0f, 0f, 0f, h, a(1f), a(.5f), Shader.TileMode.CLAMP)
    drawPath(fp, p)

    // what the front says
    val ink = 0xFF0D0D0D.toInt()
    p.reset(); p.isAntiAlias = true; p.typeface = type; p.color = ink; p.letterSpacing = -.01f
    val iy = h - f.iconBottom - f.iconSize
    f.icon?.let { it.setTint(ink); it.setBounds(18, iy.toInt(), (18 + f.iconSize).toInt(), (iy + f.iconSize).toInt()); it.draw(this) }
    if (f.count.isNotEmpty()) { p.textSize = maxOf(12f, f.iconSize * .78f); drawText(f.count, 18 + f.iconSize + 2, iy + f.iconSize / 2 - (p.ascent() + p.descent()) / 2, p) }
    p.textSize = f.labelSize
    drawText(android.text.TextUtils.ellipsize(f.label, android.text.TextPaint(p), FRONT_W - 36f, android.text.TextUtils.TruncateAt.END).toString(), 18f, h - 20f - p.descent(), p)
    restore()
    restore()
}

/** The illustration for every empty, permission and error state (and the saved one, full of the saved photos). */
@Composable
fun GlassFolder(kind: FolderKind, count: String? = null, label: String? = null, photos: List<Bitmap> = emptyList(), modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scratch = remember { FolderScratch() }
    val type = remember { lexendLight(context) }
    val icon = remember(kind) { ContextCompat.getDrawable(context, kind.icon)!!.mutate() }
    val light = Awo.c.isLight
    // With outlines stepped up to its right, the folder sits a little left of the middle, so the three look centred
    val scale = 1.1f; val cw = FRONT_W * K + 72f; val tx = cw / 2 - (if (kind.ghosts > 0) 8f else 0f) - (MX + FRONT_W * K / 2)
    Box(modifier.size((cw * scale).dp, (250 * scale).dp)) {
        Canvas(Modifier.size((cw * scale).dp, (250 * scale).dp)) {
            drawIntoCanvas { c ->
                val n = c.nativeCanvas
                n.save(); n.scale(density * scale, density * scale)
                if (kind.error) {                                               // the error glows faintly red
                    val halo = Paint(Paint.ANTI_ALIAS_FLAG); val hx = tx + MX + FRONT_W * K / 2; val rx = 85f * FRONT_W / FOLDER_W
                    halo.shader = ell(hx, 144f, rx, 100f, 0f to (((.18f * 255).toInt() shl 24) or 0xFF5A4F), 1f to 0xFF5A4F)
                    n.drawOval(RectF(hx - rx, 44f, hx + rx, 244f), halo)
                }
                n.translate(tx, 14f)
                if (kind.ghosts > 0) for ((i, al) in listOf(2 to .5f, 1 to .8f)) n.ghostFolder(MX + 16f * i, MY - 15f * i, al, light, scratch)
                n.frontFolder(FolderPaint(if (kind.error) Glass.Error else Glass.Real, if (kind.tall) 172f else 142f, label ?: kind.label, count ?: kind.count, icon, 16f, 23f, 84f, kind.papers, photos = photos), light, type, scratch)
                n.restore()
            }
        }
    }
}

internal fun lexendLight(context: android.content.Context): Typeface =
    runCatching {
        val font = android.graphics.fonts.Font.Builder(context.resources, R.font.lexend).setFontVariationSettings("'wght' 300").build()
        Typeface.CustomFallbackBuilder(android.graphics.fonts.FontFamily.Builder(font).build()).build()
    }.getOrNull()
        ?: ResourcesCompat.getFont(context, R.font.lexend) ?: Typeface.DEFAULT
