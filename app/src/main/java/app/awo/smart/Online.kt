package app.awo.smart

import android.content.Context
import android.graphics.Bitmap
import android.util.Base64
import app.awo.data.Analyzer
import app.awo.data.Photo
import app.awo.data.Prefs
import app.awo.data.decodePicture
import app.awo.edit.Adapt
import app.awo.edit.Look
import app.awo.edit.OnlineReply
import app.awo.edit.Pre
import app.awo.edit.Usage
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.core.JsonValue
import com.anthropic.errors.AnthropicException
import com.anthropic.errors.AnthropicIoException
import com.anthropic.errors.AnthropicServiceException
import com.anthropic.errors.PermissionDeniedException
import com.anthropic.errors.UnauthorizedException
import com.anthropic.models.beta.AnthropicBeta
import com.anthropic.models.beta.messages.BetaBase64ImageSource
import com.anthropic.models.beta.messages.BetaContentBlockParam
import com.anthropic.models.beta.messages.BetaImageBlockParam
import com.anthropic.models.beta.messages.BetaJsonOutputFormat
import com.anthropic.models.beta.messages.BetaOutputConfig
import com.anthropic.models.beta.messages.BetaStopReason
import com.anthropic.models.beta.messages.BetaTextBlockParam
import com.anthropic.models.beta.messages.MessageCreateParams
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.time.Duration
import java.time.YearMonth

/** Online smart: off until the user turns it on, and then only when they ask for it, one photo at a time. */
object Online {
    /** The photo whose preview is out of the phone right now. The screen shows this for as long as it lasts. */
    private val _leaving = MutableStateFlow<Long?>(null)
    val leaving: StateFlow<Long?> = _leaving.asStateFlow()

    fun ready(context: Context) = Prefs(context).online && Vault.has(context)

    fun usage(context: Context): Usage { val p = Prefs(context); return Usage(p.string("onlineMonth") ?: "", p.int("onlineSent"), p.int("onlineCap")).at(YearMonth.now().toString()) }
    fun setCap(context: Context, cap: Int) = Prefs(context).set("onlineCap", cap)
    private fun count(context: Context) { val u = usage(context); val p = Prefs(context); p.set("onlineMonth", u.month); p.set("onlineSent", u.sent + 1) }

    private fun gate(context: Context) = Gate({ Prefs(context).online }, { Vault.get(context) }, { usage(context) }, { count(context) }, { Claude() })

    /** [look]'s values for [photo], worked out by the model. The full-size edit is still made on the phone. */
    suspend fun fit(context: Context, photo: Photo, look: Look): Outcome {
        val pre = look.adaptive.target?.let { t -> Analyzer.of(context, photo)?.let { Adapt.pre(it, t, 100) } } ?: Pre()
        return try { gate(context).fit(look.name, look.applied, pre, { preview(context, photo) }) { _leaving.value = photo.id } } finally { _leaving.value = null }
    }

    /** At most 1024 pixels, made again from the bare pixels: no place, no time, no camera, no name. */
    suspend fun preview(context: Context, photo: Photo): ByteArray = withContext(Dispatchers.Default) {
        val b = decodePicture(context, photo.uri, EDGE).bitmap
        val k = EDGE / maxOf(b.width, b.height).toFloat()
        val s = if (k < 1) Bitmap.createScaledBitmap(b, (b.width * k).toInt(), (b.height * k).toInt(), true) else b
        ByteArrayOutputStream().also { s.compress(Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray()
    }

    const val EDGE = 1024
}

/** Carries the question to Claude with the user's own key. [service] is another address to ask, for testing. */
class Claude(private val service: String? = null) : Courier {

    override suspend fun ask(key: String, jpeg: ByteArray, question: String): String = runInterruptible(Dispatchers.IO) {
        val client = AnthropicOkHttpClient.builder().apiKey(key).apply { service?.let { baseUrl(it) } }.timeout(Duration.ofSeconds(60)).maxRetries(1).build()
        try {
            val format = BetaJsonOutputFormat.builder().schema(BetaJsonOutputFormat.Schema.builder().apply { OnlineReply.schema().forEach { (k, v) -> putAdditionalProperty(k, JsonValue.from(v)) } }.build()).build()
            val picture = BetaImageBlockParam.builder().source(BetaBase64ImageSource.builder().mediaType(BetaBase64ImageSource.MediaType.IMAGE_JPEG).data(Base64.encodeToString(jpeg, Base64.NO_WRAP)).build()).build()
            val params = MessageCreateParams.builder().model("claude-opus-5-5").maxTokens(16_000L).system(OnlineReply.SYSTEM)
                .outputConfig(BetaOutputConfig.builder().effort(BetaOutputConfig.Effort.MEDIUM).format(format).build())
                .addBeta(AnthropicBeta.SERVER_SIDE_FALLBACK_2026_07_01).fallbacksDefault()
                .addUserMessageOfContentBlockParams(listOf(BetaContentBlockParam.ofImage(picture), BetaContentBlockParam.ofText(BetaTextBlockParam.builder().text(question).build())))
                .build()
            val r = client.beta().messages().create(params)
            if (r.stopReason().orElse(null) != BetaStopReason.END_TURN) throw Courier.Failed(Refused.Odd)
            r.content().mapNotNull { it.text().orElse(null)?.text() }.joinToString("")
        }
        catch (e: UnauthorizedException) { throw Courier.Failed(Refused.BadKey) }
        catch (e: PermissionDeniedException) { throw Courier.Failed(Refused.BadKey) }
        catch (e: AnthropicServiceException) { android.util.Log.w("Awo", "online ${e.statusCode()}"); throw Courier.Failed(Refused.Busy) }
        catch (e: AnthropicIoException) { throw Courier.Failed(Refused.Offline) }
        catch (e: AnthropicException) { android.util.Log.w("Awo", "online", e); throw Courier.Failed(Refused.Odd) }
        finally { client.close() }
    }
}
