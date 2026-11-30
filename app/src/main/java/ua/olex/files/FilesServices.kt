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
) {
    fun fileOf(entry: FileEntry): File = fs.toFile(entry.path)
}

@Composable
fun rememberFilesServices(): FilesServices {
    val context = LocalContext.current.applicationContext
    return remember(context) { createFilesServices(context) }
}

fun createFilesServices(context: Context): FilesServices {
    val fs = LocalFileSystem(File("/"))
    return FilesServices(
        fs = fs, prefs = FilesPrefs(context), thumbnails = Thumbnails(context, { fs.toFile(it.path) }),
        volumes = { volumes(context) }, shortcuts = ::shortcuts, recent = { recentFiles(context) },
        launcher = SystemLauncher(context), hasAccess = { Environment.isExternalStorageManager() },
    )
}
