package app.awo.data

import android.content.Context
import android.graphics.Bitmap
import androidx.exifinterface.media.ExifInterface
import app.awo.edit.Analysis
import app.awo.edit.Scene
import app.awo.edit.Sun
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume
import kotlin.math.max
import kotlin.math.min

/** Looks at each photo once, on the phone, and remembers what it saw until the file changes. */
object Analyzer {
    private val known = ConcurrentHashMap<Long, Pair<String, Analysis>>()
    private val turns = Semaphore(3)
    private val labeler by lazy { ImageLabeling.getClient(ImageLabelerOptions.Builder().setConfidenceThreshold(.5f).build()) }
    private val faces by lazy { FaceDetection.getClient(FaceDetectorOptions.Builder().setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST).setMinFaceSize(.06f).build()) }

    /** Changes when the file does. */
    private fun stamp(p: Photo) = "$VERSION/${p.bytes}/${p.width}x${p.height}/${p.takenAt}"

    /** What is already known about [photo], without looking at it. */
    fun cached(context: Context, photo: Photo): Analysis? {
        val s = stamp(photo); known[photo.id]?.let { if (it.first == s) return it.second }
        val d = Store(context).get(Store.ANALYSIS, "${photo.id}") ?: return null
        if (d.json.optString("stamp") != s) return null
        if (d.json.optBoolean("deep")) deep += photo.id
        return runCatching { Analysis.fromJson(d.json) }.getOrNull()?.also { known[photo.id] = s to it }
    }

    /** What [photo] is like. Null only when it can't be opened. */
    suspend fun of(context: Context, photo: Photo): Analysis? = withContext(Dispatchers.Default) {
        if (photo.isRaw) return@withContext null
        cached(context, photo) ?: turns.withPermit {
            cached(context, photo) ?: runCatching { look(context, photo) }.onFailure { if (it is CancellationException) throw it; android.util.Log.w("Awo", "analyse", it) }.getOrNull()?.also {
                known[photo.id] = stamp(photo) to it
                Store(context).put(Store.ANALYSIS, "${photo.id}", it.toJson().put("stamp", stamp(photo)))
            }
        }
    }

    private val deep = ConcurrentHashMap.newKeySet<Long>()

    /** [of], with what Gemini Nano makes of the photo when the user has switched that on. The same as [of] when it can't answer. */
    suspend fun deeper(context: Context, photo: Photo): Analysis? {
        val a = of(context, photo) ?: return null
        if (!Prefs(context).nano || photo.id in deep) return a
        val s = Previews.picture(context, photo, 512)?.bitmap?.let { app.awo.smart.Nano.scene(context, it) } ?: return a
        deep += photo.id
        return app.awo.edit.NanoReply.onto(a, s).also { known[photo.id] = stamp(photo) to it; Store(context).put(Store.ANALYSIS, "${photo.id}", it.toJson().put("stamp", stamp(photo)).put("deep", true)) }
    }

    private suspend fun look(context: Context, photo: Photo): Analysis? {
        val b = Previews.picture(context, photo, 512)?.bitmap ?: return null
        val k = min(1f, 256f / max(b.width, b.height))
        val s = Bitmap.createScaledBitmap(b, max(16, (b.width * k).toInt()), max(16, (b.height * k).toInt()), true)
        val px = IntArray(s.width * s.height); s.getPixels(px, 0, s.width, 0, 0, s.width, s.height)
        val m = Analysis.measure(px, s.width)
        val input = InputImage.fromBitmap(b, 0)
        // Without these the photo is still measured; it just isn't sorted into a scene.
        val labels = faults { labeler.process(input).await() }.orEmpty().associate { it.text to it.confidence }
        val found = faults { faces.process(input).await() }.orEmpty()
        val area = found.sumOf { it.boundingBox.width().toDouble() * it.boundingBox.height() }.toFloat() / (b.width * b.height)
        val scenes = scenes(labels, found.size, area, m, Instant.ofEpochMilli(photo.takenAt).atZone(ZoneId.systemDefault()).hour)
        val exif = runCatching { context.contentResolver.openInputStream(photo.uri)?.use { ExifInterface(it) } }.getOrNull()
        val iso = exif?.getAttributeInt(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, 0) ?: 0
        // Where the sun was, from when and where it was taken (the time is the phone's record of it, in UTC)
        val sun = exif?.latLong?.takeIf { photo.takenAt > 0 }?.let { (lat, lon) -> Sun.light(photo.takenAt, lat, lon) }
        // Shrinking hides speckle, so the camera's own sensitivity counts as well
        val noise = if (iso > 0) max(m.noise, (kotlin.math.ln(iso / 100f) / kotlin.math.ln(64f)).coerceIn(0f, 1f) * .8f) else m.noise
        return m.copy(noise = noise, sun = sun, scene = scenes.maxByOrNull { it.value }?.takeIf { it.value >= .4f }?.key ?: Scene.Other, scenes = scenes, faces = found.size, faceArea = area.coerceIn(0f, 1f))
    }

    /** The largest face in [b], in 0–1 of its width and height, or null when there is none or finding faces fails. */
    suspend fun largestFace(b: Bitmap): android.graphics.RectF? = withContext(Dispatchers.Default) {
        val k = min(1f, 720f / max(b.width, b.height))
        val s = if (k < 1f) Bitmap.createScaledBitmap(b, max(16, (b.width * k).toInt()), max(16, (b.height * k).toInt()), true) else b
        val box = faults { faces.process(InputImage.fromBitmap(s, 0)).await() }.orEmpty().maxByOrNull { it.boundingBox.width() * it.boundingBox.height() }?.boundingBox
        val w = s.width.toFloat(); val h = s.height.toFloat()
        if (s !== b) s.recycle()
        box?.let { android.graphics.RectF((it.left / w).coerceIn(0f, 1f), (it.top / h).coerceIn(0f, 1f), (it.right / w).coerceIn(0f, 1f), (it.bottom / h).coerceIn(0f, 1f)) }
    }

    private suspend inline fun <T> faults(f: () -> T): T? = try { f() } catch (e: CancellationException) { throw e } catch (e: Throwable) { android.util.Log.w("Awo", "vision", e); null }

    /** From what is in the picture to what kind of picture it is, 0–1 each. */
    internal fun scenes(labels: Map<String, Float>, faces: Int, faceArea: Float, m: Analysis, hour: Int): Map<Scene, Float> {
        val out = HashMap<Scene, Float>()
        for ((scene, words) in WORDS) words.mapNotNull { labels[it] }.maxOrNull()?.let { out[scene] = it * .9f }
        if (faces > 0) out[Scene.People] = max(out[Scene.People] ?: 0f, min(1f, .55f + faceArea * 8f + faces * .03f))
        val dark = m.bars.take(Analysis.BINS / 8).sum() / 10_000f
        val late = hour >= 19 || hour < 6
        if (m.mean < .16f || (late && m.mean < .34f && dark > .3f)) out[Scene.Night] = min(.95f, .62f + dark * .4f)
        // A sky over something is that something; sky alone is sky
        if ((out[Scene.Landscape] ?: 0f) > .5f || (out[Scene.Architecture] ?: 0f) > .5f) out[Scene.Sky]?.let { out[Scene.Sky] = it * .7f }
        return out.filterValues { it > .2f }
    }

    private const val VERSION = 3
    private val WORDS = mapOf(
        Scene.People to listOf("Person", "Selfie", "Smile", "Crowd", "Baby", "Child", "Bride", "Beard", "Hair", "Eyelash", "Skin", "Dance", "Team", "Model", "Moustache", "Event"),
        Scene.Landscape to listOf("Mountain", "Lake", "Beach", "Waterfall", "Forest", "Field", "Garden", "Flower", "Plant", "Sand", "River", "Rock", "Jungle", "Desert", "Cliff", "Tree", "Grass", "Vacation", "Sea", "Ocean", "Horizon"),
        Scene.Food to listOf("Food", "Cuisine", "Fruit", "Cake", "Pizza", "Sushi", "Bread", "Coffee", "Vegetable", "Lunch", "Supper", "Juice", "Cheeseburger", "Hot dog", "Pho", "Fast food", "Ice cream", "Cookie", "Dessert", "Meal", "Wine", "Cup"),
        Scene.Night to listOf("Fireworks", "Nightclub", "Concert", "Moon", "Aurora", "Neon"),
        Scene.Indoor to listOf("Room", "Couch", "Chair", "Desk", "Bed", "Cabinetry", "Curtain", "Shelf", "Bathroom", "Kitchen", "Television", "Lampshade", "Cookware and bakeware", "Bookcase", "Cushion", "Pillow", "Interior", "Lobby", "Office", "Classroom", "Sink", "Floor"),
        Scene.Sky to listOf("Sky", "Cloud", "Sunset", "Rainbow", "Star", "Sunrise", "Dawn"),
        Scene.Architecture to listOf("Building", "Skyscraper", "Bridge", "Tower", "Cathedral", "Castle", "Church", "Palace", "Roof", "Stairs", "Monument", "City", "Street", "Porch", "Arch", "Temple", "Ruins", "Lighthouse", "Statue", "Stadium"),
    )
}

private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { c ->
    addOnCompleteListener { t -> if (t.isSuccessful) c.resume(t.result) else c.resumeWith(Result.failure(t.exception ?: IllegalStateException("cancelled"))) }
}
