package com.rnote.android.app

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.rnote.android.canvas.Editor
import com.rnote.android.engine.Snapshot
import com.rnote.android.workspace.ErrorCode
import com.rnote.android.workspace.NoteRef
import com.rnote.android.workspace.NoteStamp
import com.rnote.android.workspace.WorkspaceException
import com.rnote.android.workspace.WorkspaceStore
import com.rnote.android.workspace.sha256Of
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** What is stored with a recovery copy: where the note belongs, and what its file was. */
@Serializable
private data class Label(
    val name: String? = null,
    val workspace: String? = null,
    val segments: List<String> = emptyList(),
    val file: String? = null,
    val size: Long = 0,
    val modified: Long = 0,
    val hash: List<Byte>? = null,
) {
    val ref get() = if (workspace != null && file != null) NoteRef(workspace, segments, file) else null
    val stamp get() = hash?.let { NoteStamp(size, modified, it.toByteArray()) }
}

private val labelJson = Json { ignoreUnknownKeys = true }

/** Unsaved work of an earlier run. */
data class UnsavedNote(val id: String, val time: Long, val title: String)

enum class SaveResult {
    SAVED,
    FAILED,

    /** The note was never saved, so the user has to choose where to. */
    NEEDS_PLACE,
}

enum class ConflictChoice { MINE, THEIRS, COPY }

fun titleOf(fileName: String?): String = fileName?.replace(Regex("\\.rnote$", RegexOption.IGNORE_CASE), "") ?: "New note"

/** One open note. Only for the main thread; changed by [Notes]. */
class Note internal constructor(val id: Long, val editor: Editor) {
    var fileName by mutableStateOf<String?>(null)
        internal set

    /** Its place in a workspace. */
    var ref by mutableStateOf<NoteRef?>(null)
        internal set

    /** Its file outside of the workspaces. */
    var uri by mutableStateOf<Uri?>(null)
        internal set
    var saveState by mutableStateOf<SaveState>(SaveState.Saved)
        internal set

    /** The file was changed by someone else since it was read. Nothing is written until this is solved. */
    var conflict by mutableStateOf(false)
        internal set
    var unsaved by mutableStateOf(false)
        private set

    val title get() = titleOf(fileName)

    /** Nothing is in it, so another note can take its place. */
    val untouched get() = fileName == null && ref == null && uri == null && !unsaved

    internal var stamp: NoteStamp? = null
    internal var autosave: Autosave? = null
    internal lateinit var recovery: Autosave
    internal lateinit var copy: Recovery.Copy
    internal var saveDuration = 0L
    internal var closed = false

    internal var revision = 0
        private set

    internal fun changed() {
        revision++
        unsaved = true
    }

    /** [revision] is stored safely. Returns false if there were changes since then. */
    internal fun saved(revision: Int): Boolean {
        if (revision != this.revision) return false
        unsaved = false
        return true
    }
}

/**
 * The open notes: opening, saving, closing, conflicts and recovery. The port of `notes.svelte.ts`.
 *
 * It decides where a note is written and when, and never throws away changes without being told to.
 * Unsaved work is also kept as a recovery copy. Only for the main thread; files are read and written on
 * others.
 */
class Notes(
    private val context: Context,
    private val scope: CoroutineScope,
    private val recovery: Recovery,
    private val files: OutsideFiles,
    private val options: Options,
) {
    interface Options {
        val store: WorkspaceStore?
        val autosave: Boolean
        val autosaveIntervalMs: Long

        /** A new editor, before anything is shown in it: for the settings of pens and touch. */
        fun prepare(editor: Editor)
        fun message(text: String, error: Boolean = false)

        /** The list of notes, their names or places changed. */
        fun changed()
    }

    private val _list = mutableStateListOf<Note>()
    val list: List<Note> get() = _list
    var activeId by mutableLongStateOf(0L)
        private set
    val active: Note? get() = _list.find { it.id == activeId }

    private var nextId = 1L
    private val opening = HashMap<NoteRef, Deferred<Note?>>()

    // Tabs

    fun add(): Note {
        val note = Note(nextId++, Editor(context))
        note.copy = recovery.Copy()
        note.recovery = Autosave(scope, { RECOVERY_PAUSE_MS }, { RECOVERY_LONGEST_MS }, SystemClock::elapsedRealtime, {}) { writeRecovery(note) }
        options.prepare(note.editor)
        note.editor.onChange = { changed(note) }
        _list += note
        activate(note.id)
        return note
    }

    fun activate(id: Long) {
        val next = _list.find { it.id == id } ?: return
        val before = active
        if (before != null && before !== next) {
            // Pens are the same for all notes
            val config = before.editor.config
            if (next.editor.config != config) next.editor.config = config
            before.autosave?.takeIf { before.unsaved && options.autosave }?.let { scope.launch { it.flush() } }
        }
        activeId = id
        options.changed()
    }

    fun move(id: Long, to: Int) {
        val from = _list.indexOfFirst { it.id == id }
        if (from < 0 || to !in _list.indices || from == to) return
        _list.add(to, _list.removeAt(from))
        options.changed()
    }

    private fun changed(note: Note) {
        if (note.closed) return
        note.changed()
        if (note.saveState == SaveState.Saved) note.saveState = SaveState.Waiting
        note.recovery.changed()
        if (!note.conflict && options.autosave) note.autosave?.changed()
    }

    // Places

    private fun place(note: Note, fileName: String?, ref: NoteRef? = null, uri: Uri? = null, stamp: NoteStamp? = null) {
        note.fileName = fileName
        note.ref = ref
        note.uri = uri
        note.stamp = stamp
        note.conflict = false
        stopAutosave(note)
        if (ref != null) {
            note.autosave = createAutosave(note)
            if (note.unsaved && options.autosave) note.autosave?.changed()
        }
        options.changed()
    }

    private fun stopAutosave(note: Note) {
        note.autosave?.close()
        note.autosave = null
        note.saveState = if (note.unsaved) SaveState.Waiting else SaveState.Saved
    }

    private class Written(val bytes: ByteArray, val revision: Int)

    /** The note as a file. Never in the middle of a stroke. */
    private suspend fun fileOf(note: Note): Written {
        while (!note.closed && note.editor.busy) delay(100)
        check(!note.closed) { "The note is closed." }
        val revision = note.revision
        val snapshot = note.editor.snapshot()
        return Written(withContext(Dispatchers.Default) { snapshot.use { it.write() } }, revision)
    }

    private fun markSaved(note: Note, revision: Int) {
        if (note.saved(revision)) dropCopy(note)
    }

    private fun createAutosave(note: Note): Autosave {
        lateinit var autosave: Autosave
        autosave = Autosave(
            scope,
            pause = { (note.saveDuration * SAVE_PAUSE_FACTOR).coerceIn(SAVE_PAUSE_MIN_MS, SAVE_PAUSE_MAX_MS) },
            longest = { options.autosaveIntervalMs },
            clock = SystemClock::elapsedRealtime,
            onState = { state ->
                if (note.autosave === autosave) {
                    val failedBefore = note.saveState is SaveState.Failed
                    note.saveState = state
                    if (state is SaveState.Failed && !failedBefore) {
                        options.message("${note.title} could not be saved. ${reason(state.error)}", error = true)
                    }
                }
            },
        ) {
            val ref = note.ref
            val store = options.store
            checkNotNull(ref) { "The note has no file." }
            checkNotNull(store) { "The workspaces are not available." }
            val start = SystemClock.elapsedRealtime()
            val file = fileOf(note)
            note.saveDuration = SystemClock.elapsedRealtime() - start
            try {
                val stamp = store.writeNote(ref, file.bytes, expect = note.stamp)
                // It can have been moved or saved elsewhere in the meantime
                if (note.autosave === autosave) {
                    note.stamp = stamp
                    markSaved(note, file.revision)
                }
            } catch (e: WorkspaceException) {
                if (e.code == ErrorCode.MODIFIED && note.autosave === autosave) setConflict(note)
                throw e
            }
        }
        return autosave
    }

    // Recovery copies

    private suspend fun writeRecovery(note: Note) {
        while (!note.closed && note.editor.busy) delay(100)
        if (note.closed || !note.unsaved) return
        val copy = note.copy
        copy.write(note.editor.recoveryData(copy.known), labelOf(note))
    }

    private fun labelOf(note: Note): String {
        val (ref, stamp) = note.ref to note.stamp
        return labelJson.encodeToString(
            Label(
                note.fileName, ref?.workspace, ref?.segments.orEmpty(), ref?.name,
                stamp?.size ?: 0, stamp?.modified ?: 0, stamp?.hash?.toList(),
            ),
        )
    }

    private fun parseLabel(text: String) = runCatching { labelJson.decodeFromString<Label>(text) }.getOrDefault(Label())

    /** The work is saved or not wanted. Later changes get a new copy. */
    private fun dropCopy(note: Note) {
        val old = note.copy
        note.copy = recovery.Copy()
        scope.launch { quietly { old.remove() } }
    }

    // Opening

    fun findOpen(ref: NoteRef): Note? = _list.find { it.ref == ref }

    /** The current tab if nothing is in it, otherwise a new one. */
    fun emptyTab(): Note = active?.takeIf { it.untouched } ?: add()

    /** Open a note of a workspace. Returns null if that failed; the user was told then, unless [quiet]. */
    suspend fun open(ref: NoteRef, quiet: Boolean = false): Note? {
        findOpen(ref)?.let {
            activate(it.id)
            return it
        }
        // A second tap waits for the first one
        val work = opening.getOrPut(ref) { scope.async { read(ref, quiet) } }
        try {
            return work.await()
        } finally {
            if (work.isCompleted) opening.remove(ref, work)
        }
    }

    private suspend fun read(ref: NoteRef, quiet: Boolean): Note? = try {
        val store = checkNotNull(options.store) { "The workspaces are not available." }
        val file = store.readNote(ref)
        val document = parse(file.bytes)
        show(document, ref.name, ref = ref, stamp = file.stamp)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        if (!quiet) options.message("${titleOf(ref.name)} could not be opened. ${reason(e)}", error = true)
        null
    }

    /** Open a file outside of the workspaces. */
    suspend fun open(uri: Uri): Note? {
        _list.find { it.uri == uri }?.let {
            activate(it.id)
            return it
        }
        return try {
            val file = files.read(uri)
            val document = parse(file.bytes)
            show(document, file.name, uri = uri, stamp = file.stamp)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            options.message("The file could not be opened. ${reason(e)}", error = true)
            null
        }
    }

    /** An empty file is a note nothing was written to yet: null. */
    private suspend fun parse(bytes: ByteArray): Snapshot? =
        if (bytes.isEmpty()) null else withContext(Dispatchers.Default) { Snapshot.read(bytes) }

    private fun show(document: Snapshot?, name: String, ref: NoteRef? = null, uri: Uri? = null, stamp: NoteStamp?): Note {
        val note = emptyTab()
        replace(note, document)
        place(note, name, ref, uri, stamp)
        return note
    }

    /** The document of a file takes the place of what is shown. It counts as saved. */
    private fun replace(note: Note, document: Snapshot?) {
        if (document != null) document.use { note.editor.load(it) } else note.editor.newDocument()
        markSaved(note, note.revision)
    }

    /** Show something that is not a note file, for example a converted one. It has no place yet. */
    fun showConverted(note: Note, document: Snapshot, name: String) {
        document.use { note.editor.load(it) }
        place(note, name)
        changed(note)
    }

    // Saving

    suspend fun save(note: Note): SaveResult {
        if (note.conflict) return SaveResult.FAILED
        note.autosave?.let {
            if (note.unsaved) it.changed()
            return if (it.flush()) SaveResult.SAVED else SaveResult.FAILED
        }
        val uri = note.uri ?: return SaveResult.NEEDS_PLACE
        return if (saveToFile(note, uri)) SaveResult.SAVED else SaveResult.FAILED
    }

    /** Write to a file outside of the workspaces. Returns false if that failed. */
    suspend fun saveToFile(note: Note, uri: Uri): Boolean {
        val before = note.saveState
        try {
            // Another app can have changed the file since it was read
            val stamp = note.stamp
            if (uri == note.uri && stamp != null && !files.isUnchanged(uri, stamp)) {
                setConflict(note)
                return false
            }
            note.saveState = SaveState.Saving
            val file = fileOf(note)
            val written = files.write(uri, file.bytes)
            markSaved(note, file.revision)
            place(note, written.name, uri = uri, stamp = written.stamp)
            options.message("Saved ${written.name}.")
            return true
        } catch (e: Exception) {
            if (note.saveState == SaveState.Saving) note.saveState = before
            if (e is CancellationException) throw e
            options.message("The file could not be saved. ${reason(e)}", error = true)
            return false
        }
    }

    /** Save as a new note in a workspace. An existing one is never replaced. */
    suspend fun saveToWorkspace(note: Note, workspace: String, segments: List<String>, name: String): Boolean = try {
        storeIn(note, workspace, segments, name)
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        options.message("The note could not be saved. ${reason(e)}", error = true)
        false
    }

    private suspend fun storeIn(note: Note, workspace: String, segments: List<String>, name: String): NoteRef {
        val store = checkNotNull(options.store) { "The workspaces are not available." }
        val file = fileOf(note)
        val entry = store.createNote(workspace, segments, name, file.bytes)
        val ref = NoteRef(workspace, segments.toList(), entry.name)
        val hash = withContext(Dispatchers.Default) { sha256Of(file.bytes) }
        markSaved(note, file.revision)
        place(note, entry.name, ref, stamp = NoteStamp(entry.size, entry.modified, hash))
        return ref
    }

    /** Make a new note in a folder and show it. It is a complete file at once, so that desktop can open it too. */
    suspend fun createIn(workspace: String, segments: List<String>): NoteRef = storeIn(emptyTab(), workspace, segments, "note")

    /** Write everything that is not stored yet: to its file, and to the recovery copy. For when the app is hidden. */
    suspend fun flushAll() {
        for (note in _list.filter { it.unsaved }) {
            // First, because it always works and is quick
            note.recovery.flush()
            if (options.autosave && !note.conflict) note.autosave?.flush()
        }
    }

    // Closing

    /** Returns false if the note is unsaved and the user has to decide. */
    suspend fun close(id: Long): Boolean {
        val note = _list.find { it.id == id } ?: return true
        if (note.unsaved) {
            val autosave = note.autosave?.takeIf { options.autosave && !note.conflict } ?: return false
            if (!autosave.flush() || note.unsaved) return false
        }
        remove(note)
        return true
    }

    /** Close without saving. */
    fun discard(id: Long) {
        val note = _list.find { it.id == id } ?: return
        dropCopy(note)
        remove(note)
    }

    private fun remove(note: Note) {
        val index = _list.indexOf(note)
        if (index < 0) return
        note.autosave?.close()
        note.autosave = null
        note.recovery.close()
        if (_list.size == 1) add()
        else if (note.id == activeId) activate(_list[if (index + 1 < _list.size) index + 1 else index - 1].id)
        _list.remove(note)
        note.closed = true
        note.editor.close()
        options.changed()
    }

    /** The window is gone. Recovery copies of unsaved notes stay. */
    fun closeAll() {
        for (note in _list) {
            note.autosave?.close()
            note.recovery.close()
            note.closed = true
            note.editor.close()
        }
        _list.clear()
    }

    // Changes from outside

    private fun setConflict(note: Note) {
        if (note.conflict) return
        note.conflict = true
        stopAutosave(note)
        note.saveState = SaveState.Failed(IllegalStateException("The file was changed elsewhere."))
    }

    /**
     * Look for notes in workspaces that others changed. Files outside of them are only looked at before
     * they are written, because that means reading them.
     */
    suspend fun checkFiles() {
        val store = options.store ?: return
        for (note in _list.toList()) {
            val ref = note.ref ?: continue
            val stamp = note.stamp ?: continue
            if (note.conflict || note.saveState == SaveState.Saving) continue
            try {
                if (store.isUnchanged(ref, stamp)) continue
                val exists = exists(store, ref)
                // Our own writes change the file as well, also while it is looked at
                if (note.closed || note.ref != ref || note.stamp !== stamp || note.saveState == SaveState.Saving) continue
                if (exists) setConflict(note) else lost(note)
            } catch (e: WorkspaceException) {
                // Without permission or while the storage is away, nothing is known about it
            }
        }
    }

    private suspend fun exists(store: WorkspaceStore, ref: NoteRef): Boolean = try {
        store.listFolder(ref.workspace, ref.segments).any { it.name == ref.name }
    } catch (e: WorkspaceException) {
        if (e.code != ErrorCode.FOLDER_NOT_FOUND && e.code != ErrorCode.WORKSPACE_NOT_FOUND) throw e
        false
    }

    /** `MINE` replaces the file, `THEIRS` loads it and drops the changes made here, `COPY` keeps both. */
    suspend fun solveConflict(note: Note, choice: ConflictChoice): Boolean {
        val (ref, uri) = note.ref to note.uri
        try {
            when (choice) {
                ConflictChoice.COPY -> {
                    if (ref != null) {
                        storeIn(note, ref.workspace, ref.segments, "${note.title} (copy)")
                        return true
                    }
                    // The user has to choose a new place
                    place(note, "${note.title} (copy)")
                    changed(note)
                    return false
                }
                ConflictChoice.THEIRS -> {
                    val revision = note.revision
                    val (bytes, stamp) = if (ref != null) {
                        val file = checkNotNull(options.store) { "The workspaces are not available." }.readNote(ref)
                        file.bytes to file.stamp
                    } else files.read(uri ?: return false).let { it.bytes to it.stamp }
                    val document = parse(bytes)
                    // Someone drew while the file was read: that was not part of the decision
                    if (note.closed || note.revision != revision) {
                        document?.close()
                        return false
                    }
                    replace(note, document)
                    place(note, note.fileName, ref, uri, stamp)
                    return true
                }
                ConflictChoice.MINE -> {
                    changed(note)
                    // Without a stamp, whatever is there is replaced
                    place(note, note.fileName, ref, uri, stamp = null)
                    return save(note) == SaveResult.SAVED
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            options.message("That did not work. ${reason(e)}", error = true)
            return false
        }
    }

    /** A note or a folder was moved or renamed. Open notes follow it. */
    fun followMove(from: NoteRef, to: NoteRef) {
        val old = from.segments + from.name
        for (note in _list) {
            val ref = note.ref ?: continue
            val path = ref.segments + ref.name
            if (ref.workspace != from.workspace || path.size < old.size || path.subList(0, old.size) != old) continue
            val new = to.segments + to.name + path.drop(old.size)
            // The content is the same, so the stamp still fits: it is compared by hash
            val stamp = note.stamp
            val conflict = note.conflict
            place(note, new.last(), NoteRef(to.workspace, new.dropLast(1), new.last()), stamp = stamp)
            if (conflict) setConflict(note)
        }
    }

    /** A note or a folder was deleted. Open notes stay, but have no place any more. */
    fun forget(where: NoteRef) {
        val gone = where.segments + where.name
        for (note in _list.toList()) {
            val ref = note.ref ?: continue
            if (ref.workspace == where.workspace && (ref.segments + ref.name).take(gone.size) == gone) lost(note)
        }
    }

    /** A workspace was removed. */
    fun forgetWorkspace(id: String) {
        for (note in _list.toList()) if (note.ref?.workspace == id) lost(note)
    }

    private fun lost(note: Note) {
        place(note, note.fileName)
        changed(note)
        options.message("The file of ${note.title} was removed. The note is still open here, but not saved.", error = true)
    }

    // Recovery

    suspend fun findUnsaved(): List<UnsavedNote> =
        quietly { recovery.find().map { UnsavedNote(it.id, it.time, titleOf(parseLabel(it.label).name)) } }.orEmpty()

    /** Open an unsaved note again. The old copy is kept until a new one is written. */
    suspend fun restore(id: String): Boolean {
        try {
            val label = parseLabel(recovery.find().find { it.id == id }?.label ?: return false)
            val content = recovery.read(id)
            val (ref, stamp) = label.ref to label.stamp
            val store = options.store
            val unchanged = if (ref != null && stamp != null && store != null) quietly { store.isUnchanged(ref, stamp) } == true else false
            val exists = unchanged || ref != null && store != null && quietly { exists(store, ref) } == true

            // Back to its old place, unless it is open with other changes
            val open = ref?.let(::findOpen)
            val note = if (open != null && !open.unsaved) open.also { activate(it.id) } else emptyTab()
            val missing = content.document.use { note.editor.load(it, content.images) }
            changed(note)
            if (exists && (open == null || open === note)) {
                place(note, ref!!.name, ref, stamp = stamp)
                if (!unchanged) setConflict(note)
            } else place(note, label.name)
            if (note.recovery.flush()) recovery.discard(id)
            if (missing > 0) options.message("${note.title}: $missing pictures could not be restored.", error = true)
            return true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            options.message("The note could not be restored. ${reason(e)}", error = true)
            return false
        }
    }

    suspend fun deleteUnsaved(id: String) {
        quietly { recovery.discard(id) }
    }

    private suspend fun <T> quietly(work: suspend () -> T): T? = try {
        work()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        android.util.Log.w("Notes", e)
        null
    }

    private fun reason(e: Exception) = e.message?.takeIf { it.isNotBlank() } ?: "Please try again."

    private companion object {
        /** Notes that take long to save are saved less often. The recovery copy covers the time. */
        const val SAVE_PAUSE_MIN_MS = 3000L
        const val SAVE_PAUSE_MAX_MS = 60_000L
        const val SAVE_PAUSE_FACTOR = 10
        const val RECOVERY_PAUSE_MS = 1500L
        const val RECOVERY_LONGEST_MS = 10_000L
    }
}
