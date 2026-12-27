package app.awo.ui.auto

import app.awo.ui.components.topFade
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.awo.R
import app.awo.data.AutoChoice
import app.awo.data.AutoShot
import app.awo.data.AutoStyle
import app.awo.data.Photo
import app.awo.data.Prefs
import app.awo.data.Previews
import app.awo.data.Styler
import app.awo.data.Styles
import app.awo.edit.Style
import app.awo.ui.components.ActionBar
import app.awo.ui.components.AwoButton
import app.awo.ui.components.AwoIcon
import app.awo.ui.components.AwoIconButton
import app.awo.ui.components.AwoSheet
import app.awo.ui.components.AwoSwitch
import app.awo.ui.components.BottomFade
import app.awo.ui.components.Btn
import app.awo.ui.components.Chevron
import app.awo.ui.components.FolderKind
import app.awo.ui.components.LocalHaptics
import app.awo.ui.components.LocalSnack
import app.awo.ui.components.RowGroup
import app.awo.ui.components.SettingRow
import app.awo.ui.components.SheetChip
import app.awo.ui.components.SheetHost
import app.awo.ui.components.Snack
import app.awo.ui.components.StateMessage
import app.awo.ui.components.dotGrid
import app.awo.ui.components.glass
import app.awo.ui.components.skeleton
import app.awo.ui.gallery.photoCount
import app.awo.ui.gallery.screenTop
import app.awo.ui.looks.LookChip
import app.awo.ui.looks.offeredLooks
import app.awo.ui.theme.Awo
import app.awo.ui.theme.AwoLayout
import app.awo.ui.theme.AwoNeutral
import app.awo.ui.theme.AwoRadius
import app.awo.ui.theme.AwoSpace
import app.awo.ui.theme.AwoType
import kotlinx.coroutines.launch

/** Auto-style's own settings: on or off, what new photos get, and how hard the app watches. */
@Composable
fun AutoScreen(photos: List<Photo>, onBack: () -> Unit, onReview: () -> Unit, askToNotify: () -> Unit) {
    val context = LocalContext.current; val auto = AutoStyle(context); val c = Awo.c; val h = LocalHaptics.current; val snack = LocalSnack.current
    Prefs(context).changes.collectAsState().value
    val shots by auto.shots.collectAsState()
    val looks = offeredLooks(); val own = looks.orEmpty().filter { it.id != Style.ID }; val pairs = Styles(context).examples.collectAsState().value.size
    var picking by remember { mutableStateOf(false) }
    val look = own.firstOrNull { it.id == auto.lookId }
    BackHandler(onBack = onBack)
    // Something sensible to start with, so the switch works on the first tap
    LaunchedEffect(own.isEmpty(), look == null) { if (auto.choice == AutoChoice.Look && look == null && own.isNotEmpty()) auto.choose(AutoChoice.Look, (own.firstOrNull { it.favourite } ?: own[0]).id) }
    Column(Modifier.fillMaxSize().background(c.ground).dotGrid().topFade().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = screenTop(), bottom = 60.dp), verticalArrangement = Arrangement.spacedBy(26.dp)) {
        Column {
            AwoIconButton(R.drawable.ic_awo_back, "Back", onBack)
            Text("Auto-style", style = AwoType.headline, color = c.text1, modifier = Modifier.padding(start = AwoSpace.s2, top = AwoSpace.s6))
            Text("New camera photos get a styled copy", style = AwoType.labelS, color = c.text2, modifier = Modifier.padding(start = AwoSpace.s2, top = AwoSpace.s2))
        }
        RowGroup {
            SettingRow(R.drawable.ic_awo_auto_style, "Style new photos", when { looks != null && looks.isEmpty() -> "Make a look first"; auto.on && !auto.ready -> "Waiting: choose a look below"; auto.on -> "Photos taken from now on"; else -> "Off" }, last = shots.isEmpty()) {
                AwoSwitch(auto.on, { h.toggle(it); auto.turn(it); if (it) askToNotify() }, "Auto-style", enabled = auto.on || !looks.isNullOrEmpty())
            }
            if (shots.isNotEmpty()) SettingRow(R.drawable.ic_awo_photos, "Look them over", if (shots.size == 1) "1 new photo styled" else "${shots.size} new photos styled", last = true, onClick = onReview) { Chevron() }
        }
        RowGroup("What they get") {
            Pick(R.drawable.ic_awo_looks, "One look", look?.name ?: "Choose one", auto.choice == AutoChoice.Look, own.isNotEmpty()) { h.mark(); if (auto.choice == AutoChoice.Look || look == null) picking = true; auto.choose(AutoChoice.Look) }
            Pick(R.drawable.ic_awo_best_match, "Best match", "The look that fits each photo best", auto.choice == AutoChoice.Best, own.isNotEmpty()) { h.mark(); auto.choose(AutoChoice.Best) }
            Pick(R.drawable.ic_awo_style, "My style", if (pairs >= Style.NEEDED) "Learned from $pairs pairs" else "${Style.NEEDED - pairs} more pairs and it switches on", auto.choice == AutoChoice.Style, pairs >= Style.NEEDED, last = true) { h.mark(); auto.choose(AutoChoice.Style) }
        }
        RowGroup("Watching") {
            SettingRow(R.drawable.ic_awo_eye, "Always on", "Keeps a quiet notification, so it carries on after you swipe the app away", last = true) { AwoSwitch(auto.always, { h.toggle(it); auto.setAlways(it) }, "Always on", enabled = auto.on) }
        }
        Text("Only photos from the camera. It waits while Battery Saver is on, and catches up each time you open the app.", style = AwoType.secondary, color = c.text3, modifier = Modifier.padding(horizontal = AwoSpace.s2))
    }
    if (picking) SheetHost({ picking = false }) { close ->
        val on = remember(photos) { photos.firstOrNull { it.isCamera && !it.isRaw } ?: photos.firstOrNull { !it.isRaw } }
        AwoSheet("One look", "For every new photo", action = { SheetChip(icon = R.drawable.ic_awo_close, description = "Close", onClick = close) }, contentPadding = PaddingValues(top = 14.dp, bottom = 14.dp)) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(AwoSpace.s4), contentPadding = PaddingValues(horizontal = 14.dp)) {
                items(own.sortedByDescending { it.favourite }, key = { it.id }) { l ->
                    val image by produceState<ImageBitmap?>(null, l, on) { if (on != null) value = Previews.render(context, on, Styler.recipe(context, on, l, blur = false), 256) }
                    LookChip(l.name, image, l.id == auto.lookId, favourite = l.favourite) { h.mark(); auto.choose(AutoChoice.Look, l.id); snack(Snack("New photos get ${l.name}")); close() }
                }
            }
        }
    }
}

/** A row that is one of a few choices: a ring, filled when it's the one. */
@Composable
private fun Pick(icon: Int, title: String, detail: String, on: Boolean, enabled: Boolean, last: Boolean = false, onTap: () -> Unit) = Box(Modifier.alpha(if (enabled) 1f else .45f)) {
    SettingRow(icon, title, detail, last, onClick = if (enabled) onTap else null) {
        val c = Awo.c
        Box(Modifier.size(24.dp).semantics { contentDescription = if (on) "Chosen" else "Not chosen" }.background(if (on) c.text1 else c.well, CircleShape), contentAlignment = Alignment.Center) { if (on) AwoIcon(R.drawable.ic_awo_check, 14.dp, c.ground) }
    }
}

/** What Auto-style made since the last time: keep it all, take single ones out, or undo the lot. */
@Composable
fun AutoReview(photos: List<Photo>, onBack: () -> Unit, onOpen: (Long) -> Unit) {
    val context = LocalContext.current; val auto = AutoStyle(context); val c = Awo.c; val h = LocalHaptics.current; val snack = LocalSnack.current; val scope = rememberCoroutineScope()
    val shots by auto.shots.collectAsState(); val byId = remember(photos) { photos.associateBy { it.id } }
    BackHandler(onBack = onBack)
    val names = shots.map { it.look }.distinct()
    Box(Modifier.fillMaxSize().background(c.ground).dotGrid()) {
        LazyVerticalGrid(
            GridCells.Fixed(3), Modifier.fillMaxSize().topFade(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = screenTop(), bottom = 130.dp),
            horizontalArrangement = Arrangement.spacedBy(AwoLayout.grid3Gutter), verticalArrangement = Arrangement.spacedBy(AwoLayout.grid3Gutter),
        ) {
            item(span = { GridItemSpan(3) }, key = "top") {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AwoSpace.s5)) {
                        AwoIconButton(R.drawable.ic_awo_back, "Back", onBack)
                        Text("New shots", style = AwoType.titleL, color = c.text1)
                    }
                    if (shots.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(top = AwoSpace.s5, bottom = AwoSpace.s2), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(if (names.size == 1) "Styled with ${names[0]}" else "Styled with ${names.size} looks", style = AwoType.labelS, color = c.text2, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Text("Tap to open", style = AwoType.labelS, color = c.text3)
                    }
                }
            }
            items(shots, key = { it.photo }) { s ->
                val p = byId[s.photo]
                val image by produceState<ImageBitmap?>(null, s.photo, p != null) { if (p != null) value = Previews.render(context, p, s.recipe, 512) }
                ShotTile(s, image, { onOpen(s.copy.id) }) {
                    h.mark()
                    scope.launch {
                        if (auto.remove(s)) snack(Snack("Copy removed. The original stays.", "Undo", onAction = { if (p != null) scope.launch { runCatching { auto.restore(s, p) }.onFailure { snack(Snack("The copy couldn't be made again.", error = true)) } } }))
                        else snack(Snack("That copy was already gone"))
                    }
                }
            }
        }
        if (shots.isEmpty()) StateMessage("All looked over", "New camera photos show up here after they have been styled.", Modifier.align(Alignment.Center), folder = FolderKind.Photos)
        else {
            BottomFade()
            Box(Modifier.align(Alignment.BottomCenter).padding(bottom = AwoLayout.dockBottom)) {
                ActionBar("${shots.size}", "new") {
                    AwoButton("Undo all", { h.mark(); scope.launch { val n = auto.undoAll(); snack(Snack("$n ${if (n == 1) "copy" else "copies"} removed. Originals untouched.")); onBack() } }, kind = Btn.Text, compact = true)
                    AwoButton(if (shots.size == 1) "Keep it" else "Keep all", { h.confirm(); val n = shots.size; auto.keepAll(); snack(Snack("${photoCount(n)} kept in Pictures/Awo")); onBack() }, Modifier.weight(1f), Btn.Primary, compact = true)
                }
            }
        }
    }
}

@Composable
private fun ShotTile(s: AutoShot, image: ImageBitmap?, onOpen: () -> Unit, onRemove: () -> Unit) {
    val shape = RoundedCornerShape(AwoRadius.m)
    Box(Modifier.aspectRatio(1f).clip(shape).clickable(role = Role.Button, onClickLabel = "Open", onClick = onOpen).semantics { contentDescription = "Styled with ${s.look}" }) {
        if (image == null) Box(Modifier.fillMaxSize().skeleton(shape)) else Image(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        Box(Modifier.align(Alignment.BottomStart).padding(8.dp).height(26.dp).glass().padding(horizontal = 10.dp), contentAlignment = Alignment.Center) { Text(s.look, style = AwoType.caption, color = AwoNeutral.N100, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        Box(Modifier.align(Alignment.TopEnd).size(48.dp).clickable(role = Role.Button, onClickLabel = "Remove this copy", onClick = onRemove), contentAlignment = Alignment.Center) {
            Box(Modifier.size(28.dp).background(Color.Black.copy(.5f), CircleShape), contentAlignment = Alignment.Center) { AwoIcon(R.drawable.ic_awo_close, 14.dp, AwoNeutral.N100) }
        }
    }
}
