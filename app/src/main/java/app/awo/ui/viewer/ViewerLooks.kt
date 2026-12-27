package app.awo.ui.viewer

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import app.awo.data.Prefs
import app.awo.edit.OnlineReply
import app.awo.edit.Style
import app.awo.smart.Online
import app.awo.smart.Outcome
import app.awo.smart.Refused
import app.awo.ui.components.AwoIcon
import app.awo.ui.components.LocalSnack
import app.awo.ui.components.RimKind
import app.awo.ui.components.Snack
import app.awo.ui.components.glass
import app.awo.ui.components.glassInk
import app.awo.ui.components.rim
import kotlinx.coroutines.launch
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.awo.R
import app.awo.data.DepthMaps
import app.awo.data.Looks
import app.awo.data.Photo
import app.awo.data.Previews
import app.awo.data.Ranker
import app.awo.data.Styler
import app.awo.data.Outlines
import app.awo.data.decodePicture
import app.awo.edit.Look
import app.awo.edit.Portrait
import app.awo.edit.Recipe
import app.awo.engine.Engine
import app.awo.engine.Picture
import app.awo.ui.components.AwoButton
import app.awo.ui.components.AwoIconButton
import app.awo.ui.components.AwoSheet
import app.awo.ui.components.Btn
import app.awo.ui.components.FitCard
import app.awo.ui.components.LocalHaptics
import app.awo.ui.components.RimState
import app.awo.ui.components.SheetChip
import app.awo.ui.looks.BlurRow
import app.awo.ui.looks.LookChip
import app.awo.ui.looks.offeredLooks
import app.awo.ui.looks.StrengthRow
import app.awo.ui.theme.Awo
import app.awo.ui.theme.AwoSpace
import app.awo.ui.theme.AwoType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay

/** Which look is on the photo in the viewer, and the picture that makes. */
@Stable
class ViewerLooks(private val context: Context, private val keep: () -> Boolean) {
    var photo by mutableStateOf<Photo?>(null)
        private set
    var look by mutableStateOf<Look?>(null)
        private set
    var intensity by mutableIntStateOf(100)
    /** The look as it goes onto this photo, and the photo it belongs to. */
    var recipe by mutableStateOf<Recipe?>(null)
        internal set
    var image by mutableStateOf<ImageBitmap?>(null)
        internal set
    var imageFor by mutableStateOf<Long?>(null)
        internal set
    var holding by mutableStateOf(false)
    /** The card that says why. Closed, it stays closed, for other looks and photos too, until the chosen look is tapped again. */
    var why by mutableStateOf(Prefs(context).fitCard)
    /** The user's word on the look's portrait blur for this photo; null leaves it to the look (Styler.portrait). */
    var blur by mutableStateOf<Boolean?>(null)
    /** The photo's depth is being worked out for the look's blur, which follows when it's done. */
    var blurring by mutableStateOf(false)
        private set
    /** Ticks when that is done, so the photo is drawn again. */
    var depths by mutableIntStateOf(0)
        private set
    /** How well each look fits the photo, once that is known. */
    internal var matches by mutableStateOf<Map<String, Int>>(emptyMap())
    /** The looks are side by side on the photo (CompareLooks). */
    var comparing by mutableStateOf(false)
    /** Why Best match put a look first, for that look only. */
    internal var chosenBecause by mutableStateOf<Map<String, String>>(emptyMap())
    /** Values worked out online, by photo and look. They last until the viewer closes. */
    private val fitted = mutableStateMapOf<Pair<Long, String>, OnlineReply.Answer>()
    val online: OnlineReply.Answer? get() = fitted[(photo?.id ?: 0L) to (look?.id ?: "")]
    var asking by mutableStateOf(false)
        private set

    /** Asks the online model to fit the look to this photo, or goes back to the phone's own result. */
    suspend fun ask(snack: (Snack) -> Unit) {
        val p = photo ?: return; val l = look ?: return; val k = p.id to l.id
        if (fitted.remove(k) != null || asking) return
        asking = true
        try { when (val o = Online.fit(context, p, l)) { is Outcome.Got -> { fitted[k] = o.answer; why = true }; is Outcome.Not -> snack(Snack(o.why.says, error = o.why == Refused.BadKey)) } } finally { asking = false }
    }

    private var sharp: Picture? = null
    private var sharpFor = 0L

    /** The photo whose depth has been looked for, on [sharp], and the work on the one being looked for now. */
    private var deepFor = 0L
    /** ... and which subject was looked for in it. */
    private var deepPick: app.awo.edit.Pick? = null
    private var deep: Job? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    fun showWhy(on: Boolean) { why = on; Prefs(context).fitCard = on }

    fun turnTo(p: Photo) { if (photo?.id == p.id) return; photo = p; recipe = null; blur = null; if (!keep()) look = null }
    fun choose(l: Look?) { if (l?.id != look?.id) { intensity = l?.intensity ?: 100; blur = null }; look = l; if (l == null) recipe = null }

    /** A small version first, so something shows at once, then one as sharp as the screen. */
    internal suspend fun draw() {
        val p = photo ?: return; val l = look
        if (l == null || p.isRaw) { image = null; imageFor = null; recipe = null; return }
        val r = online?.let { Recipe(it.edit, intensity, lookId = l.id, lookName = l.name, portrait = Styler.portrait(context, p, l, blur)) } ?: Styler.recipe(context, p, l, intensity, blur = blur); recipe = r
        val plain = if (r.portrait.isOff) r else r.copy(portrait = Portrait())
        if (imageFor != p.id) Previews.render(context, p, plain, 512)?.let { image = it; imageFor = p.id }
        try {
            if (sharpFor != p.id) { deep?.cancel(); deepFor = 0L; sharp?.let { Engine.forget(it) }; sharp = null; sharp = decodePicture(context, p.uri, 2000); sharpFor = p.id }
            val s = sharp!!
            // Without waiting: the colours show at once, and dragging Strength never stops the work on the depth
            val ready = deepFor == p.id && deepPick == r.portrait.pick
            if (!r.portrait.isOff && !ready && deep?.isActive != true) deep = scope.launch {
                delay(300)                                                   // not for photos only swiped past
                blurring = true
                try { DepthMaps.attach(context, p.uri, s); Outlines.attach(context, p.uri, s, r.portrait.pick); deepPick = r.portrait.pick; deepFor = p.id; depths++ } finally { blurring = false }
            }
            image = Engine.render(s, if (ready) r else plain, 2000).asImageBitmap(); imageFor = p.id
        } catch (e: CancellationException) { throw e } catch (_: Exception) {}
    }
    internal suspend fun close() { scope.cancel(); sharp?.let { Engine.forget(it) }; sharp = null; sharpFor = 0 }
}

/** A look and how well it fits the photo, 0–100; null while nothing is known about the photo. */
data class Ranked(val look: Look, val match: Int?, val why: String? = null)

@Composable
fun ViewerSheet(s: ViewerLooks, v: ViewerScope, saving: Boolean, onNewLook: () -> Unit, onEdit: () -> Unit, onSave: (Recipe) -> Unit, onShare: () -> Unit) {
    val context = LocalContext.current
    val h = LocalHaptics.current
    val looks = offeredLooks()
    val c = Awo.c
    val list = looks.orEmpty()
    val rank by produceState<List<Ranked>?>(null, v.photo.id, list) { 
        value = null
        // Measured first, so there is an order at once; what Gemini Nano sees can still change it a moment later
        for (deep in if (Prefs(context).nano) listOf(false, true) else listOf(false)) value = rank(context, v.photo, list, deep).also { r ->
            s.matches = r.mapNotNull { x -> x.match?.let { x.look.id to it } }.toMap()
            // Said only for a look the chips call best
            s.chosenBecause = r.firstOrNull()?.takeIf { (it.match ?: 0) >= 50 && r.size > 1 && it.why != null }?.let { mapOf(it.look.id to it.why!!) }.orEmpty()
        }
    }
    val order = rank ?: list.sortedByDescending { it.favourite }.map { Ranked(it, null) }
    val bestId = order.firstOrNull()?.takeIf { (it.match ?: 0) >= 50 && order.size > 1 }?.look?.id
    AwoSheet(
        "Looks", when { v.photo.isRaw -> "Not for RAW yet"; s.blurring -> "Finding the depth"; looks == null -> null; list.isEmpty() -> "None yet"; rank?.any { it.match != null } == true -> "Best match first"; else -> "Tap one to try it" },
        rim = if (saving || s.blurring) RimState.Work else RimState.Rest,
        action = {
            if (list.isNotEmpty() && !v.photo.isRaw) Row(horizontalArrangement = Arrangement.spacedBy(AwoSpace.s3)) {
                // Where the design's drawing has Compare. In words, because Hold to compare already has that icon on the photo
                if (list.size > 1) SheetChip("Side by side", description = "Compare looks side by side") { h.mark(); s.comparing = true }
                SheetChip("New look", R.drawable.ic_awo_plus, enabled = !v.photo.isRaw, onClick = onNewLook)
            }
        },
        contentPadding = PaddingValues(top = 14.dp),
    ) {
        if (list.isEmpty() || v.photo.isRaw) {
            Text(if (v.photo.isRaw) "Looks and editing work on the JPEG. You can still share this file." else "Edit this photo the way you like it, then save the edit as a look. It shows up here for every photo.", style = AwoType.labelS, color = c.text2, modifier = Modifier.padding(horizontal = 22.dp).padding(bottom = 14.dp))
        } else {
            val strip = rememberLazyListState()
            // The order changes once the photo has been looked at; the best one should still be the first you see
            LaunchedEffect(v.photo.id, order.firstOrNull()?.look?.id) { strip.scrollToItem(0) }
            LazyRow(state = strip, horizontalArrangement = Arrangement.spacedBy(AwoSpace.s4), contentPadding = PaddingValues(horizontal = 14.dp)) {
                itemsIndexed(order, key = { _, r -> r.look.id }) { i, r ->
                    val mine = s.look?.id == r.look.id
                    val shown by produceState<ImageBitmap?>(null, v.photo.id, r.look) {
                        val rec = Styler.recipe(context, v.photo, r.look, blur = false)     // too small to show a blur
                        value = Previews.render(context, v.photo, rec, 256)
                    }
                    LookChip(
                        r.look.name, shown, mine, Modifier.animateItem(), percent = r.match, best = r.look.id == bestId, favourite = r.look.favourite,
                        adapted = mine && s.recipe?.pre?.isZero == false, index = i,
                    ) { if (mine) s.showWhy(!s.why) else { h.mark(); s.choose(r.look) } }
                }
                item(key = "original") {
                    val plain by produceState<ImageBitmap?>(null, v.photo.id) { value = Previews.render(context, v.photo, Recipe(), 256) }
                    LookChip("Original", plain, s.look == null, percent = if (order.any { it.match != null }) -1 else null, index = order.size) { h.mark(); s.choose(null) }
                }
            }
            Box(Modifier.padding(horizontal = 14.dp)) { StrengthRow(if (s.look == null) 0 else s.intensity, enabled = s.look != null) { s.intensity = it } }
            s.look?.takeIf { !it.portrait.isOff }?.let { l ->
                val on = s.recipe?.portrait?.isOff == false
                BlurRow("Portrait blur", when { on -> "From ${l.name}, on this photo's subject"; s.blur == null && s.recipe != null && s.intensity > 0 -> "Off here: no face found"; else -> "Off on this photo" }, on, Modifier.padding(horizontal = 14.dp), enabled = s.intensity > 0) { s.blur = it }
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp).padding(top = if (list.isEmpty()) 0.dp else 6.dp), horizontalArrangement = Arrangement.spacedBy(AwoSpace.s4), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            AwoIconButton(R.drawable.ic_awo_share, "Share", onShare)
            AwoButton("Edit", onEdit, Modifier.weight(1f), if (list.isEmpty()) Btn.Primary else Btn.Secondary, enabled = !v.photo.isRaw, icon = R.drawable.ic_awo_tune)
            if (list.isNotEmpty() && !v.photo.isRaw) AwoButton("Save copy", { s.recipe?.let(onSave) }, Modifier.weight(1.6f), Btn.Primary, enabled = s.recipe != null && s.look != null && !v.photo.isRaw, loading = saving)
        }
    }
}

/** Why this look looks the way it does here. */
@Composable
fun WhyCard(s: ViewerLooks, modifier: Modifier = Modifier) {
    val l = s.look ?: return; val r = s.recipe ?: return; val match = s.matches[l.id]
    val online = s.online; val chosen = s.chosenBecause[l.id]
    if (!s.why || (r.pre.isZero && online == null && chosen == null)) return
    val how = online?.reason ?: r.pre.reason.takeIf { !r.pre.isZero }
    val snack = LocalSnack.current; val prefs = Prefs(LocalContext.current)
    FitCard(
        "${l.name} · ${if (online != null) "fitted online" else if (!r.pre.isZero) "adapted" else "best match"}", listOfNotNull(chosen, how).joinToString("\n"),
        "${match ?: s.intensity}%", if (match != null) "match" else "strength",
        {
            s.showWhy(false)
            if (!prefs.bool("toldFitCard")) { prefs.set("toldFitCard", true); snack(Snack("Tap the look again to bring it back")) }
        }, modifier,
    )
}

/**
 * Online smart, on the photo it would send. Only there when the user has switched it on and given a key.
 * While the preview is away the pill says so and its rim turns, so it is never sent unnoticed.
 */
@Composable
fun OnlinePill(s: ViewerLooks, modifier: Modifier = Modifier) {
    val context = LocalContext.current; val snack = LocalSnack.current; val h = LocalHaptics.current; val scope = rememberCoroutineScope()
    Prefs(context).changes.collectAsState().value
    val l = s.look
    if (!Online.ready(context) || l == null || l.id == Style.ID || s.photo?.isRaw == true) return
    val away = Online.leaving.collectAsState().value != null; val done = s.online != null
    val says = if (away) "Sending to Claude" else if (s.asking) "Making a preview" else if (done) "Fitted online" else "Fit online"
    Box(modifier.height(48.dp).clickable(remember { MutableInteractionSource() }, null, enabled = !s.asking, onClickLabel = if (done) "Go back to the phone's result" else "Send a small preview to Claude", role = Role.Button) { h.mark(); scope.launch { s.ask(snack) } }.semantics { liveRegion = LiveRegionMode.Polite }, contentAlignment = Alignment.Center) {
        Row(Modifier.height(40.dp).rim(RimKind.Card, 20.dp, state = if (s.asking) RimState.Work else RimState.Rest).glass().padding(horizontal = 15.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AwoSpace.s4)) {
            AwoIcon(if (done) R.drawable.ic_awo_check else R.drawable.ic_awo_online, 16.dp, glassInk); Text(says, style = AwoType.secondary, color = glassInk)
        }
    }
}

/** Best match first. Until there is something to go by there is no match, only favourites and your own order. */
suspend fun rank(context: Context, photo: Photo, looks: List<Look>, deep: Boolean = false): List<Ranked> =
    Ranker.rankWhy(context, photo, looks, deep).let { (order, why) -> order.mapIndexed { i, (l, m) -> Ranked(l, m, if (i == 0) why else null) } }
