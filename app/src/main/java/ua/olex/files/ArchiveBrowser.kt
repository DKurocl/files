package ua.olex.files

import java.io.File
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ua.olex.files.archive.ArchiveEntry
import ua.olex.files.archive.ArchiveFormat
import ua.olex.files.archive.Archives
import ua.olex.files.archive.PasswordRequired
import ua.olex.files.archive.WrongPassword
import ua.olex.files.model.FileEntry
import ua.olex.files.model.SortOrder
import ua.olex.files.model.Sorting

sealed interface ArchiveState {
    data object Loading : ArchiveState
    data class NeedsPassword(val wrong: Boolean) : ArchiveState
    data class Failed(val message: String) : ArchiveState
    /** [folder] is the archive folder being looked at ("" for the top); [shown] is its content as file entries (paths inside the archive), sorted. */
    data class Ready(val format: ArchiveFormat, val entries: List<ArchiveEntry>, val folder: String, val shown: List<FileEntry>, val selection: Set<String>, val protected: Boolean) : ArchiveState
}

/** Looking inside one archive like a folder tree: which folder, what is selected, whether a password is needed. The archive is read once to list it; extracting reads it again. */
class ArchiveBrowser(val file: File, private val tempDir: File, private val scope: CoroutineScope, private val io: CoroutineDispatcher = Dispatchers.IO) {
    private val _state = MutableStateFlow<ArchiveState>(ArchiveState.Loading)
    val state: StateFlow<ArchiveState> = _state

    /** The password that worked, kept for extracting. */
    var password: CharArray? = null
        private set

    fun open(typed: String? = null) {
        _state.value = ArchiveState.Loading
        scope.launch {
            val chars = typed?.toCharArray()
            val result = withContext(io) { runCatching { Archives.open(file, tempDir, chars).use { Triple(it.format, it.entries, it.needsPassword) } } }
            result.fold({ (format, entries, protected) ->
                // A protected archive that lists without a password (ZIP) still gets asked at once, so extracting never stops half way for it.
                if (protected && chars == null) { _state.value = ArchiveState.NeedsPassword(wrong = false); return@fold }
                password = chars
                _state.value = ArchiveState.Ready(format, entries, "", listing(entries, ""), emptySet(), protected)
            }, { e ->
                _state.value = when (e) {
                    is WrongPassword -> ArchiveState.NeedsPassword(wrong = true)
                    is PasswordRequired -> ArchiveState.NeedsPassword(wrong = typed != null)
                    else -> ArchiveState.Failed(e.message ?: "Could not open this archive")
                }
            })
        }
    }

    private fun listing(entries: List<ArchiveEntry>, folder: String): List<FileEntry> =
        Sorting.sort(entries.filter { it.path.substringBeforeLast('/', "") == folder }.map { FileEntry(it.path, it.isDirectory, maxOf(it.size, 0), it.modified) }, SortOrder())

    private fun ready(change: (ArchiveState.Ready) -> ArchiveState.Ready) = _state.update { if (it is ArchiveState.Ready) change(it) else it }

    fun enter(folder: String) = ready { it.copy(folder = folder, shown = listing(it.entries, folder), selection = emptySet()) }

    /** Back inside the archive: clear the selection, else up a folder. False at the top, where back leaves the archive. */
    fun up(): Boolean {
        val s = _state.value as? ArchiveState.Ready ?: return false
        if (s.selection.isNotEmpty()) { clearSelection(); return true }
        if (s.folder.isEmpty()) return false
        enter(s.folder.substringBeforeLast('/', ""))
        return true
    }

    fun toggle(path: String) = ready { it.copy(selection = if (path in it.selection) it.selection - path else it.selection + path) }
    fun clearSelection() = ready { it.copy(selection = emptySet()) }
    fun selectAll() = ready { it.copy(selection = it.shown.map { e -> e.path }.toSet()) }

    /** The paths to extract: the selection, or null for everything. */
    val selected: Set<String>? get() = (_state.value as? ArchiveState.Ready)?.selection?.takeIf { it.isNotEmpty() }
}

/** Names that mean an archive Files can open inside itself; the content is checked when it is opened. */
fun looksLikeArchive(name: String): Boolean = name.lowercase().let { n ->
    listOf(".zip", ".7z", ".rar", ".tar", ".tar.gz", ".tgz", ".tar.xz", ".txz", ".tar.bz2", ".tbz2", ".tbz", ".gz", ".xz", ".bz2", ".cbz", ".cbr").any { n.endsWith(it) }
}

/** The name an archive unpacks into by default: "Photos.tar.gz" is "Photos". */
fun archiveStem(name: String): String {
    val lower = name.lowercase()
    val ext = listOf(".tar.gz", ".tar.xz", ".tar.bz2", ".tgz", ".txz", ".tbz2", ".tbz", ".zip", ".7z", ".rar", ".tar", ".gz", ".xz", ".bz2", ".cbz", ".cbr").firstOrNull { lower.endsWith(it) && name.length > it.length }
    return if (ext != null) name.dropLast(ext.length) else name
}
