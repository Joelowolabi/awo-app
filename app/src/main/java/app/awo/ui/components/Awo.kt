package app.awo.ui.components

import androidx.compose.ui.geometry.Size
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.statusBars
import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import app.awo.R
import app.awo.ui.theme.Awo
import app.awo.ui.theme.AwoDark
import app.awo.ui.theme.AwoDuration
import app.awo.ui.theme.AwoNeutral
import app.awo.ui.theme.AwoRadius
import app.awo.ui.theme.AwoSpace
import app.awo.ui.theme.AwoState
import app.awo.ui.theme.AwoType

@Composable
fun AwoIcon(@DrawableRes icon: Int, size: Dp = 20.dp, tint: Color = Awo.c.text1, modifier: Modifier = Modifier) =
    Icon(painterResource(icon), contentDescription = null, tint = tint, modifier = modifier.size(size))

/** Press (scale 0.97, 10 % wash), focus ring and disabled opacity, shared by every control. */
@Composable
fun Modifier.awoPress(source: MutableInteractionSource, enabled: Boolean = true, shape: androidx.compose.ui.graphics.Shape = Pill): Modifier {
    val pressed by source.collectIsPressedAsState()
    val focused by source.collectIsFocusedAsState()
    val s by animateFloatAsState(if (pressed && enabled) AwoState.pressScale else 1f, tween(AwoDuration.instant), label = "press")
    val wash = Awo.c.press
    return this
        .graphicsLayer { scaleX = s; scaleY = s }
        .alpha(if (enabled) 1f else AwoState.disabledOpacity)
        .then(if (focused) Modifier.border(2.dp, Awo.c.text1, shape) else Modifier)
        .drawWithContent { drawContent(); if (pressed && enabled) { val o = shape.createOutline(size, layoutDirection, this); drawOutlineCompat(o, wash) } }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawOutlineCompat(o: androidx.compose.ui.graphics.Outline, c: Color) = when (o) {
    is androidx.compose.ui.graphics.Outline.Rectangle -> drawRect(c)
    is androidx.compose.ui.graphics.Outline.Rounded -> drawPath(androidx.compose.ui.graphics.Path().apply { addRoundRect(o.roundRect) }, c)
    is androidx.compose.ui.graphics.Outline.Generic -> drawPath(o.path, c)
}

enum class Btn { Primary, Secondary, Glass, Text, Danger }

/** One button for every weight. [compact] is the 48 dp version used in bars and sheets. */
@Composable
fun AwoButton(
    label: String, onClick: () -> Unit, modifier: Modifier = Modifier, kind: Btn = Btn.Secondary,
    compact: Boolean = false, enabled: Boolean = true, loading: Boolean = false, @DrawableRes icon: Int? = null,
    ink: Color? = null,
) {
    val source = remember { MutableInteractionSource() }
    val c = Awo.c
    val flat = kind == Btn.Text || kind == Btn.Danger
    val fg = ink ?: when (kind) { Btn.Primary -> c.onPrimary; Btn.Danger -> c.errorText; Btn.Glass -> glassInk; else -> c.text1 }
    val style = (if (compact) AwoType.body else AwoType.label).copy(fontWeight = if (kind == Btn.Primary) AwoType.label.fontWeight else AwoType.body.fontWeight)
    Row(
        modifier
            .awoPress(source, enabled)
            .then(if (kind == Btn.Primary && enabled) Modifier.glow(if (c.isLight) Color.Black.copy(.18f) else Color.White.copy(.12f), 28.dp, 10.dp) else Modifier)
            .height(if (flat || compact) 48.dp else 54.dp)
            .then(
                when (kind) {
                    Btn.Primary -> Modifier.clip(Pill).background(c.primary)
                    Btn.Secondary -> Modifier.awoSurface(Pill, edge = c.edgeButton)
                    Btn.Glass -> Modifier.glass(Pill)
                    else -> Modifier.clip(Pill)
                },
            )
            .clickable(source, null, enabled && !loading, role = Role.Button, onClick = onClick)
            .padding(horizontal = if (flat) 14.dp else if (compact) 18.dp else 24.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AwoSpace.s4, Alignment.CenterHorizontally),
    ) {
        if (loading) CircularProgressIndicator(Modifier.size(18.dp), color = fg, trackColor = fg.copy(alpha = .25f), strokeWidth = 2.dp)
        else if (icon != null) AwoIcon(icon, 18.dp, fg)
        Text(label, style = style, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Round icon button, 48 dp. [label] is what TalkBack says. */
@Composable
fun AwoIconButton(
    @DrawableRes icon: Int, label: String, onClick: () -> Unit, modifier: Modifier = Modifier,
    kind: Btn = Btn.Secondary, enabled: Boolean = true, iconSize: Dp = 20.dp, badge: Int = 0,
) {
    val source = remember { MutableInteractionSource() }
    val c = Awo.c
    Box(modifier.size(48.dp)) {
        Box(
            Modifier
                .size(48.dp)
                .awoPress(source, enabled, CircleShape)
                .then(
                    when (kind) {
                        Btn.Primary -> Modifier.clip(CircleShape).background(c.primary)
                        Btn.Secondary -> Modifier.awoSurface(CircleShape)
                        Btn.Glass -> Modifier.glass(CircleShape)
                        else -> Modifier.clip(CircleShape)
                    },
                )
                .clickable(source, null, enabled, label, Role.Button, onClick)
                .semantics { contentDescription = label },
            contentAlignment = Alignment.Center,
        ) { AwoIcon(icon, iconSize, when (kind) { Btn.Primary -> c.onPrimary; Btn.Glass -> glassInk; else -> c.text1 }) }
        if (badge > 0) Box(
            Modifier.align(Alignment.TopEnd).offset(2.dp, (-3).dp).defaultMinSize(20.dp, 20.dp).clip(Pill).background(AwoDark.error).padding(horizontal = 5.dp),
            contentAlignment = Alignment.Center,
        ) { Text("$badge", style = AwoType.caption, color = Color.White) }
    }
}

/** Filter chip: the label small on top, the count under it. 52 dp. */
@Composable
fun FilterChip(label: String, count: String, selected: Boolean, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val c = Awo.c
    Column(
        Modifier
            .awoPress(source)
            .height(52.dp)
            .then(if (selected) Modifier.clip(Pill).background(c.selected) else Modifier.awoSurface())
            .selectable(selected, source, null, role = Role.Tab, onClick = onClick)
            .semantics { contentDescription = "$label, $count photos" }
            .padding(horizontal = AwoSpace.s7),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(label, style = AwoType.caption, color = if (selected) c.onSelected2 else c.text2)
        Text(count, style = AwoType.body.copy(lineHeight = AwoType.secondary.lineHeight), color = if (selected) c.onSelected else c.text1)
    }
}

/** Tool-group chip in the editor, with the number of changed tools. 46 dp. */
@Composable
fun ToolChip(label: String, changed: Int, selected: Boolean, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val c = Awo.c
    Row(
        Modifier
            .awoPress(source)
            .then(if (selected) Modifier.glow(Color.White.copy(.12f), 18.dp, 6.dp) else Modifier)
            .height(46.dp)
            .then(if (selected) Modifier.clip(Pill).background(c.selected) else Modifier.awoSurface())
            .selectable(selected, source, null, role = Role.Tab, onClick = onClick)
            .semantics { contentDescription = if (changed > 0) "$label, $changed changed" else label }
            .padding(horizontal = AwoSpace.s6),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AwoSpace.s5),
    ) {
        Text(label, style = AwoType.labelS.copy(fontWeight = if (selected) AwoType.label.fontWeight else AwoType.labelS.fontWeight), color = if (selected) c.onSelected else AwoNeutral.N81)
        if (changed > 0) Text("$changed", style = AwoType.numXs.copy(fontSize = AwoType.labelS.fontSize, lineHeight = AwoType.labelS.lineHeight), color = if (selected) AwoNeutral.N39 else c.text3)
    }
}

/** Small raised chip used on sheets: 40 dp, text, icon, or both. */
@Composable
fun SheetChip(
    label: String? = null, @DrawableRes icon: Int? = null, selected: Boolean = false, description: String? = null,
    enabled: Boolean = true, modifier: Modifier = Modifier, 
    /** A small colour in front of the label; only where the label names a colour. */
    dot: Color? = null,
    /** The white "changed" dot after the label. */
    marked: Boolean = false,
    /** A small arrow at the end: it opens a menu to choose from. */
    menu: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    val source = remember { MutableInteractionSource() }
    val c = Awo.c
    val fg = if (selected) c.onSelected else c.text1
    Box(modifier.heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
        Row(
            Modifier
                .awoPress(source, enabled)
                .glow(if (selected && !c.isLight) Color.White.copy(.12f) else Color.Black.copy(.25f), 12.dp, 4.dp)
                .height(40.dp)
                .defaultMinSize(minWidth = 40.dp)
                .clip(Pill).background(if (selected) c.selected else c.raised)
                .then(if (c.isLight && !selected) Modifier.border(1.dp, c.line, Pill) else Modifier)
                .then(if (onClick != null) Modifier.clickable(source, null, enabled, description ?: label, Role.Button, onClick) else Modifier)
                .then(if (description != null) Modifier.semantics { contentDescription = description } else Modifier)
                .padding(horizontal = if (label == null) 11.dp else if (selected) 18.dp else 15.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AwoSpace.s3, Alignment.CenterHorizontally),
        ) {
            if (icon != null) AwoIcon(icon, if (label == null) 18.dp else 16.dp, fg)
            if (dot != null) Box(Modifier.size(8.dp).clip(CircleShape).background(dot))
            if (label != null) Text(label, style = AwoType.labelS.copy(fontWeight = if (selected) AwoType.label.fontWeight else AwoType.labelS.fontWeight), color = fg, maxLines = 1)
            if (marked) Box(Modifier.size(6.dp).clip(CircleShape).background(fg))
            if (menu) AwoIcon(R.drawable.ic_awo_chevdown, 14.dp, if (selected) fg else c.text2)
        }
    }
}

@Composable
fun AwoSwitch(checked: Boolean, onChange: (Boolean) -> Unit, label: String, enabled: Boolean = true) {
    val c = Awo.c; val h = LocalHaptics.current
    val x by animateDpAsState(if (checked) 24.dp else 8.dp, tween(AwoDuration.quick), label = "knob")
    val d by animateDpAsState(if (checked) 24.dp else 16.dp, tween(AwoDuration.quick), label = "size")
    val track by animateColorAsState(if (checked) c.selected else if (c.isLight) AwoLightTrack else AwoNeutral.N23, tween(AwoDuration.quick), label = "track")
    Box(
        Modifier.size(52.dp, 48.dp).toggleable(checked, remember { MutableInteractionSource() }, null, enabled, Role.Switch) { h.toggle(it); onChange(it) }
            .semantics { contentDescription = label }.alpha(if (enabled) 1f else AwoState.disabledOpacity),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(Modifier.size(52.dp, 32.dp).clip(Pill).background(track).then(if (checked) Modifier else Modifier.border(1.5.dp, if (c.isLight) AwoNeutral.N59 else AwoNeutral.N46, Pill)))
        Box(Modifier.offset(x = x).size(d).clip(CircleShape).background(if (checked) c.onSelected else if (c.isLight) c.text3 else AwoNeutral.N69))
    }
}
private val AwoLightTrack = app.awo.ui.theme.AwoLight.sheet3

/** A group of settings rows: one rounded surface with hairlines between rows. */
@Composable
fun RowGroup(title: String? = null, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth()) {
        if (title != null) Text(title, style = AwoType.secondary, color = Awo.c.text2, modifier = Modifier.padding(start = AwoSpace.s2, bottom = AwoSpace.s4))
        Column(Modifier.fillMaxWidth().awoSurface(RoundedCornerShape(AwoRadius.l)), content = content)
    }
}

@Composable
fun SettingRow(
    @DrawableRes icon: Int?, title: String, detail: String? = null, last: Boolean = false, onClick: (() -> Unit)? = null,
    danger: Boolean = false, trailing: (@Composable () -> Unit)? = null,
) {
    val c = Awo.c
    Column(Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 18.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            if (icon != null) Box(Modifier.size(36.dp).clip(RoundedCornerShape(AwoRadius.s)).background(c.well), contentAlignment = Alignment.Center) {
                AwoIcon(icon, 19.dp, if (danger) c.errorText else if (c.isLight) c.text1 else AwoNeutral.N91)
            }
            Column(Modifier.weight(1f)) {
                Text(title, style = AwoType.body, color = if (danger) c.errorText else c.text1)
                if (detail != null) Text(detail, style = AwoType.secondary, color = c.text2)
            }
            trailing?.invoke()
        }
        if (!last) Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
    }
}

@Composable
fun Chevron() = AwoIcon(R.drawable.ic_awo_chev, 18.dp, Awo.c.text3)

/** Text field: 54 dp, the label above, help or error under it. */
@Composable
fun AwoField(
    value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier, placeholder: String = "",
    help: String? = null, error: String? = null, onDone: () -> Unit = {}, transform: VisualTransformation = VisualTransformation.None,
    capitalise: Boolean = true, secret: Boolean = false,
) {
    val c = Awo.c
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(AwoSpace.s3)) {
        Text(label, style = AwoType.secondary, color = c.text2, modifier = Modifier.padding(start = 18.dp))
        BasicTextField(
            value, onChange, singleLine = true, interactionSource = source,
            textStyle = AwoType.label.copy(color = c.text1, fontWeight = AwoType.body.fontWeight), cursorBrush = SolidColor(c.text1),
            keyboardOptions = KeyboardOptions(capitalization = if (capitalise) KeyboardCapitalization.Sentences else KeyboardCapitalization.None, autoCorrectEnabled = !secret, keyboardType = if (secret) KeyboardType.Password else KeyboardType.Text, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { onDone() }), visualTransformation = transform,
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = label },
            decorationBox = { field ->
                Box(
                    Modifier.fillMaxWidth().height(54.dp).clip(RoundedCornerShape(AwoRadius.m)).background(if (c.isLight) c.sheet2 else AwoNeutral.N9)
                        .border(if (focused || error != null) 1.5.dp else 1.dp, if (error != null) c.error else if (focused) c.text1 else c.lineStrong, RoundedCornerShape(AwoRadius.m))
                        .padding(horizontal = 18.dp),
                    contentAlignment = Alignment.CenterStart,
                ) { if (value.isEmpty()) Text(placeholder, style = AwoType.label.copy(fontWeight = AwoType.body.fontWeight), color = c.text3); field() }
            },
        )
        (error ?: help)?.let { Text(it, style = AwoType.caption, color = if (error != null) c.errorText else c.text2, modifier = Modifier.padding(start = 18.dp)) }
    }
}

/** A question that needs an answer. The actions stack when there are more than two. */
@Composable
fun AwoDialog(title: String, body: String?, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        val c = Awo.c
        Column(
            Modifier.width(340.dp).clip(RoundedCornerShape(AwoRadius.xl)).background(c.sheet1).border(1.dp, if (c.isLight) c.line else Color.White.copy(.10f), RoundedCornerShape(AwoRadius.xl))
                .padding(PaddingValues(22.dp, 24.dp, 22.dp, 18.dp)),
        ) {
            Text(title, style = AwoType.titleL, color = c.text1)
            if (body != null) Text(body, style = AwoType.labelS.copy(lineHeight = AwoType.body.lineHeight), color = c.text2, modifier = Modifier.padding(top = AwoSpace.s4))
            Spacer(Modifier.height(AwoSpace.s7))
            content()
        }
    }
}

@Composable
fun AwoProgress(fraction: Float, modifier: Modifier = Modifier) {
    val f by animateFloatAsState(fraction.coerceIn(0f, 1f), tween(AwoDuration.standard), label = "progress")
    val c = Awo.c
    Box(modifier.fillMaxWidth().height(6.dp).clip(Pill).background(if (c.isLight) c.line else AwoNeutral.N23)) {
        Box(Modifier.fillMaxWidth(f).height(6.dp).clip(Pill).background(c.selected))
    }
}

/** Empty, error and permission states: the folder says where, the words say what, one button says what next. */
@Composable
fun StateMessage(
    title: String, body: String, modifier: Modifier = Modifier, folder: FolderKind? = null, count: String? = null, folderLabel: String? = null,
    action: String? = null, primary: Boolean = false, second: String? = null, onSecond: () -> Unit = {}, onAction: () -> Unit = {},
) {
    Column(modifier.padding(horizontal = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (folder != null) { GlassFolder(folder, count, folderLabel); Spacer(Modifier.height(AwoSpace.s4)) }
        Text(title, style = AwoType.titleL, color = Awo.c.text1, textAlign = TextAlign.Center)
        Text(body, style = AwoType.labelS.copy(lineHeight = AwoType.body.lineHeight), color = Awo.c.text2, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 10.dp).width(290.dp))
        if (action != null) AwoButton(action, onAction, Modifier.padding(top = AwoSpace.s7), if (primary) Btn.Primary else Btn.Secondary, compact = true)
        if (second != null) AwoButton(second, onSecond, Modifier.padding(top = AwoSpace.s2), Btn.Text)
    }
}

/** The screen's name with its actions on the right: 58 dp from the top, 30 sp. */
@Composable
fun ScreenTitle(title: String, modifier: Modifier = Modifier, actions: @Composable () -> Unit = {}) {
    Row(modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = AwoType.headline, color = Awo.c.text1, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(horizontalArrangement = Arrangement.spacedBy(AwoSpace.s4)) { actions() }
    }
}

/** Scrolled content fades out under the clock. Part of the page itself, so a sheet's shade covers it like everything else. */
@Composable
fun Modifier.topFade(): Modifier {
    val g = Awo.c.ground; val h = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 8.dp
    return drawWithContent { drawContent(); drawRect(Brush.verticalGradient(0f to g, .7f to g.copy(alpha = .92f), 1f to g.copy(alpha = 0f), endY = h.toPx()), size = Size(size.width, h.toPx())) }
}

@Composable
fun BoxScope.BottomFade(height: Dp = 150.dp) {
    val g = Awo.c.ground
    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(height).background(androidx.compose.ui.graphics.Brush.verticalGradient(0f to g.copy(alpha = 0f), .72f to g)))
}
