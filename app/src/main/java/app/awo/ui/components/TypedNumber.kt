package app.awo.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp

/**
 * A value you can also type: tap the number and it turns into a
 * field with the number keyboard and the old value selected. Done, or closing the keyboard, sets it, held to [range];
 * an empty or unreadable entry leaves the value as it was. The number keeps its own type and colour, with a thin line
 * under it while it is being typed.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TypedNumber(
    value: Int, range: IntRange, shown: String, style: TextStyle, color: Color, label: String,
    onSet: (Int) -> Unit, modifier: Modifier = Modifier,
) {
    val h = LocalHaptics.current
    var typing by remember { mutableStateOf(false) }
    if (!typing) {
        Text(
            shown, style = style, color = color, maxLines = 1,
            modifier = modifier.clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Type a value") { h.mark(); typing = true }
                .semantics { contentDescription = "$label $shown"; onClick("Type a value") { typing = true; true } },
        )
        return
    }
    val start = value.toString()
    var field by remember { mutableStateOf(TextFieldValue(start, TextRange(0, start.length))) }
    val focus = remember { FocusRequester() }
    var had by remember { mutableStateOf(false) }
    var imeSeen by remember { mutableStateOf(false) }
    fun done() {
        if (!typing) return
        typing = false
        readNumber(field.text)?.let { v -> v.coerceIn(range).let { if (it != value) { h.confirm(); onSet(it) } } }
    }
    BasicTextField(
        field, { t -> field = t.copy(text = t.text.filter { it.isDigit() || it in "-−+" }.take(5)) },
        modifier.widthIn(min = 28.dp).width(IntrinsicSize.Min).focusRequester(focus)
            .onFocusChanged { if (it.isFocused) had = true else if (had) done() }
            .drawBehind { val y = size.height - 1.dp.toPx(); drawLine(color.copy(.55f), Offset(0f, y), Offset(size.width, y), 1.dp.toPx()) },
        textStyle = style.copy(color = color), singleLine = true, cursorBrush = SolidColor(color),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { done() }),
    )
    LaunchedEffect(Unit) { focus.requestFocus() }
    // Putting the keyboard away with the back gesture counts as Done
    val ime = WindowInsets.isImeVisible
    LaunchedEffect(ime) { if (ime) imeSeen = true else if (imeSeen) done() }
}

/** "+12", "−8", "-8" or "40" as a number; null for anything else, so a slip of the finger changes nothing. */
fun readNumber(s: String): Int? {
    val t = s.replace('−', '-').trim()
    return if (t.isEmpty() || t == "-" || t == "+") null else t.toIntOrNull()
}
