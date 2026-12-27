package app.awo.ui

import androidx.compose.runtime.CompositionLocalProvider
import app.awo.ui.components.LocalMilky
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.awo.data.AutoStyle
import app.awo.data.Borrowed
import app.awo.data.Previews
import app.awo.work.AutoWork
import app.awo.ui.auto.AutoReview
import app.awo.ui.auto.AutoScreen
import app.awo.ui.auto.OrbPill
import app.awo.ui.smart.SmartScreen
import app.awo.ui.viewer.CompareLooks
import app.awo.ui.viewer.OnlinePill
import app.awo.ui.components.AwoIcon
import app.awo.ui.components.Pill
import app.awo.ui.components.RimKind
import app.awo.ui.components.awoSurface
import app.awo.ui.components.rim
import app.awo.ui.theme.Awo
import app.awo.ui.theme.AwoRadius
import app.awo.ui.theme.AwoSpace
import app.awo.ui.theme.AwoType
import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import app.awo.R
import app.awo.data.Batches
import app.awo.data.LookFiles
import app.awo.data.Photo
import app.awo.data.PhotoFilter
import app.awo.data.Prefs
import app.awo.data.Saved
import app.awo.data.Shared
import app.awo.data.Styles
import app.awo.edit.Edit
import app.awo.edit.Group
import app.awo.edit.Look
import app.awo.edit.Portrait
import app.awo.edit.Style
import app.awo.ui.batch.ApplySheet
import app.awo.ui.batch.BatchScreen
import app.awo.ui.batch.Review
import app.awo.ui.batch.ReviewScreen
import app.awo.ui.components.ActionBar
import app.awo.ui.components.AwoButton
import app.awo.ui.components.AwoIconButton
import app.awo.ui.components.BottomFade
import app.awo.ui.components.Btn
import app.awo.ui.components.Chevron
import app.awo.ui.components.Dock
import app.awo.ui.components.RowGroup
import app.awo.ui.components.SettingRow
import app.awo.ui.components.FitCard
import app.awo.ui.components.Sheets
import app.awo.ui.components.Snack
import app.awo.ui.components.SnackHost
import app.awo.ui.editor.EditorScreen
import app.awo.ui.editor.HoldPill
import app.awo.ui.gallery.GalleryModel
import app.awo.ui.gallery.GalleryScreen
import app.awo.ui.gallery.LookStack
import app.awo.ui.gallery.photoCount
import app.awo.ui.gallery.shareMany
import app.awo.ui.looks.LookDetail
import app.awo.ui.looks.LookDraft
import app.awo.ui.looks.LooksScreen
import app.awo.ui.looks.offeredLooks
import app.awo.ui.looks.SaveLookSheet
import app.awo.ui.looks.referencePhoto
import app.awo.ui.settings.SettingsScreen
import app.awo.ui.style.StyleScreen
import app.awo.ui.theme.AwoDarkScope
import app.awo.ui.theme.AwoDuration
import app.awo.ui.theme.AwoEasing
import app.awo.ui.theme.AwoLayout
import app.awo.ui.viewer.ViewerLooks
import app.awo.ui.viewer.ViewerScreen
import app.awo.ui.viewer.ViewerSheet
import app.awo.ui.viewer.WhyCard
import app.awo.edit.Recipe
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The gallery, the other three places, and everything that opens on top of them. */
@Composable
fun Home(activity: ComponentActivity, nav: Nav, model: GalleryModel, studio: Studio, prefs: Prefs, partial: Boolean, onAccess: () -> Unit) {
    val scope = rememberCoroutineScope()
    val selected by model.selected.collectAsState()
    val selecting by model.selecting.collectAsState()
    LaunchedEffect(selecting) { if (!selecting) nav.pending = null }
    val shown by model.shown.collectAsState()
    val scrubbing by model.scrubbing.collectAsState()
    val everything by model.all.collectAsState()
    val all = everything.orEmpty()
    val looks by studio.looks.list.collectAsState()
    val uses by studio.looks.uses.collectAsState()
    val batches = Batches(activity)
    val snack: (Snack) -> Unit = { nav.snack = it }

    /** A look being named: from an edit, or an existing one being renamed. */
    var naming by remember { mutableStateOf<Naming?>(null) }
    /** Photos waiting for a look, while its sheet is open. */
    var applying by remember { mutableStateOf(false) }
    /** Photos shared from another app, waiting for a look. */
    var sharing by remember { mutableStateOf<List<Photo>?>(null) }
    /** Shared photos still kept, so a batch of them can show its pictures. */
    val shared by produceState(emptyList<Photo>(), nav.tab, sharing) { value = Shared.all(activity) }

    val auto = AutoStyle(activity)
    val shots by auto.shots.collectAsState(); val styling by auto.working.collectAsState()
    /** The newest styled shot the pill has already told the user about. */
    var told by remember { mutableStateOf(prefs.long("autoTold")) }
    prefs.changes.collectAsState().value
    LaunchedEffect(Unit) { batches.wake(); AutoWork.refresh(activity) }
    // Every time the app comes back: catch up on new photos, and say it here instead of in a notification
    LifecycleResumeEffect(Unit) { AutoStyle.visible = true; AutoWork.catchUp(activity); onPauseOrDispose { AutoStyle.visible = false } }
    LaunchedEffect(nav.asked) {
        when (nav.asked) { "batch" -> { nav.stack.clear(); nav.tab = Tab.Batch }; "auto" -> { nav.stack.clear(); nav.tab = Tab.Photos; if (auto.shots.value.isNotEmpty()) nav.push(Screen.AutoReview) } }
        nav.asked = null
    }
    // Photos shared from another app: one opens in the editor, several wait for a look, as if chosen in the gallery.
    LaunchedEffect(nav.incoming) {
        val uris = nav.incoming ?: return@LaunchedEffect
        nav.bringing = true; nav.incoming = null
        scope.launch { try {
            if (uris.size > 1) snack(Snack("Bringing in ${photoCount(uris.size)}"))
            val got = Shared.take(activity, uris); val usable = got.filter { !it.isRaw }
            nav.snack = null
            if (usable.isEmpty()) { snack(if (got.isEmpty()) Snack("This couldn't be opened. Share it again, or save it to the phone first.", error = true) else Snack("RAW files aren't supported yet.")); return@launch }
            nav.stack.clear(); model.clearSelection(); nav.pending = null; nav.tab = Tab.Photos
            if (usable.size == 1) { studio.edit(usable[0], all); nav.push(Screen.Editor) } else sharing = usable
            val out = uris.size - usable.size
            if (out > 0) snack(Snack("${photoCount(out)} left out: ${if (got.size < uris.size) "couldn't be opened" else "RAW files aren't supported yet"}."))
        } finally { nav.bringing = false } }
    }
    BackHandler(enabled = nav.tab != Tab.Photos && nav.stack.isEmpty()) { nav.tab = Tab.Photos }
    BackHandler(enabled = selecting && nav.tab == Tab.Photos && nav.stack.isEmpty()) { model.clearSelection(); nav.pending = null }

    // ---- files
    var writing by remember { mutableStateOf<String?>(null) }
    val write = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(LookFiles.MIME)) { to ->
        val text = writing; writing = null
        if (to != null && text != null) scope.launch { snack(if (LookFiles.write(activity, to, text)) Snack("Saved to your files") else Snack("The file couldn't be written. Try another folder.", error = true)) }
    }
    val read = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { from ->
        if (from != null) scope.launch {
            val found = LookFiles.read(activity, from)
            if (found == null) snack(Snack("This file isn't an A\u0300wo\u0323\u0300 look, or it's damaged.", error = true))
            else { val n = studio.looks.import(found); nav.tab = Tab.Looks; snack(Snack(if (n == 1) "${found[0].name} is in your looks" else "$n looks restored")) }
        }
    }
    fun export(name: String, text: String) { writing = text; write.launch(name) }
    fun bringIn() = read.launch(arrayOf("application/json", "application/octet-stream", "text/plain"))
    // A look drafted from any picture: a film still, a screenshot, someone else's photo (Borrow)
    val borrow = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            val names = looks.orEmpty().map { it.name }.toSet()
            val name = generateSequence(1) { it + 1 }.map { if (it == 1) "From a picture" else "From a picture $it" }.first { it !in names }
            val l = Borrowed.draft(activity, uri, all, name)
            if (l == null) snack(Snack("That picture couldn't be opened.", error = true))
            else { studio.looks.put(l); nav.tab = Tab.Looks; nav.push(Screen.LookPage(l.id)); snack(Snack("Drafted from your picture. Change anything you like here.")) }
        }
    }
    fun borrowFrom() = borrow.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))

    // ---- batches
    // What waits on the answer to the notifications question: the first batch asks before it starts, not over its work
    var afterNotify by remember { mutableStateOf<(() -> Unit)?>(null) }
    val notify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { afterNotify?.invoke(); afterNotify = null }
    fun review(look: Look?, strength: Int, each: List<Look?>? = null, from: List<Photo> = shown.orEmpty().filter { it.id in selected }) {
        val picked = from.filter { !it.isRaw }
        if (picked.isEmpty()) { snack(Snack("RAW files aren't supported yet.")); return }
        if (picked.size < from.size) snack(Snack("${photoCount(from.size - picked.size)} left out: RAW files aren't supported yet."))
        studio.review = Review(picked, look, strength, each); nav.push(Screen.Review)
    }
    fun saveAll(r: Review) = scope.launch {
        val items = r.items(activity); if (items.isEmpty() || afterNotify != null) return@launch
        val start = {
            batches.start(r.title, items)
            nav.stack.clear(); studio.review = null; model.clearSelection(); nav.snack = null; nav.tab = Tab.Batch
        }
        if (ContextCompat.checkSelfPermission(activity, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED && !prefs.bool("askedToNotify")) {
            prefs.set("askedToNotify", true); afterNotify = start; notify.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else start()
    }
    fun undoAll() = scope.launch { withContext(NonCancellable) { val n = batches.undo(); snack(Snack("$n ${if (n == 1) "copy" else "copies"} removed. Originals untouched.")) } }
    fun pickPhoto(hint: String) { nav.tab = Tab.Photos; model.setFilter(PhotoFilter.Camera); snack(Snack(hint)) }
    fun openLook(l: Look) = nav.push(Screen.LookPage(l.id))

    val stack: @Composable () -> Unit = {
        val used = remember(uses) { uses.groupBy { it.lookId }.mapValues { (_, u) -> u.distinctBy { it.source }.size } }
        LookStack(looks.orEmpty(), used, prefs.activeLook, selecting, { prefs.activeLook = it.id }, ::openLook)
    }

    Crossfade(nav.tab, animationSpec = tween(AwoDuration.standard), label = "tab") { tab ->
        when (tab) {
            Tab.Photos -> GalleryScreen(
                model, partial, onAccess, onOpen = { i -> shown?.getOrNull(i)?.let { nav.push(Screen.Viewer(it.id)) } },
                titleActions = if (auto.on) { { AutoChip { nav.push(Screen.Auto) } } } else null,
                stack = if (looks.isNullOrEmpty()) null else stack,
            )
            Tab.Looks -> LooksScreen(all, ::openLook, { pickPhoto("Open a photo and tap Edit to make a look") }, ::bringIn, ::borrowFrom)
            Tab.Batch -> BatchScreen(all + shared, { nav.tab = Tab.Photos; model.startSelecting() }, { nav.tab = Tab.Photos; model.clearSelection(); model.setFilter(PhotoFilter.Edited) }, { undoAll() })
            Tab.Settings -> SettingsScreen(prefs, { export("awo-looks.awo.json", Look.writeAll(looks.orEmpty())) }, ::bringIn, { nav.tab = Tab.Photos; model.setFilter(PhotoFilter.Edited) }) {
                val n = Styles(activity).examples.collectAsState().value.size
                RowGroup("Learning") { SettingRow(R.drawable.ic_awo_style, "My style", if (n >= Style.NEEDED) "On · learned from $n pairs" else "$n of ${Style.NEEDED} pairs", last = true, onClick = { nav.push(Screen.MyStyle) }) { Chevron() } }
                RowGroup("Automatic") {
                    SettingRow(R.drawable.ic_awo_auto_style, "Auto-style", if (auto.on) "On · new camera photos get a styled copy" else "Off", onClick = { nav.push(Screen.Auto) }) { Chevron() }
                    SettingRow(R.drawable.ic_awo_chip, "Smart modes", listOfNotNull(if (prefs.nano) "Gemini Nano" else null, if (prefs.online) "online" else null).joinToString(" and ").ifEmpty { "Off" }.replaceFirstChar { it.uppercase() }, last = true, onClick = { nav.push(Screen.Smart) }) { Chevron() }
                }
            }
        }
    }

    // The dock, or the selection bar while selecting: never both.
    Box(Modifier.fillMaxSize()) {
        val choosing = selecting && nav.tab == Tab.Photos
        // A sheet opened in one of the four places comes up under the dock, so the dock and its fade step aside for it
        val sheet = Sheets.open > 0
        AnimatedVisibility(!scrubbing && !sheet, enter = fadeIn(tween(AwoDuration.standard)), exit = fadeOut(tween(AwoDuration.quick))) { Box(Modifier.fillMaxSize()) { BottomFade() } }
        val enter = slideInVertically(tween(AwoDuration.standard, easing = AwoEasing.decelerate)) { it } + fadeIn(tween(AwoDuration.standard))
        val exit = slideOutVertically(tween(AwoDuration.quick, easing = AwoEasing.accelerate)) { it } + fadeOut(tween(AwoDuration.quick))
        AnimatedVisibility(!choosing && !scrubbing && !sheet, Modifier.align(Alignment.BottomCenter).padding(bottom = AwoLayout.dockBottom), enter = enter, exit = exit) {
            Dock(Tab.entries.map { it.item }, nav.tab.ordinal, { nav.tab = Tab.entries[it] })
        }
        AnimatedVisibility(choosing, Modifier.align(Alignment.BottomCenter).padding(bottom = AwoLayout.dockBottom), enter = enter, exit = exit) {
            ActionBar("${selected.size}", null) {
                AwoButton("Clear", { model.clearSelection(); nav.pending = null }, kind = Btn.Text, compact = true)
                AwoIconButton(R.drawable.ic_awo_share, "Share", { shareMany(activity, shown.orEmpty().filter { it.id in selected }.map { it.uri }) }, enabled = selected.isNotEmpty())
                AwoButton(nav.pending?.let { studio.looks.get(it)?.name }?.let { "Apply $it" } ?: "Apply look", {
                    // The look stays chosen until the selection ends, so coming back from the review keeps it
                    val l = studio.looks.get(nav.pending)
                    if (l != null) review(l, l.intensity) else applying = true
                }, Modifier.weight(1f), Btn.Primary, compact = true, enabled = selected.isNotEmpty())
            }
        }
    }

    // Auto-style's passing message, above the dock
    val newest = shots.firstOrNull()
    if (nav.tab == Tab.Photos && nav.stack.isEmpty() && !selecting && !scrubbing && nav.snack == null && (styling != null || (newest != null && newest.at > told))) {
        val face by produceState<ImageBitmap?>(null, newest?.photo, all.isEmpty()) { val p = all.firstOrNull { it.id == newest?.photo } ?: all.firstOrNull { it.isCamera && !it.isRaw }; if (p != null) value = Previews.render(activity, p, newest?.recipe ?: Recipe(), 256) }
        val names = shots.map { it.look }.distinct()
        val seen = { newest?.let { prefs.set("autoTold", it.at); told = it.at }; Unit }
        Box(Modifier.fillMaxSize()) {
            OrbPill(
                "Auto-style" + if (names.size == 1) " · ${names[0]}" else "", styling?.let { (i, n) -> "Styling $i of $n" } ?: if (shots.size == 1) "1 new photo styled" else "${shots.size} new photos styled", face, styling != null,
                Modifier.align(Alignment.BottomCenter).padding(horizontal = 16.dp).padding(bottom = AwoLayout.dockBottom + 66.dp + 24.dp), action = if (styling == null) "Review" else null,
                onAction = { seen(); nav.push(Screen.AutoReview) }, onGone = seen,
            )
        }
    }

    // ---- what opens on top
    // A copy just saved. The screen's own lists catch up with the library a moment after it reloads, and a viewer opened
    // in between starts on another photo: it opens once they hold the copy, on the whole library, whatever the filter.
    // [replacing]: the viewer of the copy this one replaced, swapped for the new one as it opens, so nothing flashes between.
    fun openCopy(saved: Saved, replacing: Long? = null) {
        scope.launch {
            if (model.all.value.orEmpty().none { it.id == saved.id }) suspendCancellableCoroutine<Unit> { c -> model.reload { c.resume(Unit) } }
            withTimeoutOrNull(1500) { snapshotFlow { everything.orEmpty().any { it.id == saved.id } }.first { it } }
            if (replacing != null) nav.stack.removeAll { it is Screen.Viewer && it.id == replacing }
            nav.push(Screen.Viewer(saved.id, whole = true))
        }
    }
    val view: (Saved) -> Unit = { openCopy(it) }
    for (screen in nav.stack) when (screen) {
        is Screen.Viewer -> key(screen) {
            val list = if (screen.whole) all else shown.orEmpty().let { l -> if (l.any { it.id == screen.id }) l else all }
            val start = remember { list.indexOfFirst { it.id == screen.id }.coerceAtLeast(0) }
            val v = remember { ViewerLooks(activity) { prefs.keepLook } }
            LaunchedEffect(v) { try { snapshotFlow { listOf(v.photo, v.look, v.intensity, v.online, v.blur, v.depths) }.collectLatest { v.draw() } } finally { withContext(NonCancellable) { v.close() } } }
            ViewerScreen(
                list, start, { model.tileBounds[it] }, onClose = { nav.stack.remove(screen) }, onPage = v::turnTo, styled = if (v.holding || v.look == null) null else v.image, styledFor = v.imageFor, onPress = { v.holding = it },
                overPhoto = { _ ->
                    if (v.look != null) {
                        // The lower part of the photo has its own brightness, so the glass there stays dark, as in the editor
                        CompositionLocalProvider(LocalMilky provides false) {
                            WhyCard(v, Modifier.align(Alignment.BottomCenter).padding(start = 16.dp, end = 16.dp, bottom = 80.dp))
                            HoldPill(Modifier.align(Alignment.BottomStart).padding(start = 16.dp, bottom = 26.dp)) { v.holding = it }
                            OnlinePill(v, Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 26.dp))
                        }
                    }
                },
            ) { scopeOf ->
                ViewerSheet(
                    v, scopeOf, studio.saving == scopeOf.photo.id,
                    // A copy goes back to its original to be edited again; a shared photo's original is kept a week.
                    onNewLook = { studio.edit(scopeOf.photo, all + shared); nav.push(Screen.Editor) },
                    onEdit = { studio.edit(scopeOf.photo, all + shared, v.recipe ?: Recipe(), v.look); nav.push(Screen.Editor) },
                    onSave = { r -> studio.save(scopeOf.photo, r, snack, view) },
                    onShare = { shareMany(activity, listOf(scopeOf.photo.uri)) },
                )
            }
            val comparing = v.photo
            if (v.comparing && comparing != null) CompareLooks(comparing, offeredLooks().orEmpty(), v.matches, onClose = { v.comparing = false }) { l -> v.choose(l); v.comparing = false }
        }
        Screen.Editor -> studio.session?.let { s ->
            val close = { nav.pop(); studio.closeEditor() }
            val back = studio.reviewAt
            val target = studio.valuesOf
            EditorScreen(
                s, prefs.histogram, studio.saving == s.photo.id, onClose = close,
                onSave = {
                    when {
                        back != null -> { studio.review?.let { r -> r.choices[back] = r.choices[back].copy(own = s.recipe) }; close() }
                        target != null -> { studio.updateLook(target, s.recipe.edit, s.recipe.portrait, s.photo, snack); close() }
                        else -> studio.over.let { was ->
                            studio.save(s.photo, s.recipe, snack, view, was) { done ->
                                close()
                                // The copy that was open is in the trash now: its viewer moves to the one that replaced it
                                if (was != null && nav.stack.any { it is Screen.Viewer && it.id == was.id }) openCopy(done, replacing = was.id)
                            }
                        }
                    }
                },
                onSaveLook = { leaving -> naming = Naming(s.recipe.edit, null, studio.from, leaving, s.recipe.portrait, everywhere = s.subject == null) }, saveLabel = if (back != null) "Use this" else if (target != null) "Update look" else if (studio.over != null) "Update copy" else "Save copy",
                fresh = back == null && target == null && studio.over == null, parts = target == null,
                card = { val r = s.recipe; if (!r.pre.isZero && prefs.fitCard) FitCard("${r.lookName ?: "Look"} · adapted", r.pre.reason, "${r.intensity}%", "strength", { prefs.fitCard = false }) },
            )
        }
        is Screen.LookPage -> studio.looks.get(screen.id).let { l ->
            looks                                                             // read here, so the page follows every change
            if (l == null) LaunchedEffect(Unit) { nav.stack.remove(screen) } else key(screen) {
                BackHandler { nav.pop() }
                LookDetail(
                    l, all, onBack = nav::pop,
                    onEdit = { referencePhoto(l, all)?.let { p -> studio.editLook(l, p); nav.push(Screen.Editor) } },
                    onApply = { nav.stack.clear(); nav.tab = Tab.Photos; nav.pending = l.id; model.startSelecting() },
                    onRename = { naming = Naming(l.edit, l, null) },
                    onDuplicate = { val d = studio.looks.duplicate(l); nav.pop(); snack(Snack("${d.name} added", "Undo", onAction = { studio.looks.delete(d.id) })) },
                    onExport = { export(LookFiles.fileName(l), l.toJson().toString(2)) },
                    onReference = { nav.choosing = l.id },
                    onDelete = { nav.pop(); studio.looks.delete(l.id); snack(Snack("${l.name} deleted", "Undo", onAction = { studio.looks.put(l); snack(Snack("${l.name} is back")) })) },
                )
            }
        }
        Screen.Smart -> SmartScreen(nav::pop)
        Screen.Auto -> AutoScreen(all, nav::pop, { nav.push(Screen.AutoReview) }) { if (ContextCompat.checkSelfPermission(activity, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) notify.launch(Manifest.permission.POST_NOTIFICATIONS) }
        Screen.AutoReview -> AutoReview(all, nav::pop) { id -> nav.push(Screen.Viewer(id)) }
        Screen.MyStyle -> StyleScreen(all, nav::pop) { export("awo-style.json", it) }
        Screen.Review -> studio.review?.let { r ->
            BackHandler { nav.pop() }
            ReviewScreen(r, nav::pop, { i -> studio.editInReview(i, activity) { nav.push(Screen.Editor) } }, { saveAll(r) })
        }
    }

    nav.choosing?.let { id -> PhotoChooser(all.filter { !it.isRaw && !it.isAwoCopy }, { nav.choosing = null }) { p -> studio.looks.get(id)?.let { studio.looks.put(it.copy(photoId = p.id, portrait = it.portrait.anywhere)) }; nav.choosing = null } }

    if (applying) ApplySheet(shown.orEmpty().filter { it.id in selected }, true, { applying = false }, { shown.orEmpty().firstOrNull { it.id in selected && !it.isRaw }?.let { studio.edit(it, all); nav.push(Screen.Editor) } }) { l, s, each -> review(l, s, each) }
    sharing?.let { list -> ApplySheet(list, true, { sharing = null }, { studio.edit(list[0], all); nav.push(Screen.Editor) }) { l, s, each -> review(l, s, each, list) } }

    // A look saved from the editor keeps the editor's changes, so closing it no longer asks
    fun kept(n: Naming, blur: Boolean) { if (n.renaming == null && nav.stack.lastOrNull() == Screen.Editor) studio.session?.keep(blur || n.leaving) }
    naming?.let { n ->
        val scopeFor: @Composable (@Composable () -> Unit) -> Unit = if (nav.stack.lastOrNull() == Screen.Editor) { c -> AwoDarkScope(c) } else { c -> c() }
        scopeFor {
            SaveLookSheet(
                n.edit, if (n.renaming != null) "Rename and tag" else "Save as a look",
                n.renaming?.let { LookDraft(it.name, it.groups, it.scenes) } ?: LookDraft("", Group.entries.filter { n.edit.changed(it) > 0 }.toSet(), emptySet(), blur = !n.portrait.isOff, everywhere = n.everywhere),
                taken = { name -> looks.orEmpty().any { it.id != n.renaming?.id && it.name.equals(name, ignoreCase = true) } },
                onClose = {
                    naming = null
                    // Asked for from "Keep your changes?": once the look is saved, the editor closes as asked
                    if (n.leaving && studio.session?.dirty == false && nav.stack.lastOrNull() == Screen.Editor) { nav.pop(); studio.closeEditor() }
                },
                replace = n.from?.name, onReplace = { blur -> n.from?.let { studio.updateLook(it, n.edit, n.portrait.takeIf { p -> blur && !p.isOff }, studio.session?.photo, snack) }; kept(n, blur) }, groupsToo = n.renaming == null, portrait = n.portrait, parts = n.renaming == null && studio.session?.recipe?.parts?.isOff == false,
            ) { d ->
                if (n.renaming != null) studio.looks.put(n.renaming.copy(name = d.name, scenes = d.scenes, updated = System.currentTimeMillis()))
                else { val l = studio.addLook(n.edit, d, studio.session?.photo, studio.session?.recipe?.intensity ?: 100, n.portrait, snack); prefs.activeLook = l.id; kept(n, d.blur) }
            }
        }
    }

    Box(Modifier.fillMaxSize().navigationBarsPadding()) { SnackHost(nav.snack, { nav.snack = null }, Modifier.align(Alignment.BottomCenter).padding(bottom = 92.dp)) }
}

/** "Auto On", beside the gallery's title while Auto-style is running. */
@Composable
private fun AutoChip(onTap: () -> Unit) = Row(
    Modifier.height(48.dp).clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Auto-style settings", role = Role.Button, onClick = onTap).semantics(mergeDescendants = true) {},
    verticalAlignment = Alignment.CenterVertically,
) {
    Row(Modifier.height(44.dp).rim(RimKind.Card, AwoRadius.full).awoSurface(Pill).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AwoSpace.s3)) {
        AwoIcon(R.drawable.ic_awo_auto_style, 16.dp); Text("Auto", style = AwoType.labelS, color = Awo.c.text2); Text("On", style = AwoType.labelS, color = Awo.c.text1)
    }
}

/** [leaving]: asked for from the editor's "Keep your changes?", so the editor closes once the look is saved. */
private data class Naming(val edit: Edit, val renaming: Look?, val from: Look?, val leaving: Boolean = false, val portrait: Portrait = Portrait(), val everywhere: Boolean = false)
