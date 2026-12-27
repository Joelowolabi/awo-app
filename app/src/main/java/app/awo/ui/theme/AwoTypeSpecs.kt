// Generated from the design system's tokens.
package app.awo.ui.theme

/** One type token: family is "ui" (Geist), "number" (Lexend) or "dot" (Doto). Sizes in sp, tracking in em. */
data class AwoTypeSpec(val family: String, val weight: Int, val size: Float, val lineHeight: Float,
                       val tracking: Float, val tabular: Boolean, val round: Float? = null)

object AwoTypeSpecs {
    /** The big number in the editor while you drag a slider */
    val numXl = AwoTypeSpec("number", 200, 66f, 66f, -0.03f, true)
    /** Large values: crop angle, instrument card reading */
    val numL = AwoTypeSpec("number", 200, 40f, 44f, -0.02f, true)
    /** Strength and match on look slabs */
    val numM = AwoTypeSpec("number", 200, 34f, 38f, -0.02f, true)
    /** Slider values and counts in sheets */
    val numS = AwoTypeSpec("number", 200, 24f, 28f, -0.02f, true)
    /** Inline numbers next to labels, chip counts */
    val numXs = AwoTypeSpec("number", 300, 17f, 22f, 0f, true)
    /** Screen titles: Photos, Looks, Batch */
    val headline = AwoTypeSpec("ui", 400, 30f, 36f, -0.02f, false)
    /** Sheet titles, empty-state and dialog titles */
    val titleL = AwoTypeSpec("ui", 400, 22f, 28f, -0.01f, false)
    /** Card titles, settings group titles, small readouts */
    val titleM = AwoTypeSpec("ui", 400, 18f, 24f, -0.005f, false)
    /** Titles on liquid glass: look names, pill line */
    val glassTitle = AwoTypeSpec("number", 400, 17f, 22f, 0f, true)
    /** Body text and explanations */
    val body = AwoTypeSpec("ui", 400, 15f, 22f, 0f, false)
    /** Button labels */
    val label = AwoTypeSpec("ui", 500, 16f, 20f, 0f, false)
    /** Chip and row labels */
    val labelS = AwoTypeSpec("ui", 400, 14f, 20f, 0f, false)
    /** Secondary lines under a title */
    val secondary = AwoTypeSpec("ui", 400, 13f, 18f, 0f, false)
    /** Captions and the smallest text anywhere in the app */
    val caption = AwoTypeSpec("ui", 400, 12f, 16f, 0.01f, false)
    /** Dot-matrix numbers you read, large: the camera data hero */
    val numDotL = AwoTypeSpec("dot", 800, 64f, 64f, 0.01f, true, round = 100f)
    /** Dot-matrix numbers on stat cards and counters */
    val numDotM = AwoTypeSpec("dot", 800, 32f, 32f, 0.01f, true, round = 100f)
    /** Smallest dot number; dots merge below 17 sp */
    val numDotS = AwoTypeSpec("dot", 900, 17f, 20f, 0.01f, true, round = 100f)
}
