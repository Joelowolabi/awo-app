package app.awo.ui.gallery

import android.app.Application
import androidx.compose.ui.geometry.Rect
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.awo.data.Photo
import app.awo.data.PhotoFilter
import app.awo.data.PhotoLibrary
import app.awo.data.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** How many photos each filter chip stands for. */
data class Counts(val camera: Int = 0, val all: Int = 0, val edited: Int = 0) {
    fun of(f: PhotoFilter) = when (f) { PhotoFilter.Camera -> camera; PhotoFilter.All -> all; PhotoFilter.Edited -> edited }
}

/** Everything the gallery and viewer share: the photo list, the filter, density and the selection. */
@OptIn(FlowPreview::class)
class GalleryModel(app: Application) : AndroidViewModel(app) {
    private val prefs = Prefs(app)

    private val _all = MutableStateFlow<List<Photo>?>(null)          // null = still loading
    val all: StateFlow<List<Photo>?> = _all.asStateFlow()
    private val _filter = MutableStateFlow(prefs.defaultFilter)
    val filter: StateFlow<PhotoFilter> = _filter.asStateFlow()
    private val _columns = MutableStateFlow(prefs.columns)
    val columns: StateFlow<Int> = _columns.asStateFlow()
    private val _selected = MutableStateFlow<Set<Long>>(emptySet())
    val selected: StateFlow<Set<Long>> = _selected.asStateFlow()
    /** Selecting can be on with nothing chosen yet (the Select button). */
    private val _selecting = MutableStateFlow(false)
    val selecting: StateFlow<Boolean> = _selecting.asStateFlow()
    private val _loadFailed = MutableStateFlow(false)
    val loadFailed: StateFlow<Boolean> = _loadFailed.asStateFlow()

    /** The date scrubber is open; the dock steps aside for it. */
    val scrubbing = MutableStateFlow(false)

    /** Where each visible tile sits on screen, so the viewer can grow out of it and shrink back. */
    val tileBounds = HashMap<Long, Rect>()

    /** One entry per picture: RAW files that have a JPEG twin are left out, because the JPEG stands for both. */
    private val pictures: StateFlow<List<Photo>?> = _all.map { l -> l?.let { withoutRawTwins(it) } }
        .flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val shown: StateFlow<List<Photo>?> = combine(pictures, _filter) { all, f -> all?.let { PhotoLibrary.filter(it, f) } }
        .flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val counts: StateFlow<Counts> = pictures.map { l ->
        if (l == null) Counts() else Counts(l.count { it.isCamera }, l.size, l.count { it.isAwoCopy })
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Eagerly, Counts())

    /** Names of originals that already have an app copy; they carry the badge. */
    val styledNames: StateFlow<Set<String>> = pictures.map { l -> l.orEmpty().filter { it.isAwoCopy }.map { it.originalBase }.toSet() }
        .flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    private var watching: Job? = null

    /** Call once photo access is granted (and again after it changes). Loads, then follows library changes. */
    fun start() {
        reload()
        if (watching == null) watching = viewModelScope.launch { PhotoLibrary.changes(getApplication()).debounce(400).collect { reload() } }
    }

    fun reload(then: () -> Unit = {}) {
        viewModelScope.launch {
            runCatching { PhotoLibrary.load(getApplication()) }
                .onSuccess { list ->
                    _all.value = list
                    _loadFailed.value = false
                    // Drop selections of photos that no longer exist.
                    val ids = list.mapTo(HashSet()) { it.id }
                    _selected.value = _selected.value.filterTo(LinkedHashSet()) { it in ids }
                }
                .onFailure { _loadFailed.value = true; if (_all.value == null) _all.value = emptyList() }
            then()
        }
    }

    fun setFilter(f: PhotoFilter) { if (_filter.value != f) { _filter.value = f; _selected.value = emptySet() } }

    /** Pinch out = fewer, bigger tiles; pinch in = more. Steps through 3, 4, 6. Returns false at either end. */
    fun zoomColumns(bigger: Boolean): Boolean {
        val steps = Prefs.COLUMN_STEPS
        val next = steps.getOrNull(steps.indexOf(_columns.value) + if (bigger) -1 else 1) ?: return false
        _columns.value = next; prefs.columns = next
        return true
    }

    fun startSelecting() { _selecting.value = true }

    /** Adds or removes one photo. Returns false when the 200 limit refuses it. */
    fun toggle(id: Long): Boolean {
        val s = _selected.value
        if (id !in s && s.size >= SELECT_MAX) return false
        _selecting.value = true
        _selected.value = if (id in s) s - id else s + id
        return true
    }

    /** Replaces the selection, keeping the first 200. Returns false if some had to be left out. */
    fun setSelection(ids: Collection<Long>): Boolean {
        _selecting.value = true
        _selected.value = if (ids.size <= SELECT_MAX) LinkedHashSet(ids) else ids.take(SELECT_MAX).toSet()
        return ids.size <= SELECT_MAX
    }

    fun clearSelection() { _selected.value = emptySet(); _selecting.value = false }

    companion object { const val SELECT_MAX = 200 }
}

/** RAW + JPEG pairs become the JPEG. A RAW with no JPEG beside it stays, and says it isn't supported yet. */
internal fun withoutRawTwins(list: List<Photo>): List<Photo> {
    fun key(p: Photo) = p.path.lowercase() + "/" + p.baseName.lowercase()
    val jpegs = list.filter { !it.isRaw }.mapTo(HashSet()) { key(it) }
    return list.filter { !it.isRaw || key(it) !in jpegs }
}
