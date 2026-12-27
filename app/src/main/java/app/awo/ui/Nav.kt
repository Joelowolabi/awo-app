package app.awo.ui

import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import app.awo.R
import app.awo.ui.components.DockItem
import app.awo.ui.components.Snack

/** Four places, one dock. Deeper screens push on top and leave with back. */
enum class Tab(val item: DockItem) {
    Photos(DockItem(R.drawable.ic_awo_photos, "Photos")), Looks(DockItem(R.drawable.ic_awo_looks, "Looks")),
    Batch(DockItem(R.drawable.ic_awo_batch, "Batch")), Settings(DockItem(R.drawable.ic_awo_gear, "Settings")),
}

sealed interface Screen {
    /** Opened on photo [id], in whatever list the gallery is showing. */
    /** [whole]: swipes through the whole library rather than the gallery's filter, as for a copy just saved. */
    data class Viewer(val id: Long, val whole: Boolean = false) : Screen
    /** The photo in [Studio.session]. */
    data object Editor : Screen
    /** One look's own page. */
    data class LookPage(val id: String) : Screen
    /** The batch in [Studio.review], before it's saved. */
    data object Review : Screen
    data object MyStyle : Screen
    data object Smart : Screen
    data object Auto : Screen
    /** What Auto-style made since the last look. */
    data object AutoReview : Screen
}

/** Where the app is. Lives in a ViewModel, so turning the phone or a theme change never loses your place. */
class Nav : ViewModel() {
    var tab by mutableStateOf(Tab.Photos)
    val stack = mutableStateListOf<Screen>()
    /** A look waiting for photos: "Apply to photos" was tapped on its page. */
    var pending by mutableStateOf<String?>(null)
    /** The look whose reference photo is being picked. */
    var choosing by mutableStateOf<String?>(null)
    /** What a tapped notification asked for: "batch" or "auto". */
    var asked by mutableStateOf<String?>(null)
    /** Photos shared to the app (Share, Open with), not brought in yet. */
    var incoming by mutableStateOf<List<Uri>?>(null)
    /** Shared photos are being copied in. */
    var bringing by mutableStateOf(false)
    var snack by mutableStateOf<Snack?>(null)
    fun push(s: Screen) { if (stack.lastOrNull() != s) stack.add(s) }
    fun pop() { stack.removeLastOrNull() }
}
