package app.awo.ui.components

import android.view.HapticFeedbackConstants as H
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalView

/** The design system's haptics table, one function per moment. Silent when the Haptics setting is off. */
class Haptics(private val view: View?, private val on: () -> Boolean) {
    private fun play(c: Int) { if (view != null && on()) view.performHapticFeedback(c) }
    fun zero() = play(H.CLOCK_TICK)
    fun rangeEnd() = play(H.SEGMENT_TICK)
    fun mark() = play(H.SEGMENT_TICK)
    fun confirm() = play(H.CONFIRM)
    fun selectStart() = play(H.LONG_PRESS)
    fun dragTile() = play(H.SEGMENT_FREQUENT_TICK)
    fun compareStart() = play(H.GESTURE_START)
    fun compareEnd() = play(H.GESTURE_END)
    fun toggle(isOn: Boolean) = play(if (isOn) H.TOGGLE_ON else H.TOGGLE_OFF)
    fun refused() = play(H.REJECT)
}

val LocalHaptics = staticCompositionLocalOf { Haptics(null) { false } }

@Composable
fun rememberHaptics(on: () -> Boolean): Haptics { val v = LocalView.current; return remember(v) { Haptics(v, on) } }
