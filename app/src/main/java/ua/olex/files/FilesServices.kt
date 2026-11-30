package ua.olex.files

import android.content.Context
import android.os.Environment
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import java.io.File
import ua.olex.files.fs.LocalFileSystem
import ua.olex.files.model.FileEntry

/** Everything the screens talk to outside themselves, built once; tests pass fakes. */
class FilesServices(
    val fs: LocalFileSystem,
    val prefs: FilesPrefs,
    val thumbnails: Thumbnails,
    val volumes: () -> List<Volume>,
    val shortcuts: (primary: String) -> List<Pair<String, String>>,
    val recent: () -> List<FileEntry>,
    val launcher: Launcher,
    val hasAccess: () -> Boolean,
    val center: ua.olex.files.ops.OperationCenter,
    val broker: ConflictBroker,
    val ops: OpsController,
    /** Where archives unpack what cannot stream, and where files opened from inside an archive are put. */
    val tempDir: File = File(System.getProperty("java.io.tmpdir") ?: "/tmp", "files-temp"),
) {
    val archives: ArchiveOps by lazy { ArchiveOps(ops, center, broker, fs, tempDir) }
    fun fileOf(entry: FileEntry): File = fs.toFile(entry.path)
}

@Composable
fun rememberFilesServices(): FilesServices {
    val context = LocalContext.current.applicationContext
    return remember(context) { (context as FilesApplication).services }
}

fun createFilesServices(context: Context): FilesServices {
    val fs = LocalFileSystem(File("/"))
    val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default)
    val center = ua.olex.files.ops.OperationCenter(ua.olex.files.ops.OperationEngine(fs, scope))
    val broker = ConflictBroker()
    val trash = ua.olex.files.ops.Trash(fs, { volumes(context).map { it.path } })
    return FilesServices(
        fs = fs, prefs = FilesPrefs(context), thumbnails = Thumbnails(context, { fs.toFile(it.path) }),
        volumes = { volumes(context) }, shortcuts = ::shortcuts, recent = { recentFiles(context) },
        launcher = SystemLauncher(context), hasAccess = { Environment.isExternalStorageManager() },
        center = center, broker = broker, ops = OpsController(context, center, broker, trash, scope), tempDir = File(context.cacheDir, "archives"),
    )
}
