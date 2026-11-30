package ua.olex.files

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ua.olex.files.fs.FileSystem
import ua.olex.files.fs.FsError
import ua.olex.files.fs.FsException
import ua.olex.files.model.FileEntry
import ua.olex.files.model.Paths
import ua.olex.files.model.SortKey
import ua.olex.files.model.SortOrder
import ua.olex.files.model.Sorting

/** Everything the browse screens show. [path] null is the home page. [entries] is [raw] filtered and sorted. */
data class BrowseState(
    val path: String? = null,
    val raw: List<FileEntry> = emptyList(),
    val entries: List<FileEntry> = emptyList(),
    val loading: Boolean = false,
    val error: FsError? = null,
    val selection: Set<String> = emptySet(),
    val sort: SortOrder = SortOrder(),
    val showHidden: Boolean = false,
    val grid: Boolean = false,
    val bookmarks: List<String> = emptyList(),
    /** Copied or cut files waiting for a folder to be pasted into. */
    val clip: Clip? = null,
    /** One line about what just happened or failed, until it is dismissed. */
    val notice: String? = null,
)

data class Clip(val paths: List<String>, val move: Boolean)

/**
 * The browse logic, away from the screens: which folder is open, what it holds, how it is sorted, what
 * is selected. [roots] are the volume roots; going up from one returns to the home page.
 */
class BrowseViewModel(
    private val fs: FileSystem,
    private val prefs: FilesPrefs,
    private val roots: () -> Set<String>,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    private val _state = MutableStateFlow(BrowseState(sort = prefs.sort, showHidden = prefs.showHidden, grid = prefs.grid, bookmarks = prefs.bookmarks))
    val state: StateFlow<BrowseState> = _state
    private var loadJob: Job? = null

    private fun BrowseState.publish(): BrowseState = copy(entries = Sorting.sort(raw.filter { showHidden || !it.isHidden }, sort))

    fun showHome() { loadJob?.cancel(); _state.update { it.copy(path = null, raw = emptyList(), entries = emptyList(), loading = false, error = null, selection = emptySet()) } }

    fun open(path: String) {
        val target = Paths.normalize(path)
        loadJob?.cancel()
        _state.update { it.copy(path = target, loading = true, error = null, selection = emptySet()) }
        loadJob = viewModelScope.launch {
            val result = withContext(io) { runCatching { fs.list(target) } }
            _state.update { current ->
                if (current.path != target) current
                else result.fold(
                    { current.copy(raw = it, loading = false, error = null).publish() },
                    { e -> current.copy(raw = emptyList(), entries = emptyList(), loading = false, error = (e as? FsException)?.error ?: FsError.Io) },
                )
            }
        }
    }

    fun refresh() { _state.value.path?.let(::open) }

    /** Back: clear the selection, else go up a level, else to the home page from a volume root. False when there is nothing to go back to. */
    fun up(): Boolean {
        val s = _state.value
        if (s.selection.isNotEmpty()) { clearSelection(); return true }
        val path = s.path ?: return false
        val parent = Paths.parent(path)
        if (parent == null || path in roots()) showHome() else open(parent)
        return true
    }

    fun toggle(path: String) = _state.update { it.copy(selection = if (path in it.selection) it.selection - path else it.selection + path) }
    fun clearSelection() = _state.update { it.copy(selection = emptySet()) }
    fun selectAll() = _state.update { it.copy(selection = it.entries.map { e -> e.path }.toSet()) }
    fun invertSelection() = _state.update { it.copy(selection = it.entries.map { e -> e.path }.toSet() - it.selection) }

    fun setSort(order: SortOrder) { prefs.sort = order; _state.update { it.copy(sort = order).publish() } }
    fun setShowHidden(on: Boolean) { prefs.showHidden = on; _state.update { it.copy(showHidden = on, selection = emptySet()).publish() } }
    fun setGrid(on: Boolean) { prefs.grid = on; _state.update { it.copy(grid = on) } }

    fun copySelection() = _state.update { it.copy(clip = Clip(it.selection.toList(), false), selection = emptySet()) }
    fun cutSelection() = _state.update { it.copy(clip = Clip(it.selection.toList(), true), selection = emptySet()) }
    fun clearClip() = _state.update { it.copy(clip = null) }
    fun say(message: String) = _state.update { it.copy(notice = message) }
    fun dismissNotice() = _state.update { it.copy(notice = null) }

    private fun nameProblem(name: String): String? = when {
        name.isBlank() -> "The name is empty."
        '/' in name -> "A name cannot contain a slash."
        name == "." || name == ".." -> "That name is not allowed."
        else -> null
    }

    /** Runs a file system change off the main thread, then reloads the folder; a failure becomes a notice. */
    private fun change(failure: String, block: () -> Unit) {
        viewModelScope.launch {
            val result = withContext(io) { runCatching(block) }
            result.onFailure { e -> say(if ((e as? FsException)?.error == FsError.AlreadyExists) "$failure It already exists." else "$failure ${e.message ?: "Something went wrong."}") }
            refresh()
        }
    }

    fun createFolder(name: String) {
        val dir = _state.value.path ?: return
        nameProblem(name)?.let { say(it); return }
        change("Could not create the folder.") { fs.mkdir(Paths.join(dir, name.trim())) }
    }

    fun createFile(name: String) {
        val dir = _state.value.path ?: return
        nameProblem(name)?.let { say(it); return }
        change("Could not create the file.") {
            val path = Paths.join(dir, name.trim())
            if (fs.stat(path) != null) throw FsException(FsError.AlreadyExists, "Already exists")
            fs.openWrite(path).close()
        }
    }

    fun rename(path: String, newName: String) {
        nameProblem(newName)?.let { say(it); return }
        val parent = Paths.parent(path) ?: return
        change("Could not rename.") { fs.rename(path, Paths.join(parent, newName.trim())) }
        clearSelection()
    }

    fun renameBatch(plan: ua.olex.files.model.RenamePlan) {
        val dir = _state.value.path ?: return
        if (!plan.ok || plan.renames.isEmpty()) return
        change("Could not rename.") { ua.olex.files.ops.Renamer.apply(fs, dir, plan.renames) }
        clearSelection()
    }

    fun toggleBookmark(path: String) {
        val p = Paths.normalize(path)
        val next = _state.value.bookmarks.let { if (p in it) it - p else it + p }
        prefs.bookmarks = next
        _state.update { it.copy(bookmarks = next) }
    }
}

/** The sort choices the options page offers, in the words the owner sees. */
val sortChoices: List<Pair<String, SortOrder>> = listOf(
    "Name, A to Z" to SortOrder(SortKey.Name, false),
    "Name, Z to A" to SortOrder(SortKey.Name, true),
    "Newest first" to SortOrder(SortKey.Modified, true),
    "Oldest first" to SortOrder(SortKey.Modified, false),
    "Largest first" to SortOrder(SortKey.Size, true),
    "Smallest first" to SortOrder(SortKey.Size, false),
    "Type" to SortOrder(SortKey.Type, false),
)
