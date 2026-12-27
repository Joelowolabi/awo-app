package app.awo

import android.content.Intent
import androidx.lifecycle.ViewModelProvider
import android.graphics.Color.TRANSPARENT
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.view.View
import android.view.ViewTreeObserver
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.produceState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import app.awo.data.Prefs
import app.awo.data.Shared
import app.awo.data.Thumbnails
import app.awo.ui.Home
import app.awo.ui.Nav
import app.awo.ui.Screen
import app.awo.ui.Studio
import app.awo.ui.access.Access
import app.awo.ui.access.AccessScreen
import app.awo.ui.access.currentAccess
import app.awo.ui.access.rememberAccessRequest
import app.awo.ui.components.LocalHaptics
import app.awo.ui.components.LocalSnack
import app.awo.ui.components.dotGrid
import app.awo.ui.components.rememberHaptics
import app.awo.ui.gallery.GalleryModel
import app.awo.ui.intro.Intro
import app.awo.ui.intro.IntroClock
import app.awo.ui.intro.IntroOverlay
import app.awo.ui.intro.landScale
import app.awo.ui.theme.Awo
import app.awo.ui.theme.AwoTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val prefs = Prefs(this)
        if (savedInstanceState == null) ask(intent)
        if (savedInstanceState == null && ViewModelProvider(this)[Nav::class.java].incoming != null) holdSplash()
        // The opening animation: only when opened from the icon, and never with the phone's animations off
        val animationsOn = Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) != 0f
        val intro = Intro(savedInstanceState == null && intent?.action == Intent.ACTION_MAIN && animationsOn)
        if (intro.playing) splashScreen.setOnExitAnimationListener { intro.handOver(it) }
        setContent {
            prefs.changes.collectAsState().value
            AwoTheme(prefs.theme) { App(this, prefs, intro) }
        }
    }

    /** Photos were shared to the app while it was closed: the splash screen stays until they are in, and for one photo
     *  until the editor has its picture, so the name leads straight to the photo instead of showing the gallery or an
     *  empty editor for a moment. Never longer than 2.5 s. */
    private fun holdSplash() {
        val nav = ViewModelProvider(this)[Nav::class.java]; val studio = ViewModelProvider(this)[Studio::class.java]
        val since = SystemClock.uptimeMillis()
        val content = findViewById<View>(android.R.id.content)
        content.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                val opening = studio.session?.let { it.preview == null && !it.failed } == true
                val wait = (nav.incoming != null || nav.bringing || opening) && SystemClock.uptimeMillis() - since < 2500
                if (!wait) content.viewTreeObserver.removeOnPreDrawListener(this)
                return !wait
            }
        })
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); ask(intent) }
    /** A notification was tapped: the app opens where it points. Photos were shared to it: they open in the editor, or ready for a look. */
    private fun ask(i: Intent?) {
        val nav = ViewModelProvider(this)[Nav::class.java]
        when (val a = i?.action) {
            "batch", "auto" -> nav.asked = a
            else -> if (i != null) Shared.uris(i).takeIf { it.isNotEmpty() }?.let { nav.incoming = it }
        }
    }
}

@Composable
private fun App(activity: ComponentActivity, prefs: Prefs, intro: Intro) {
    val model: GalleryModel = viewModel()
    val nav: Nav = viewModel()
    val studio: Studio = viewModel()
    var access by remember { mutableStateOf(currentAccess(activity)) }
    // Access can change in Settings while the app is away, so check every time it comes back.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { access = currentAccess(activity) }
    val request = rememberAccessRequest {
        access = currentAccess(activity)
        // Choosing a different set of photos keeps the state "Partial", so reload explicitly.
        if (access == Access.Full || access == Access.Partial) model.reload()
    }
    val canRead = access == Access.Full || access == Access.Partial
    LaunchedEffect(access) { if (canRead) model.start() }

    // Status and gesture bars: dark icons only on a light screen. The viewer and editor are always dark.
    val top = nav.stack.lastOrNull(); val lightBars = Awo.c.isLight && top !is Screen.Viewer && top != Screen.Editor && intro.finished
    LaunchedEffect(lightBars) {
        val style = if (lightBars) SystemBarStyle.light(TRANSPARENT, TRANSPARENT) else SystemBarStyle.dark(TRANSPARENT)
        activity.enableEdgeToEdge(style, style)
    }

    val haptics = rememberHaptics { prefs.haptics }
    CompositionLocalProvider(LocalHaptics provides haptics, LocalSnack provides { nav.snack = it }) {
        Box(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().graphicsLayer { val s = intro.landScale(); scaleX = s; scaleY = s }.background(Awo.c.ground).dotGrid()) {
                if (!canRead) AccessScreen(access, request) else Home(activity, nav, model, studio, prefs, access == Access.Partial, request)
            }
            if (!intro.finished) {
                // The newest photo, for the lens to open onto: the first one in the grid
                val first = model.shown.collectAsState().value?.firstOrNull()
                val photo by produceState<ImageBitmap?>(null, first?.uri) { if (first != null) value = Thumbnails.thumbnail(activity, first.uri, 512) }
                IntroClock(intro)
                IntroOverlay(intro, photo)
            }
        }
    }
}
