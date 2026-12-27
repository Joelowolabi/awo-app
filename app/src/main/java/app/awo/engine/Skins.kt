package app.awo.engine

import android.graphics.Bitmap
import android.util.Log
import app.awo.edit.SkinTones
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.math.max
import kotlin.math.min

/**
 * Finds the faces in a picture once and keeps their skin on it ([Picture.skin]), for Skin tone (edit/SkinTones.kt).
 * ML Kit's face model is inside the app, so nothing leaves the phone.
 */
object Skins {
    // Accurate, and small faces too: a person seen whole has a head about 5 % of the photo's width
    private val faces by lazy { FaceDetection.getClient(FaceDetectorOptions.Builder().setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE).setMinFaceSize(.03f).build()) }

    /** [p]'s skin tones, found the first time they're asked for. A failed search counts as no faces. */
    suspend fun attach(p: Picture): SkinTones {
        p.skin?.let { return it }
        return withContext(Dispatchers.Default) {
            val b = p.bitmap
            val k = min(1f, 1280f / max(b.width, b.height))
            val s = if (k < 1f) Bitmap.createScaledBitmap(b, max(16, (b.width * k).toInt()), max(16, (b.height * k).toInt()), true) else b
            val boxes = try {
                suspendCancellableCoroutine<List<Face>> { c ->
                    faces.process(InputImage.fromBitmap(s, 0)).addOnCompleteListener { t -> c.resume(if (t.isSuccessful) t.result.orEmpty() else emptyList()) }
                }
            } catch (e: CancellationException) { throw e } catch (e: Throwable) { Log.w("Awo", "faces", e); emptyList<Face>() }
            val sw = s.width; val w = sw.toFloat(); val h = s.height.toFloat()
            val px = IntArray(sw * s.height); s.getPixels(px, 0, sw, 0, 0, sw, s.height)
            val found = boxes.map { f: Face -> f.boundingBox.let { floatArrayOf(it.left / w, it.top / h, it.right / w, it.bottom / h) } }
            if (s !== b) s.recycle()
            SkinTones.of(px, sw, found, p.isP3).also { p.skin = it }
        }
    }
}
