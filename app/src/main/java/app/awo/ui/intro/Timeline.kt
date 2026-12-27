package app.awo.ui.intro

import app.awo.ui.theme.AwoDuration
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The opening animation's clock. Everything that moves, as a function of milliseconds since the system's splash screen
 * handed the icon over. Pure Kotlin, so it is unit tested.
 *
 * Only the window growing out of the icon is Android's own, and runs at its own speed before this starts. The name comes
 * first, the whole word; then the À, the w and the ọ̀ set off together. The À slides under the w, and the w slides into
 * the ọ̀, which comes to the middle as the icon's mark. Each letter gets smaller as it goes, and disappears behind the
 * edge of the one it moves under: the w's first stroke, the ọ̀'s ring. It takes about a second.
 */
internal object Timeline {
    const val A_FROM = 440f; const val A_TO = 840f                // the word as the splash screen left it, then the À slides under the w
    const val W_FROM = 460f; const val W_TO = 1000f               // while the w, with the À under it, slides into the ọ̀
    const val MOVE_FROM = 500f; const val MOVE_TO = 1400f         // while the ọ̀ comes to the middle and becomes the icon's mark
    const val ACCENT_FROM = 1310f; const val ACCENT_TO = 2270f    // the tone mark above slides under the ring into the opening
    const val DOT_FROM = 1430f; const val DOT_TO = 2390f          // the dot below rises into it
    const val CLICK_FROM = 2390f; const val CLICK_TO = 2630f      // the blades snap in a little, like a shutter
    const val OPEN_FROM = 2630f; const val OPEN_TO = 4030f        // then open all the way and turn
    const val SWALLOW_TO = 3070f                                  // the gold dot in the middle goes as they open
    const val REVEAL_FROM = 2750f; const val REVEAL_TO = 3550f    // light comes through: the newest photo
    const val ZOOM_FROM = 3590f; const val ZOOM_TO = 4790f        // through the lens
    const val SWAP_FROM = 3670f; const val SWAP_TO = 4350f        // the photo gives way to the gallery
    const val LAND_FROM = 3590f; const val LAND_TO = 5250f        // which settles to its size

    /** The mark is this much bigger than it was on the splash screen before the name came first. */
    const val GROW = 12f / 10.8f
    /** How small a letter has got when it is out of sight under the next one. */
    const val SHRINK = .5f
    /** The À is small before it reaches the w, in this part of its time, so its top is below the w's when it goes under. */
    const val A_SHRINK_PART = .55f
    const val SNAP_DEG = 10f; const val OPEN_DEG = -42f; const val TURN_DEG = -30f
    /** The gallery starts this much bigger and settles to its size. */
    const val LAND_SCALE = 1.15f
    /** A tap ends it: the mark fades out and the gallery settles, in the design system's time for a fade, on its
     *  standard curve, which answers at once. */
    const val SKIP_MS = AwoDuration.standard

    /** When the animation is over, with or without a tap. */
    fun end(skippedAt: Float?): Float = if (skippedAt == null) LAND_TO else min(LAND_TO, skippedAt) + SKIP_MS

    /** How many times the mark grows, so the lens ends a little past the screen's corner farthest from its middle. */
    fun zoomEnd(unitPx: Float, width: Float, height: Float, cx: Float = width / 2f, cy: Float = height / 2f): Float {
        val dx = max(cx, width - cx); val dy = max(cy, height - cy)
        return max(2f, 1.14f * sqrt(dx * dx + dy * dy) / (Mark.LENS * unitPx * GROW))
    }

    fun at(t: Float, zoomEnd: Float = 12.5f, skippedAt: Float? = null): Frame {
        val aGo = Ease.inout(prog(t, A_FROM, A_TO)); val wGo = Ease.inout(prog(t, W_FROM, W_TO)); val m = Ease.inout(prog(t, MOVE_FROM, MOVE_TO))
        val aSize = 1f - (1f - SHRINK) * Ease.inout(prog(t, A_FROM, A_FROM + A_SHRINK_PART * (A_TO - A_FROM)))
        val a = Ease.inout(prog(t, ACCENT_FROM, ACCENT_TO)); val d = Ease.inout(prog(t, DOT_FROM, DOT_TO))
        val c = prog(t, CLICK_FROM, CLICK_TO); val o = Ease.iris(prog(t, OPEN_FROM, OPEN_TO))
        val z = Ease.zoom(prog(t, ZOOM_FROM, ZOOM_TO))
        val land = lerp(LAND_SCALE, 1f, Ease.std(prog(t, LAND_FROM, LAND_TO)))
        // After a tap, from where things were then
        val k = if (skippedAt == null) 0f else Ease.std(prog(t, skippedAt, skippedAt + SKIP_MS))
        val landAtTap = if (skippedAt == null) 1f else lerp(LAND_SCALE, 1f, Ease.std(prog(skippedAt, LAND_FROM, LAND_TO)))
        return Frame(
            letters = 1f - wGo, aGo = aGo, aSize = aSize, wGo = wGo, wSize = 1f - (1f - SHRINK) * wGo,
            // The lines stay until the blades closing in have covered most of them, so the o is never empty (round 1)
            move = m, edges = 1f - Ease.inout(prog(m, .2f, .6f)),
            accentX = 1.375f * a, accentY = 16f * a,
            accentScale = if (a < .6f) 1f else (1f - a) / .4f,
            dotY = -16f * d,
            // Open while the word shows, the blades close in as the ọ̀ comes to the middle, then snap and open
            theta = if (o > 0f) lerp(SNAP_DEG, OPEN_DEG, o) else if (t >= CLICK_FROM) SNAP_DEG * Ease.decel(c) else lerp(OPEN_DEG, 0f, Ease.std(prog(m, 0f, .85f))),
            turn = TURN_DEG * o,
            pulse = 1f + .25f * Ease.decel(c),
            swallow = Ease.accel(prog(t, OPEN_FROM, SWALLOW_TO)),
            opening = t >= CLICK_FROM,
            reveal = Ease.inout(prog(t, REVEAL_FROM, REVEAL_TO)),
            zoom = exp(ln(zoomEnd) * z),
            swap = Ease.inout(prog(t, SWAP_FROM, SWAP_TO)),
            land = if (skippedAt == null) land else lerp(landAtTap, 1f, k),
            shown = 1f - k,
            covered = t >= ZOOM_TO || k >= 1f,
            done = t >= end(skippedAt),
        )
    }

    private fun prog(t: Float, from: Float, to: Float) = min(1f, max(0f, (t - from) / (to - from)))
    private fun lerp(a: Float, b: Float, k: Float) = a + (b - a) * k
}

/** One moment of the animation. Lengths are in the mark's units, angles in degrees. */
internal data class Frame(
    /** 1 while any of the letters before the ọ̀ can show, 0 once they are all under it. */
    val letters: Float,
    /** How far the À has slid under the w, and the w into the ọ̀ (0 in the word, 1 out of sight), and their sizes. */
    val aGo: Float, val aSize: Float, val wGo: Float, val wSize: Float,
    /** 0 the ọ̀ in the word, 1 in the middle as the icon's mark: its place, size and drawing. */
    val move: Float,
    /** How much of the word's six lines inside the o shows: they go as the blades close in. */
    val edges: Float,
    val accentX: Float, val accentY: Float, val accentScale: Float,
    val dotY: Float,
    /** Each blade's turn about its corner; below zero opens. */
    val theta: Float,
    /** The whole iris's turn about the middle. */
    val turn: Float,
    /** The gold dot in the middle: its size against the dot's, and how far it has gone. */
    val pulse: Float, val swallow: Float,
    /** From the snap on, the tone marks are one dot in the middle and the blades move. */
    val opening: Boolean,
    /** 0 dark, 1 light through the lens. */
    val reveal: Float,
    /** How many times bigger the mark is drawn, on top of [grow]. */
    val zoom: Float,
    /** 0 the photo fills the lens, 1 the gallery. */
    val swap: Float,
    /** The gallery's scale. */
    val land: Float,
    /** How much of the mark shows: 1 until a tap, then fading to 0. */
    val shown: Float,
    /** The lens covers the screen: nothing of the mark is left to draw. */
    val covered: Boolean,
    val done: Boolean,
)

/** The curves, as in the first video. Cubic Béziers like CSS's, and the design system's spring. */
internal object Ease {
    val decel = bezier(.05f, .7f, .1f, 1f)        // emphasised decelerate
    val accel = bezier(.3f, 0f, .8f, .15f)        // emphasised accelerate
    val std = bezier(.2f, 0f, 0f, 1f)             // emphasised
    val inout = bezier(.65f, 0f, .35f, 1f)
    val iris = bezier(.33f, 0f, .15f, 1f)
    val zoom = bezier(.5f, 0f, .7f, .75f)

    /** easing.spring (damping ratio .8, stiffness 380): starts still, overshoots by 1.5 %, as a curve of time in ms. */
    fun spring(ms: Float): Float {
        if (ms <= 0f) return 0f
        val w = sqrt(380.0); val z = .8; val wd = w * sqrt(1 - z * z); val s = ms / 1000.0
        return (1 - exp(-z * w * s) * (cos(wd * s) + z * w / wd * sin(wd * s))).toFloat()
    }

    fun bezier(x1: Float, y1: Float, x2: Float, y2: Float): (Float) -> Float = { t ->
        if (t <= 0f) 0f else if (t >= 1f) 1f else {
            var lo = 0.0; var hi = 1.0; var s = .5
            repeat(40) {
                s = (lo + hi) / 2
                val x = 3 * (1 - s) * (1 - s) * s * x1 + 3 * (1 - s) * s * s * x2 + s * s * s
                if (x < t) lo = s else hi = s
            }
            (3 * (1 - s) * (1 - s) * s * y1 + 3 * (1 - s) * s * s * y2 + s * s * s).toFloat()
        }
    }
}
