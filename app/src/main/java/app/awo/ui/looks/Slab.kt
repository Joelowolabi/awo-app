package app.awo.ui.looks

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlendMode
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.awo.R
import app.awo.ui.components.AwoIcon
import app.awo.ui.components.skeleton
import app.awo.ui.theme.AwoNeutral
import app.awo.ui.theme.AwoType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.ceil
import kotlin.math.max

private val SlabShape = RoundedCornerShape(30.dp)

/**
 * A look as a slab of liquid glass: its reference photo inside thick smoked glass, lighting the rim
 * with its own colours (surface 4L). The words sit on the dark side.
 */
@Composable
fun LookSlab(name: String, detail: String, strength: Int, favourite: Boolean, photo: ImageBitmap?, modifier: Modifier = Modifier, index: Int = 0) {
    val d = LocalDensity.current.density
    BoxWithConstraints(modifier.fillMaxWidth().height(112.dp)) {
        val w = constraints.maxWidth
        val glass by produceState<ImageBitmap?>(null, photo, w) { value = photo?.let { withContext(Dispatchers.Default) { slab(it.asAndroidBitmap(), w, (112 * d).toInt(), d).asImageBitmap() } } }
        if (glass == null) Box(Modifier.fillMaxSize().clip(SlabShape).background(AwoNeutral.N5).skeleton(SlabShape, index))
        glass?.let { Image(it, null, Modifier.fillMaxSize().clip(SlabShape), contentScale = ContentScale.FillBounds) }
        Box(Modifier.fillMaxSize().border(1.dp, Brush.linearGradient(0f to Color.White.copy(if (glass == null) .18f else .7f), .35f to Color.White.copy(.2f), .75f to Color.White.copy(.16f), 1f to Color.White.copy(.4f)), SlabShape))
        Column(Modifier.padding(start = 20.dp, top = 17.dp).fillMaxWidth(.56f)) {
            Text(name, style = AwoType.glassTitle.copy(fontSize = 20.sp, fontWeight = AwoType.numS.fontWeight), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(detail, style = AwoType.secondary, color = Color.White.copy(.82f), maxLines = 1)
        }
        Text(buildAnnotatedString { append("$strength"); withStyle(SpanStyle(fontSize = 16.sp, color = Color.White.copy(.55f))) { append("%") } }, style = AwoType.numM.copy(fontSize = 28.sp), color = Color.White, modifier = Modifier.align(Alignment.BottomStart).padding(start = 20.dp, bottom = 11.dp))
        if (favourite) AwoIcon(R.drawable.ic_awo_star_f, 18.dp, Color.White, Modifier.align(Alignment.TopEnd).padding(top = 16.dp, end = 18.dp))
    }
}

/** Draws the glass once, off screen; nothing in it moves, so it costs nothing while scrolling. */
internal fun slab(source: Bitmap, w: Int, h: Int, d: Float, radius: Float = 30f, show: Float = 1f): Bitmap {
    val photo = if (source.config == Bitmap.Config.HARDWARE) source.copy(Bitmap.Config.ARGB_8888, false) else source
    val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val c = Canvas(out)
    val all = RectF(0f, 0f, w.toFloat(), h.toFloat()); val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    c.drawColor(0xFF060606.toInt())
    fun soft(sigma: Float) = softened(photo, w, h, sigma * d)
    fun fill(c: Canvas, b: Bitmap, sat: Float, bright: Float, mode: BlendMode? = null) {
        val m = ColorMatrix().apply { setSaturation(sat); postConcat(ColorMatrix().apply { setScale(bright, bright, bright, 1f) }) }
        c.drawBitmap(b, null, all, Paint(Paint.FILTER_BITMAP_FLAG).apply { colorFilter = ColorMatrixColorFilter(m); blendMode = mode })
    }
    fill(c, soft(26f), 1.4f, .3f)
    // the photo itself, from a third of the way across, fading in out of the smoke
    c.saveLayer(all, null)
    val x0 = w * .34f; val cw = w - x0; val k = max(cw / photo.width, h.toFloat() / photo.height)
    p.shader = BitmapShader(photo, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(Matrix().apply { setScale(k, k); postTranslate(x0 + (cw - photo.width * k) / 2, (h - photo.height * k) / 2) }) }
    p.colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setScale(.72f, .72f, .72f, show) })
    c.drawRect(x0, 0f, w.toFloat(), h.toFloat(), p); p.colorFilter = null
    p.shader = LinearGradient(x0, 0f, x0 + cw * .5f, 0f, 0, -1, Shader.TileMode.CLAMP); p.blendMode = BlendMode.DST_IN; c.drawRect(all, p)
    c.restore(); p.blendMode = null
    p.shader = RadialGradient(w * .3f, h * .5f, w * .5f, intArrayOf(0x8C000000.toInt(), 0x26000000, 0), floatArrayOf(0f, .7f, 1f), Shader.TileMode.CLAMP); c.drawRect(all, p); p.shader = null
    // two bands of light inside the edge: one wide and soft, one thin and hot
    fun band(sigma: Float, sat: Float, bright: Float, milk: Int, inset: Float, blur: Float, streaks: Boolean) {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val bc = Canvas(b)
        fill(bc, soft(sigma), sat, bright); bc.drawColor(milk)
        if (streaks) {
            val s = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; maskFilter = BlurMaskFilter(1.6f * d, BlurMaskFilter.Blur.NORMAL) }
            s.color = 0xF2FFFFFF.toInt(); s.strokeWidth = 2.5f * d; bc.drawArc(RectF(w * .06f, -h * .6f, w * .62f, h * .18f), 0f, 180f, false, s)
            s.color = 0x73FFFFFF; s.strokeWidth = 1.5f * d; bc.drawArc(RectF(w * .4f, -h * .75f, w * .92f, h * .13f), 0f, 180f, false, s)
            s.color = 0x66FFFFFF; bc.drawArc(RectF(w * .1f, h * .86f, w * .7f, h * 1.7f), 180f, 180f, false, s)
        }
        val i = inset * d; val r = max(4f, radius - inset) * d
        bc.drawRoundRect(RectF(i, i, w - i, h - i), r, r, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF000000.toInt(); maskFilter = BlurMaskFilter(blur * d * 1.7f, BlurMaskFilter.Blur.NORMAL) })
        c.drawBitmap(b, 0f, 0f, Paint().apply { blendMode = BlendMode.SCREEN }); b.recycle()
    }
    band(16f, 1.35f, 1.3f, 0x33E8EEFA, 11f, 15f * .6f, true)
    band(5f, 1.08f, 2f, 0x66F0F4FF, 3f, 2.5f, false)
    return out
}

/** The photo filling [w] × [h], blurred: shrunk until the blur is a few pixels wide, then smoothed there. */
internal fun softened(photo: Bitmap, w: Int, h: Int, sigma: Float): Bitmap {
    val f = max(1f, sigma / 3f); val sw = max(4, ceil(w / f).toInt()); val sh = max(4, ceil(h / f).toInt())
    val s = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888)
    val k = max(sw.toFloat() / photo.width, sh.toFloat() / photo.height)
    // Halve first, so a big photo averages instead of skipping pixels.
    var src = photo; while (k * photo.width / src.width < .5f && src.width > 8 && src.height > 8) src = Bitmap.createScaledBitmap(src, src.width / 2, src.height / 2, true)
    val kk = max(sw.toFloat() / src.width, sh.toFloat() / src.height)
    Canvas(s).drawBitmap(src, Matrix().apply { setScale(kk, kk); postTranslate((sw - src.width * kk) / 2, (sh - src.height * kk) / 2) }, Paint(Paint.FILTER_BITMAP_FLAG))
    val a = IntArray(sw * sh); s.getPixels(a, 0, sw, 0, 0, sw, sh); val b = IntArray(a.size)
    repeat(3) { box(a, b, sw, sh, 1, sw); box(b, a, sh, sw, sw, 1) }
    s.setPixels(a, 0, sw, 0, 0, sw, sh)
    return s
}

/** One pass of a five-wide average along lines of [n], [lines] of them. */
private fun box(src: IntArray, dst: IntArray, n: Int, lines: Int, step: Int, next: Int) {
    for (l in 0 until lines) for (i in 0 until n) {
        var r = 0; var g = 0; var b = 0
        for (j in -2..2) { val c = src[l * next + (i + j).coerceIn(0, n - 1) * step]; r += c shr 16 and 255; g += c shr 8 and 255; b += c and 255 }
        dst[l * next + i * step] = 0xFF000000.toInt() or ((r / 5) shl 16) or ((g / 5) shl 8) or (b / 5)
    }
}
