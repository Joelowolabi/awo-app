@file:OptIn(ExperimentalTextApi::class)

package app.awo.ui.theme

import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.awo.R

/** Geist for words, Lexend for numbers, Doto for read-only dot-matrix numbers. All three are variable fonts. */
private val weights = (100..900 step 100).toList()

private fun variable(res: Int, extra: (Int) -> List<FontVariation.Setting> = { emptyList() }) = FontFamily(
    weights.map { w ->
        Font(res, FontWeight(w), variationSettings = FontVariation.Settings(*(listOf(FontVariation.weight(w)) + extra(w)).toTypedArray()))
    }
)

val Geist = variable(R.font.geist)
val Lexend = variable(R.font.lexend)
/** Doto with its round dots (ROND 100), as the tokens ask. */
val Doto = variable(R.font.doto) { listOf(FontVariation.Setting("ROND", 100f)) }

fun AwoTypeSpec.toStyle(): TextStyle = TextStyle(
    fontFamily = when (family) { "number" -> Lexend; "dot" -> Doto; else -> Geist },
    fontWeight = FontWeight(weight),
    fontSize = size.sp,
    lineHeight = lineHeight.sp,
    letterSpacing = tracking.em,
    fontFeatureSettings = if (tabular) "tnum" else null,
)

/** Every type token as a ready TextStyle: AwoType.headline, AwoType.numL, AwoType.numDotM ... */
object AwoType {
    val numXl = AwoTypeSpecs.numXl.toStyle()
    val numL = AwoTypeSpecs.numL.toStyle()
    val numM = AwoTypeSpecs.numM.toStyle()
    val numS = AwoTypeSpecs.numS.toStyle()
    val numXs = AwoTypeSpecs.numXs.toStyle()
    val headline = AwoTypeSpecs.headline.toStyle()
    val titleL = AwoTypeSpecs.titleL.toStyle()
    val titleM = AwoTypeSpecs.titleM.toStyle()
    val glassTitle = AwoTypeSpecs.glassTitle.toStyle()
    val body = AwoTypeSpecs.body.toStyle()
    val label = AwoTypeSpecs.label.toStyle()
    val labelS = AwoTypeSpecs.labelS.toStyle()
    val secondary = AwoTypeSpecs.secondary.toStyle()
    val caption = AwoTypeSpecs.caption.toStyle()
    val numDotL = AwoTypeSpecs.numDotL.toStyle()
    val numDotM = AwoTypeSpecs.numDotM.toStyle()
    val numDotS = AwoTypeSpecs.numDotS.toStyle()
}

/** The name, written with combining marks (A + grave, w, o + dot below + grave) so Geist can draw it. */
const val AWO_NAME = "Àwọ̀"
