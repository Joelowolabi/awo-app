package app.awo.ui.smart

import app.awo.ui.components.topFade
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import kotlinx.coroutines.delay
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import app.awo.R
import app.awo.data.Prefs
import app.awo.smart.Nano
import app.awo.smart.Online
import app.awo.smart.Vault
import app.awo.ui.components.AwoButton
import app.awo.ui.components.AwoDialog
import app.awo.ui.components.AwoField
import app.awo.ui.components.AwoIconButton
import app.awo.ui.components.AwoSheet
import app.awo.ui.components.AwoSwitch
import app.awo.ui.components.Btn
import app.awo.ui.components.Chevron
import app.awo.ui.components.LocalHaptics
import app.awo.ui.components.LocalSnack
import app.awo.ui.components.RowGroup
import app.awo.ui.components.SettingRow
import app.awo.ui.components.SheetChip
import app.awo.ui.components.SheetHost
import app.awo.ui.components.Snack
import app.awo.ui.components.dotGrid
import app.awo.ui.gallery.screenTop
import app.awo.ui.settings.Choices
import app.awo.ui.theme.Awo
import app.awo.ui.theme.AwoSpace
import app.awo.ui.theme.AwoType
import kotlinx.coroutines.launch

private val CAPS = listOf(0, 25, 50, 100)

/** Smart modes: Gemini Nano on the phone, and the online model with the user's own key. */
@Composable
fun SmartScreen(onBack: () -> Unit) {
    val context = LocalContext.current; val prefs = Prefs(context); val c = Awo.c; val h = LocalHaptics.current; val snack = LocalSnack.current; val scope = rememberCoroutineScope()
    prefs.changes.collectAsState().value
    var nano by remember { mutableStateOf<Nano.State?>(null) }; var got by remember { mutableStateOf<Long?>(null) }
    var consent by remember { mutableStateOf(false) }; var keying by remember { mutableStateOf(false) }
    val hasKey = Vault.has(context); val usage = Online.usage(context)
    LaunchedEffect(Unit) { nano = Nano.state() }
    BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize().background(c.ground).dotGrid().topFade().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = screenTop(), bottom = 60.dp), verticalArrangement = Arrangement.spacedBy(26.dp)) {
        Column {
            AwoIconButton(R.drawable.ic_awo_back, "Back", onBack)
            Text("Smart modes", style = AwoType.headline, color = c.text1, modifier = Modifier.padding(start = AwoSpace.s2, top = AwoSpace.s6))
            Text("Extra help. Everything works without them.", style = AwoType.labelS, color = c.text2, modifier = Modifier.padding(start = AwoSpace.s2, top = AwoSpace.s2))
        }
        RowGroup("On this phone") {
            val n = nano
            SettingRow(
                R.drawable.ic_awo_chip, "Gemini Nano", when {
                    got != null -> "Downloading · ${(got ?: 0) / 1_000_000} MB so far"
                    n == null -> "Checking this phone"
                    n == Nano.State.Ready -> "Sees what a photo shows, for better matches. Photos stay here."
                    n == Nano.State.CanDownload -> "The phone has to download it once. Use Wi-Fi."
                    n == Nano.State.Downloading -> "The phone is downloading it"
                    else -> "Not on this phone. Matches still work without it."
                }, last = true,
            ) {
                AwoSwitch(prefs.nano && n != Nano.State.Missing, { on ->
                    h.toggle(on); prefs.nano = on
                    if (on && n == Nano.State.CanDownload) scope.launch { got = 0; val ok = Nano.download { got = it }; got = null; nano = Nano.state(); if (!ok) { prefs.nano = false; snack(Snack("The download didn't finish. Try again later.", error = true)) } }
                }, "Gemini Nano", enabled = n != null && n != Nano.State.Missing && got == null)
            }
        }
        RowGroup("Online") {
            SettingRow(R.drawable.ic_awo_online, "Fit looks online", if (prefs.online) if (hasKey) "Tap Fit online on a photo to use it" else "Add your API key to start" else "Off. No photo leaves this phone.", last = !prefs.online) {
                AwoSwitch(prefs.online, { on -> if (on) consent = true else { h.toggle(false); prefs.online = false } }, "Fit looks online")
            }
            if (prefs.online) {
                SettingRow(R.drawable.ic_awo_key, "API key", if (hasKey) "Saved, encrypted on this phone" else "From your Claude Console account", onClick = { keying = true }) { Chevron() }
                SettingRow(R.drawable.ic_awo_clock, "Sent this month", if (usage.cap == 0) "No limit" else if (usage.full) "Limit reached. It starts again next month." else "Limit of ${usage.cap} previews", last = true) { Text("${usage.sent}", style = AwoType.numS, color = c.text1) }
            }
        }
        if (prefs.online) RowGroup("Monthly limit") { Choices(CAPS.map { if (it == 0) "None" else "$it" }, CAPS.indexOf(usage.cap).coerceAtLeast(0)) { h.mark(); Online.setCap(context, CAPS[it]) } }
        Text("When you tap Fit online, a preview of at most 1024 pixels goes to Claude, with place, time and camera data removed. Only slider values come back, and the finished copy is made here.", style = AwoType.secondary, color = c.text3, modifier = Modifier.padding(horizontal = AwoSpace.s2))
    }
    if (consent) AwoDialog("Let previews leave this phone?", "Only when you tap Fit online, and only that photo: at most 1024 pixels, without place, time or camera data. Your key pays for it.", { consent = false }) {
        AwoButton("Turn on", { consent = false; h.toggle(true); prefs.online = true; if (!hasKey) keying = true }, Modifier.fillMaxWidth(), Btn.Primary)
        AwoButton("Stay offline", { consent = false }, Modifier.fillMaxWidth(), Btn.Text)
    }
    if (keying) SheetHost({ keying = false }) { close ->
        var text by remember { mutableStateOf("") }; var seen by remember { mutableStateOf(false) }; val clean = text.trim()
        val focus = remember { FocusRequester() }
        LaunchedEffect(Unit) { delay(350); runCatching { focus.requestFocus() } }
        AwoSheet("API key", "It is kept encrypted on this phone", modifier = Modifier.imePadding(), action = { SheetChip(icon = R.drawable.ic_awo_close, description = "Close", onClick = close) }) {
            fun save() { if (clean.length < 20) return; Vault.put(context, clean); h.confirm(); snack(Snack("Key saved")); close() }
            Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(AwoSpace.s3)) {
                AwoField(text, { text = it }, "Your Claude API key", Modifier.weight(1f).focusRequester(focus), placeholder = "Paste it here", onDone = ::save, transform = if (seen) VisualTransformation.None else PasswordVisualTransformation(), capitalise = false, secret = true)
                AwoIconButton(if (seen) R.drawable.ic_awo_eye_off else R.drawable.ic_awo_eye, if (seen) "Hide the key" else "Show the key", { seen = !seen })
            }
            Column(Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(AwoSpace.s3)) {
                AwoButton("Save key", ::save, Modifier.fillMaxWidth(), Btn.Primary, enabled = clean.length >= 20)
                if (hasKey) AwoButton("Remove the saved key", { Vault.clear(context); h.mark(); snack(Snack("Key removed")); close() }, Modifier.fillMaxWidth(), Btn.Text)
            }
        }
    }
}
