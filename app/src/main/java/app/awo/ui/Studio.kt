package app.awo.ui

import app.awo.data.Analyzer
import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.awo.data.Photo
import app.awo.data.Prefs
import app.awo.data.SaveFailed
import app.awo.data.Saved
import app.awo.data.Saver
import app.awo.data.Styles
import app.awo.data.Looks
import app.awo.edit.Edit
import app.awo.edit.Group
import app.awo.edit.Look
import app.awo.edit.Portrait
import app.awo.edit.Recipe
import app.awo.ui.batch.Review
import app.awo.ui.components.Snack
import app.awo.ui.editor.EditSession
import app.awo.ui.looks.LookDraft
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Editing and saving. Lives as long as the app's window, so neither stops when the phone turns. */
class Studio(app: Application) : AndroidViewModel(app) {
    private val prefs = Prefs(app)

    val looks = Looks(app)
    var session by mutableStateOf<EditSession?>(null)
        private set
    /** Photos being looked over before a batch. */
    var review by mutableStateOf<Review?>(null)
    /** Set while the editor is open on one photo of [review], or on a look's own values. */
    var reviewAt by mutableStateOf<Int?>(null)
        private set
    var valuesOf by mutableStateOf<Look?>(null)
        private set
    /** The look the open editor started from, so saving can offer to update it. */
    var from by mutableStateOf<Look?>(null)
        private set
    /** The copy the editor was opened from: saving updates it instead of adding another (idea 8). */
    var over by mutableStateOf<Photo?>(null)
        private set
    /** The photo being written right now, if any. */
    var saving by mutableStateOf<Long?>(null)
        private set

    /**
     * Opens [photo] in the editor. A copy the app made opens as its original with the same edit on it, so
     * nothing is ever edited twice over; if the original is gone, the copy is treated as a new photo.
     */
    fun edit(photo: Photo, all: List<Photo>, recipe: Recipe = Recipe(), look: Look? = null) {
        session?.close(); reviewAt = null; valuesOf = null
        val record = if (photo.isAwoCopy) Saver.record(getApplication(), photo.id) else null
        val source = record?.let { r -> all.firstOrNull { it.id == r.sourceId } }
        over = if (record != null && source != null) photo else null
        session = if (record != null && source != null) EditSession(getApplication(), viewModelScope, source, record.recipe, looks.get(record.recipe.lookId)?.applied) else EditSession(getApplication(), viewModelScope, photo, recipe, look?.applied)
        from = look ?: looks.get(record?.recipe?.lookId)
    }

    /** Opens a look's values on its reference photo. Saving there updates the look, not the photo. */
    fun editLook(look: Look, on: Photo) {
        session?.close(); reviewAt = null; from = look; valuesOf = look
        session = EditSession(getApplication(), viewModelScope, on, look.recipe(100).copy(portrait = if (on.id == look.photoId) look.portrait else look.portrait.anywhere), look.applied)
    }

    /** Opens one photo of the batch review; what is done there goes back into the review. */
    fun editInReview(i: Int, context: android.content.Context, then: () -> Unit) {
        val r = review ?: return
        viewModelScope.launch {
            val recipe = r.recipe(context, i)
            session?.close(); valuesOf = null; from = r.choices[i].look; reviewAt = i
            session = EditSession(getApplication(), viewModelScope, r.photos[i], recipe, r.choices[i].look?.applied)
            then()
        }
    }

    fun closeEditor() { session?.close(); session = null; from = null; reviewAt = null; valuesOf = null; over = null }

    /** Saves a copy and says so; [onSaved] runs first, so the screen can move on. */
    /** [over]: the copy this one replaces. It goes to the phone's trash, so Undo can bring it back. */
    fun save(photo: Photo, recipe: Recipe, snack: (Snack) -> Unit, view: (Saved) -> Unit, over: Photo? = null, onSaved: (Saved) -> Unit = {}) {
        if (saving != null) return
        saving = photo.id
        viewModelScope.launch {
            try {
                val done = Saver.save(getApplication(), photo, recipe, prefs.quality)
                val replaced = over != null && Saver.trash(getApplication(), over.uri, true)
                if (replaced) Styles(getApplication()).remove("${over!!.id}")
                looks.refresh(); Styles(getApplication()).learn(done, photo, recipe)
                onSaved(done)
                snack(Snack(if (replaced) "Copy updated" else "Copy saved to Pictures/Awo", "Undo", onAction = { undo(done, snack, if (replaced) over else null) }, second = if (replaced) null else "View", onSecond = { view(done) }))   // an updated copy is already the one on screen
            } catch (e: CancellationException) { throw e } catch (e: Throwable) {
                android.util.Log.e("Awo", "save", e)
                snack(Snack((e as? SaveFailed)?.message ?: if (e is OutOfMemoryError) "Photo is too large to save." else "Couldn't save the copy. Your photo is safe.", "Try again", error = true, onAction = { save(photo, recipe, snack, view, over, onSaved) }))
            } finally { saving = null }
        }
    }

    /** Takes [copy] away again, and brings back the copy it replaced, if [was]. */
    private fun undo(copy: Saved, snack: (Snack) -> Unit, was: Photo? = null) {
        Styles(getApplication()).remove("${copy.id}")
        viewModelScope.launch {
            val back = was == null || Saver.trash(getApplication(), was.uri, false)
            snack(when { !Saver.remove(getApplication(), copy) -> Snack("Couldn't remove the copy", error = true); was == null -> Snack("Copy removed"); back -> Snack("The copy is as it was"); else -> Snack("The old copy is in the phone's trash", error = true) })
            looks.refresh()
        }
    }

    /** Keeps [edit] as a new look. */
    fun addLook(edit: Edit, draft: LookDraft, photo: Photo?, intensity: Int, portrait: Portrait, snack: (Snack) -> Unit): Look {
        val l = Look(name = draft.name, edit = edit, groups = draft.groups, scenes = draft.scenes, photoId = photo?.id ?: 0, intensity = intensity, pos = looks.firstPos(), portrait = if (draft.blur) portrait else Portrait(), everywhere = draft.everywhere)
        looks.put(l)
        // What the look was made for: this photo's own light, or, when it already started adapted, what that was adapted to.
        val inherited = from?.adaptive?.target?.takeIf { session?.recipe?.pre?.isZero == false }
        if (photo != null) viewModelScope.launch {
            val t = inherited ?: Analyzer.of(getApplication(), photo)?.target() ?: return@launch
            looks.get(l.id)?.let { looks.put(it.copy(adaptive = it.adaptive.copy(target = t))) }
        }
        snack(Snack("${l.name} saved as a look", "Undo", onAction = { looks.delete(l.id); snack(Snack("Look removed")) }))
        return l
    }

    /** Gives an existing look the values of [edit]; photos already saved with it keep the old ones. [portrait] null leaves its blur alone. */
    fun updateLook(look: Look, edit: Edit, portrait: Portrait?, on: Photo?, snack: (Snack) -> Unit) {
        val was = looks.get(look.id) ?: look
        looks.put(was.copy(edit = edit, groups = was.groups + Group.entries.filter { edit.changed(it) > 0 }, portrait = portrait?.let { p -> if (on?.id == was.photoId) p else p.copy(focus = was.portrait.focus, loop = was.portrait.loop) } ?: was.portrait, updated = System.currentTimeMillis()))
        snack(Snack("${was.name} updated", "Undo", onAction = { looks.put(was) }))
    }

    override fun onCleared() { session?.close() }
}
