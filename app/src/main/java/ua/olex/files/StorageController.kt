package ua.olex.files

import android.content.pm.PackageManager
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import ua.olex.files.fs.FileSystem
import ua.olex.files.model.FileEntry
import ua.olex.files.ops.StorageReport
import ua.olex.files.ops.StorageScan

/** Which list of Storage is open. */
enum class StorageList(val title: String) {
    LargestFolders("Largest folders"), LargestFiles("Largest files"), Duplicates("Duplicates"), OldDownloads("Old downloads"), EmptyFolders("Empty folders"), InstalledApks("Installed APKs")
}

sealed interface StorageState {
    data object Idle : StorageState
    data class Scanning(val files: Int) : StorageState
    data class Ready(val report: StorageReport, val installedApks: List<FileEntry>) : StorageState
    data class Failed(val message: String) : StorageState
}

/** One list of Storage: rows, and for duplicates the groups they belong to (so "keep one" knows what to leave). */
data class StorageRows(val entries: List<FileEntry>, val groups: List<List<FileEntry>> = emptyList(), val sizes: Map<String, Long> = emptyMap(), val loading: Boolean = false)

/**
 * The scan behind the Storage page. It runs only while the page is open ([start]) and stops when it is
 * left ([cancel]); nothing is kept between visits, and the duplicates are hashed only when asked for.
 */
class StorageController(
    private val fs: FileSystem,
    private val roots: () -> List<String>,
    private val scope: CoroutineScope,
    private val installed: (apkPath: String) -> Boolean = { false },
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val _state = MutableStateFlow<StorageState>(StorageState.Idle)
    val state: StateFlow<StorageState> = _state
    private val _duplicates = MutableStateFlow<StorageRows?>(null)
    val duplicates: StateFlow<StorageRows?> = _duplicates
    private var job: Job? = null
    private var hashing: Job? = null

    fun start() {
        if (_state.value is StorageState.Ready || job?.isActive == true) return
        refresh()
    }

    fun refresh() {
        job?.cancel(); hashing?.cancel(); _duplicates.value = null
        _state.value = StorageState.Scanning(0)
        job = scope.launch(io) {
            val ctx = currentCoroutineContext()
            var n = 0
            try {
                val report = StorageScan.scan(fs, roots(), oldBefore = clock() - 90L * 24 * 3600 * 1000, checkpoint = { ctx.ensureActive(); if (++n % 500 == 0) _state.value = StorageState.Scanning(n) })
                _state.value = StorageState.Ready(report, report.apks.filter { installed(it.path) })
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (e: Throwable) {
                android.util.Log.e("FilesStorage", "scan failed", e)
                _state.value = StorageState.Failed(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    fun cancel() { job?.cancel(); hashing?.cancel(); if (_state.value is StorageState.Scanning) _state.value = StorageState.Idle }

    /** Hashes the same-size files (once) and publishes the groups of identical ones. */
    fun loadDuplicates() {
        val ready = _state.value as? StorageState.Ready ?: return
        if (_duplicates.value != null || hashing?.isActive == true) return
        _duplicates.value = StorageRows(emptyList(), loading = true)
        hashing = scope.launch(io) {
            val ctx = currentCoroutineContext()
            val groups = StorageScan.duplicates(fs, ready.report.sameSize) { ctx.ensureActive() }
            _duplicates.value = StorageRows(groups.flatten(), groups)
        }
    }

    /** Takes trashed or deleted paths out of what is shown, without another scan. */
    fun forget(paths: Set<String>) {
        val s = _state.value as? StorageState.Ready ?: return
        val r = s.report
        fun keep(e: FileEntry) = e.path !in paths && paths.none { p -> e.path.startsWith("$p/") }
        _state.value = StorageState.Ready(StorageReport(r.byCategory, r.totalBytes - r.largestFiles.filter { !keep(it) }.sumOf { it.size },
            r.largestFolders.filter { keep(it.first) }, r.largestFiles.filter(::keep), r.sameSize.map { g -> g.filter(::keep) }.filter { it.size > 1 }, r.oldDownloads.filter(::keep), r.emptyFolders.filter(::keep), r.apks.filter(::keep)), s.installedApks.filter(::keep))
        _duplicates.value?.let { d -> val groups = d.groups.map { g -> g.filter(::keep) }.filter { it.size > 1 }; _duplicates.value = StorageRows(groups.flatten(), groups) }
    }
}

/** Whether the app inside an APK file is already installed at that version or newer. */
fun apkInstalled(pm: PackageManager, apkPath: String): Boolean = try {
    val file = pm.getPackageArchiveInfo(apkPath, 0)
    val have = file?.packageName?.let { pm.getPackageInfo(it, 0) }
    have != null && file != null && have.longVersionCode >= file.longVersionCode
} catch (_: Exception) { false }
