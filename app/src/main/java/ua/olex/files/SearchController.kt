package ua.olex.files

import android.content.Context
import android.provider.MediaStore
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import ua.olex.files.fs.FileSystem
import ua.olex.files.model.Category
import ua.olex.files.model.FileEntry
import ua.olex.files.model.Search
import ua.olex.files.model.SearchFilter
import ua.olex.files.ops.Searcher

/** The filters as the owner picks them: one choice from each row. */
val typeChoices = listOf<Pair<String, Category?>>("Any type" to null, "Images" to Category.Images, "Video" to Category.Video, "Audio" to Category.Audio, "Documents" to Category.Documents, "APKs" to Category.Apks, "Archives" to Category.Archives)
val sizeChoices = listOf("Any size" to 0L, "1 MB+" to 1_048_576L, "10 MB+" to 10_485_760L, "100 MB+" to 104_857_600L, "1 GB+" to 1_073_741_824L)
val dateChoices = listOf("Any time" to 0L, "Today" to 1L, "7 days" to 7L, "30 days" to 30L, "12 months" to 365L)

data class SearchState(val query: String = "", val type: Int = 0, val size: Int = 0, val date: Int = 0, val results: List<FileEntry> = emptyList(), val searching: Boolean = false, val capped: Boolean = false) {
    fun filter(now: Long): SearchFilter = SearchFilter(typeChoices[type].second, sizeChoices[size].second, dateChoices[date].second.let { if (it == 0L) 0 else now - it * 24 * 3600 * 1000 })
}

/**
 * Live search: every keystroke or filter change restarts it. Indexed media comes first from MediaStore
 * (instant), then a walk of the roots finds the rest; nothing is indexed in the background, and the walk
 * stops when the query changes or the screen is left ([cancel]).
 */
class SearchController(
    private val fs: FileSystem,
    private val roots: () -> List<String>,
    private val scope: CoroutineScope,
    private val media: (List<String>) -> List<FileEntry> = { emptyList() },
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val clock: () -> Long = System::currentTimeMillis,
    private val debounceMs: Long = 250,
) {
    private val _state = MutableStateFlow(SearchState())
    val state: StateFlow<SearchState> = _state
    private var job: Job? = null

    fun setQuery(q: String) { _state.value = _state.value.copy(query = q); restart() }
    fun setType(i: Int) { _state.value = _state.value.copy(type = i); restart() }
    fun setSize(i: Int) { _state.value = _state.value.copy(size = i); restart() }
    fun setDate(i: Int) { _state.value = _state.value.copy(date = i); restart() }

    fun cancel() { job?.cancel(); _state.value = _state.value.copy(searching = false) }

    private fun restart() {
        job?.cancel()
        val s = _state.value
        val words = Search.words(s.query)
        if (words.isEmpty()) { _state.value = s.copy(results = emptyList(), searching = false, capped = false); return }
        _state.value = s.copy(searching = true, results = emptyList(), capped = false)
        job = scope.launch(io) {
            delay(debounceMs)
            val filter = s.filter(clock())
            val seen = HashSet<String>()
            val found = ArrayList<FileEntry>()
            var lastPublish = 0L
            fun publish(done: Boolean) {
                val ordered = Search.order(found, words).take(MAX)
                _state.value = _state.value.copy(results = ordered, searching = !done, capped = found.size > MAX)
                lastPublish = clock()
            }
            val ctx = currentCoroutineContext()
            for (e in media(words)) if (Search.matches(e, words, filter) && seen.add(e.path)) found += e
            if (found.isNotEmpty()) publish(false)
            runCatching {
                Searcher.search(fs, roots(), s.query, filter, checkpoint = { ctx.ensureActive() }) { e ->
                    if (seen.add(e.path)) found += e
                    if (clock() - lastPublish > 200 && found.size <= MAX * 2) publish(false)
                }
            }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
            publish(true)
        }
    }

    private companion object { const val MAX = 500 }
}

/** MediaStore knows every image, video and audio file by name already, so those results need no walk. */
class MediaIndex(private val context: Context) {
    @Suppress("DEPRECATION")
    fun find(words: List<String>): List<FileEntry> {
        val out = ArrayList<FileEntry>()
        val collection = MediaStore.Files.getContentUri("external")
        val projection = arrayOf(MediaStore.Files.FileColumns.DATA, MediaStore.Files.FileColumns.SIZE, MediaStore.Files.FileColumns.DATE_MODIFIED)
        val selection = (words.map { "${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE ? ESCAPE '\\'" } + "${MediaStore.Files.FileColumns.MEDIA_TYPE} IN (1, 2, 3)").joinToString(" AND ")
        val args = words.map { "%" + it.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%" }.toTypedArray()
        try {
            context.contentResolver.query(collection, projection, selection, args, null)?.use { c ->
                while (c.moveToNext() && out.size < 1000) {
                    val path = c.getString(0) ?: continue
                    out += FileEntry(path, false, c.getLong(1), c.getLong(2) * 1000)
                }
            }
        } catch (_: SecurityException) { }
        return out
    }
}
