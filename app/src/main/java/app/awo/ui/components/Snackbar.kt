package app.awo.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.awo.ui.theme.Awo
import app.awo.ui.theme.AwoDark
import app.awo.ui.theme.AwoDuration
import app.awo.ui.theme.AwoNeutral
import app.awo.ui.theme.AwoRadius
import app.awo.ui.theme.AwoSpace
import app.awo.ui.theme.AwoType
import kotlinx.coroutines.delay

/** 6 s, or 10 s when there's something to tap. Errors stay until dismissed (a sideways swipe, or their action). */
@Composable
fun SnackHost(snack: Snack?, onGone: () -> Unit, modifier: Modifier = Modifier) {
    val a11y = LocalAccessibilityManager.current
    var last by remember { mutableStateOf<Snack?>(null) }
    if (snack != null) last = snack
    LaunchedEffect(snack?.id) {
        if (snack != null && !snack.error) {
            val ms = if (snack.action != null) 10_000L else 6_000L
            delay(a11y?.calculateRecommendedTimeoutMillis(ms, containsText = true, containsControls = snack.action != null) ?: ms); onGone()
        }
    }
    AnimatedVisibility(snack != null, modifier, enter = fadeIn(tween(AwoDuration.standard)) + slideInVertically(tween(AwoDuration.standard)) { it / 2 }, exit = fadeOut(tween(AwoDuration.quick))) {
        val s = last ?: return@AnimatedVisibility
        val shape = RoundedCornerShape(AwoRadius.m)
        val light = Awo.c.isLight
        val (bg, fg) = if (s.error) AwoDark.errorContainer to AwoDark.onErrorContainer else if (light) AwoNeutral.N5 to AwoNeutral.N96 else AwoNeutral.N96 to AwoNeutral.N5
        Row(
            Modifier.padding(horizontal = AwoSpace.s6).fillMaxWidth().glow(Color.Black.copy(.5f), 30.dp, 12.dp, AwoRadius.m).clip(shape).background(bg)
                .then(if (s.error) Modifier.border(1.dp, AwoDark.error.copy(.4f), shape) else Modifier)
                .pointerInput(s.id) { var dx = 0f; detectHorizontalDragGestures(onDragStart = { dx = 0f }, onDragEnd = { if (kotlin.math.abs(dx) > 100) onGone() }) { c, d -> dx += d; c.consume() } }
                .semantics { liveRegion = LiveRegionMode.Polite }
                .defaultMinSize(minHeight = 56.dp).padding(start = 18.dp, end = AwoSpace.s2, top = AwoSpace.s2, bottom = AwoSpace.s2),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(s.text, style = AwoType.labelS, color = fg, modifier = Modifier.weight(1f).padding(vertical = AwoSpace.s3))
            if (s.second != null) AwoButton(s.second, { onGone(); s.onSecond() }, kind = Btn.Text, compact = true, ink = fg)
            if (s.action != null) AwoButton(s.action, { onGone(); s.onAction() }, kind = Btn.Text, compact = true, ink = fg)
        }
    }
}
