package app.awo.ui.style

import app.awo.ui.components.topFade
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.awo.R
import app.awo.data.Photo
import app.awo.data.Previews
import app.awo.data.Styles
import app.awo.edit.Example
import app.awo.edit.Param
import app.awo.edit.Recipe
import app.awo.edit.Scene
import app.awo.edit.Style
import app.awo.ui.components.ActionBar
import app.awo.ui.components.AwoButton
import app.awo.ui.components.AwoDialog
import app.awo.ui.components.AwoIcon
import app.awo.ui.components.AwoIconButton
import app.awo.ui.components.AwoMenu
import app.awo.ui.components.AwoProgress
import app.awo.ui.components.AwoSheet
import app.awo.ui.components.BottomFade
import app.awo.ui.components.Btn
import app.awo.ui.components.FolderKind
import app.awo.ui.components.LocalHaptics
import app.awo.ui.components.LocalSnack
import app.awo.ui.components.MenuItem
import app.awo.ui.components.SheetChip
import app.awo.ui.components.SheetHost
import app.awo.ui.components.Snack
import app.awo.ui.components.StateMessage
import app.awo.ui.components.awoSurface
import app.awo.ui.components.dotGrid
import app.awo.ui.components.signed
import app.awo.ui.components.skeleton
import app.awo.ui.gallery.screenTop
import app.awo.ui.looks.sceneIcon
import app.awo.ui.theme.AWO_NAME
import app.awo.ui.theme.Awo
import app.awo.ui.theme.AwoLayout
import app.awo.ui.theme.AwoNeutral
import app.awo.ui.theme.AwoRadius
import app.awo.ui.theme.AwoSpace
import app.awo.ui.theme.AwoType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class Page { Home, Examples, Import }

/** My style: how far it has learned, what from, and how sure it is. */
@Composable
fun StyleScreen(photos: List<Photo>, onBack: () -> Unit, onExport: (String) -> Unit) {
    val context = LocalContext.current; val styles = Styles(context); val c = Awo.c; val snack = LocalSnack.current
    val examples by styles.examples.collectAsState()
    var page by remember { mutableStateOf(Page.Home) }
    var resetting by remember { mutableStateOf(false) }
    val sure by produceState<Map<Scene, Int?>>(emptyMap(), examples) { value = withContext(Dispatchers.Default) { styles.style.confidence() } }
    BackHandler { if (page == Page.Home) onBack() else page = Page.Home }
    when (page) {
        Page.Examples -> Examples(examples, photos) { page = Page.Home }
        Page.Import -> Import(photos) { page = Page.Home }
        Page.Home -> Box(Modifier.fillMaxSize().background(c.ground).dotGrid()) {
            Column(Modifier.fillMaxSize().topFade().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = screenTop(), bottom = 130.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    AwoIconButton(R.drawable.ic_awo_back, "Back", onBack)
                    if (examples.isNotEmpty()) AwoMenu(listOf(MenuItem("Save as a file", R.drawable.ic_awo_file_export) { onExport(styles.export()) }, MenuItem("Reset learning", R.drawable.ic_awo_trash, danger = true) { resetting = true })) { open -> AwoIconButton(R.drawable.ic_awo_more, "More", open) }
                }
                Text("My style", style = AwoType.headline, color = c.text1, modifier = Modifier.padding(start = AwoSpace.s2, top = AwoSpace.s6))
                Text("Learns from your before-and-after pairs", style = AwoType.labelS, color = c.text2, modifier = Modifier.padding(start = AwoSpace.s2, top = AwoSpace.s2, bottom = AwoSpace.s5))
                Collected(examples.size)
                Spacer(Modifier.height(14.dp))
                Column(Modifier.fillMaxWidth().awoSurface(RoundedCornerShape(AwoRadius.l)).padding(horizontal = 18.dp, vertical = 6.dp)) {
                    // The four from the design always show; the others appear once they have an example.
                    val rows = ALWAYS + Scene.entries.filter { it !in ALWAYS && sure[it] != null }
                    rows.forEachIndexed { i, s ->
                        val p = sure[s]
                        Row(Modifier.fillMaxWidth().height(52.dp).clearAndSetSemantics { contentDescription = "${s.label}, " + if (p == null) "no examples yet" else "$p percent sure" }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            AwoIcon(sceneIcon(s), 18.dp); Text(s.label, style = AwoType.body, color = c.text1, modifier = Modifier.weight(1f))
                            val big = if (p == null) 0 else (p + 19) / 20
                            Row(horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) { repeat(5) { k -> Canvas(Modifier.size(if (k < big) 9.dp else 6.dp)) { drawCircle(c.text1.copy(.55f), size.minDimension / 2 - .55.dp.toPx(), style = Stroke(1.1.dp.toPx())) } } }
                            Text(if (p == null) "–" else "$p%", style = AwoType.numXs, color = c.text2, textAlign = TextAlign.End, modifier = Modifier.width(38.dp))
                        }
                        if (i < rows.size - 1) Box(Modifier.fillMaxWidth().height(1.dp).background(c.text1.copy(.06f)))
                    }
                }
                Text("$AWO_NAME learns only from copies you save one by one, and everything it learns stays on this phone.", style = AwoType.secondary, color = c.text3, modifier = Modifier.padding(horizontal = AwoSpace.s2, vertical = 14.dp))
            }
            BottomFade(130.dp)
            Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 34.dp), horizontalArrangement = Arrangement.spacedBy(AwoSpace.s4)) {
                AwoButton("Import pairs", { page = Page.Import }, Modifier.weight(1f), if (examples.isEmpty()) Btn.Primary else Btn.Secondary)
                if (examples.isNotEmpty()) AwoButton("Review examples", { page = Page.Examples }, Modifier.weight(1f), Btn.Primary)
            }
        }
    }
    if (resetting) AwoDialog("Forget everything it learned?", "All ${examples.size} examples go. Your photos, copies and looks stay.", { resetting = false }) {
        AwoButton("Reset learning", { resetting = false; styles.reset(); snack(Snack("My style starts over")) }, Modifier.fillMaxWidth(), Btn.Danger)
        AwoButton("Keep it", { resetting = false }, Modifier.fillMaxWidth(), Btn.Text)
    }
}

private val ALWAYS = listOf(Scene.People, Scene.Landscape, Scene.Night, Scene.Food)

/** Pairs collected, with the journey to twenty: each hop is a batch, the ring is now, the hollow dot is the goal. */
@Composable
private fun Collected(n: Int) {
    val c = Awo.c; val still = Awo.still; val goal = Style.NEEDED
    val run = remember { Animatable(if (still) 1f else 0f) }
    LaunchedEffect(Unit) { run.animateTo(1f, tween(if (still) 0 else 900, 120)) }
    val said = if (n >= goal) "My style is on. More pairs make it surer." else if (n == goal - 1) "1 more pair and My style switches on" else "${goal - n} more pairs and My style switches on"
    Box(Modifier.fillMaxWidth().height(300.dp).awoSurface(RoundedCornerShape(AwoRadius.xl)).clearAndSetSemantics { contentDescription = "$n pairs collected. $said" }) {
        Text("Pairs collected", style = AwoType.body, color = c.text1, modifier = Modifier.padding(start = 20.dp, top = 22.dp))
        Box(Modifier.align(Alignment.TopEnd).padding(14.dp).size(48.dp).background(c.well, CircleShape), contentAlignment = Alignment.Center) { AwoIcon(R.drawable.ic_awo_style, 20.dp) }
        Text(buildAnnotatedString { append("$n"); if (n < goal) withStyle(SpanStyle(fontSize = 30.sp)) { append("/$goal") } }, style = AwoType.numDotL.copy(fontSize = 64.sp, lineHeight = 68.sp), color = c.text1, modifier = Modifier.padding(start = 20.dp, top = 58.dp))
        Text(said, style = AwoType.secondary, color = c.text2, modifier = Modifier.padding(start = 20.dp, top = 138.dp))
        val words = rememberTextMeasurer(); val small = AwoType.caption.copy(fontFamily = AwoType.numXs.fontFamily)
        Canvas(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 14.dp).height(108.dp)) {
            val base = 86.dp.toPx(); val x0 = 8.dp.toPx(); val x1 = size.width - 8.dp.toPx(); val line = Stroke(1.4.dp.toPx())
            fun x(v: Float) = x0 + (x1 - x0) * v / goal
            drawLine(c.text1.copy(.32f), Offset(0f, base), Offset(size.width, base), 1.4.dp.toPx(), StrokeCap.Round, PathEffect.dashPathEffect(floatArrayOf(1.5.dp.toPx(), 4.dp.toPx())))
            val at = n.coerceAtMost(goal)
            val marks = (listOf(0, 5, 10, 15).filter { it <= at && (at - it >= 2 || it == at) } + at + goal).distinct().sorted()
            marks.zipWithNext().forEach { (a, b) ->
                val r = (x(b.toFloat()) - x(a.toFloat())) / 2; val tall = minOf(r, 58.dp.toPx()); val box = Offset(x(a.toFloat()), base - tall)
                if (b > at) drawArc(c.text1.copy(.32f), 180f, 180f, false, box, Size(r * 2, tall * 2), style = line)
                else drawArc(c.text1, 180f, 180f * ((run.value * at - a) / (b - a)).coerceIn(0f, 1f), false, box, Size(r * 2, tall * 2), style = line)
            }
            for (m in marks) {
                val o = Offset(x(m.toFloat()), base)
                if (m == goal && at < goal) { drawCircle(c.sheet1, 5.dp.toPx(), o); drawCircle(c.text1, 5.dp.toPx(), o, style = line) } else drawCircle(c.text1, 4.dp.toPx(), o)
                if (m == at) drawCircle(c.text1, 7.dp.toPx(), o, style = Stroke(1.6.dp.toPx()))
                val t = words.measure("$m", small); drawText(t, c.text2, Offset((o.x - t.size.width / 2).coerceIn(0f, size.width - t.size.width), 94.dp.toPx()))
            }
        }
    }
}

/** One photo, before on the left and after on the right. */
@Composable
private fun SplitTile(before: ImageBitmap?, after: ImageBitmap?, label: String, modifier: Modifier, dim: Boolean = false, onTap: () -> Unit, badge: @Composable () -> Unit = {}) {
    val shape = RoundedCornerShape(AwoRadius.m)
    Box(modifier.clip(shape).clickable(role = Role.Button, onClick = onTap).semantics(mergeDescendants = true) { contentDescription = label }) {
        if (before == null || after == null) Box(Modifier.fillMaxSize().skeleton(shape))
        else {
            Image(before, null, Modifier.fillMaxSize().alpha(if (dim) .35f else 1f), contentScale = ContentScale.Crop)
            Image(after, null, Modifier.fillMaxSize().alpha(if (dim) .35f else 1f).drawWithContent { clipRect(left = size.width / 2) { this@drawWithContent.drawContent() } }, contentScale = ContentScale.Crop)
            Box(Modifier.align(Alignment.Center).width(1.5.dp).fillMaxHeight().background(Color.White.copy(.85f)))
        }
        Box(Modifier.align(Alignment.BottomEnd).padding(8.dp)) { badge() }
    }
}

@Composable
private fun Top(title: String, under: String?, onBack: () -> Unit) = Column(Modifier.padding(bottom = AwoSpace.s4)) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AwoSpace.s5)) { AwoIconButton(R.drawable.ic_awo_back, "Back", onBack); Text(title, style = AwoType.titleL, color = Awo.c.text1) }
    if (under != null) Text(under, style = AwoType.labelS, color = Awo.c.text2, modifier = Modifier.padding(start = AwoSpace.s2, top = AwoSpace.s4))
}

@Composable
private fun Examples(list: List<Example>, photos: List<Photo>, onBack: () -> Unit) {
    val context = LocalContext.current; val byId = remember(photos) { photos.associateBy { it.id } }
    var open by remember { mutableStateOf<Example?>(null) }
    LazyVerticalGrid(GridCells.Fixed(3), Modifier.fillMaxSize().background(Awo.c.ground).dotGrid().topFade(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = screenTop(), bottom = 40.dp), horizontalArrangement = Arrangement.spacedBy(AwoLayout.grid3Gutter), verticalArrangement = Arrangement.spacedBy(AwoLayout.grid3Gutter)) {
        item(span = { GridItemSpan(3) }, key = "top") { Top(if (list.size == 1) "1 example" else "${list.size} examples", "Before on the left, after on the right. Tap one to see it or take it out.", onBack) }
        items(list, key = { it.id }) { x ->
            val p = byId[x.photo]
            val two by produceState<Pair<ImageBitmap, ImageBitmap>?>(null, x.id) { if (p != null) value = both(context, p, x) }
            if (p == null) Box(Modifier.aspectRatio(1f).clip(RoundedCornerShape(AwoRadius.m)).background(Awo.c.well).clickable { open = x }, contentAlignment = Alignment.Center) { AwoIcon(R.drawable.ic_awo_image, 22.dp, Awo.c.text3) }
            else SplitTile(two?.first, two?.second, "Example from ${x.name}", Modifier.aspectRatio(1f), onTap = { open = x })
        }
    }
    LaunchedEffect(list.isEmpty()) { if (list.isEmpty()) onBack() }
    open?.let { x -> ExampleSheet(x, byId[x.photo]) { open = null } }
}

private suspend fun both(context: android.content.Context, p: Photo, x: Example, px: Int = 512): Pair<ImageBitmap, ImageBitmap>? {
    val a = Previews.render(context, p, Recipe(), px) ?: return null; val b = Previews.render(context, p, Recipe(x.edit), px) ?: return null
    return a to b
}

@Composable
private fun ExampleSheet(x: Example, p: Photo?, onClose: () -> Unit) {
    val context = LocalContext.current; val styles = Styles(context); val snack = LocalSnack.current; val h = LocalHaptics.current
    SheetHost(onClose) { close ->
        val two by produceState<Pair<ImageBitmap, ImageBitmap>?>(null, x.id) { if (p != null) value = both(context, p, x, 1280) }
        AwoSheet(x.analysis.scene.label, if (x.imported) "Edited in another app" else if (x.tweak) "You corrected an automatic result" else "Edited here", action = { SheetChip(icon = R.drawable.ic_awo_close, description = "Close", onClick = close) }) {
            if (p != null) SplitTile(two?.first, two?.second, "Before and after", Modifier.fillMaxWidth().height(220.dp), onTap = {})
            else Text("The photo was deleted or moved. Its numbers are still used.", style = AwoType.labelS, color = Awo.c.text2, modifier = Modifier.padding(horizontal = 8.dp))
            Row(Modifier.fillMaxWidth().padding(vertical = 16.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                Style.CORE.forEach { k: Param -> Column(horizontalAlignment = Alignment.CenterHorizontally) { Text(signed(x.edit[k]), style = AwoType.numS, color = Awo.c.text1); Text(k.label, style = AwoType.caption, color = Awo.c.text2) } }
            }
            AwoButton("Remove example", { h.mark(); styles.remove(x.id); snack(Snack("Example removed", "Undo", onAction = { styles.put(x) })); close() }, Modifier.fillMaxWidth(), icon = R.drawable.ic_awo_trash)
        }
    }
}

/** Pairs edited elsewhere: the app finds them, the user says which are right. */
@Composable
private fun Import(photos: List<Photo>, onBack: () -> Unit) {
    val context = LocalContext.current; val styles = Styles(context); val h = LocalHaptics.current; val snack = LocalSnack.current
    val found by produceState<List<Pair<Photo, Photo>>?>(null) { value = styles.candidates(photos) }
    var off by remember { mutableStateOf(emptySet<Long>()) }
    var done by remember { mutableStateOf<Int?>(null) }
    val list = found.orEmpty(); val going = list.filter { it.first.id !in off }
    LaunchedEffect(done != null) {
        if (done == null) return@LaunchedEffect
        var kept = 0
        for ((i, p) in going.withIndex()) { if (withContext(Dispatchers.Default) { styles.import(p.first, p.second) }) kept++; done = i + 1 }
        h.confirm(); snack(Snack(if (kept == 0) "None of those could be compared" else if (kept == 1) "Learned from 1 pair" else "Learned from $kept pairs", error = kept == 0)); onBack()
    }
    Box(Modifier.fillMaxSize().background(Awo.c.ground).dotGrid()) {
        LazyVerticalGrid(GridCells.Fixed(2), Modifier.fillMaxSize().topFade(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = screenTop(), bottom = 130.dp), horizontalArrangement = Arrangement.spacedBy(AwoLayout.grid3Gutter), verticalArrangement = Arrangement.spacedBy(AwoLayout.grid3Gutter)) {
            item(span = { GridItemSpan(2) }, key = "top") { Top("Import pairs", if (list.isEmpty()) null else "Photos you edited in other apps, matched to their originals by name and time. Tap any that are wrong.", onBack) }
            items(list, key = { it.first.id }) { (edited, original) ->
                val two by produceState<Pair<ImageBitmap, ImageBitmap>?>(null, edited.id) { val a = Previews.render(context, original, Recipe(), 512); val b = Previews.render(context, edited, Recipe(), 512); if (a != null && b != null) value = a to b }
                val on = edited.id !in off
                SplitTile(two?.first, two?.second, "${original.name} and ${edited.name}" + if (on) ", included" else ", left out", Modifier.aspectRatio(1.2f), dim = !on, onTap = { if (done == null) { h.mark(); off = if (on) off + edited.id else off - edited.id } }) {
                    Box(Modifier.size(24.dp).background(if (on) AwoNeutral.N96 else Color.Black.copy(.45f), CircleShape), contentAlignment = Alignment.Center) { if (on) AwoIcon(R.drawable.ic_awo_check, 14.dp, AwoNeutral.N5) }
                }
            }
        }
        if (found != null && list.isEmpty()) StateMessage("No pairs found", "Save an edit from another app next to its original, with a name like PXL_1234-edited, and it shows up here.", Modifier.align(BiasAlignment(0f, -.12f)), folder = FolderKind.Style)
        if (list.isNotEmpty()) {
            BottomFade()
            Box(Modifier.align(Alignment.BottomCenter).padding(bottom = AwoLayout.dockBottom)) {
                val n = done
                if (n == null) ActionBar("${going.size}", if (going.size == 1) "pair" else "pairs") { AwoButton("Learn from these", { done = 0 }, Modifier.weight(1f), Btn.Primary, compact = true, enabled = going.isNotEmpty()) }
                else ActionBar("$n/${going.size}", null, rim = app.awo.ui.components.RimState.Work) { AwoProgress(n / going.size.coerceAtLeast(1).toFloat(), Modifier.weight(1f).padding(horizontal = 14.dp)) }
            }
        }
    }
}
