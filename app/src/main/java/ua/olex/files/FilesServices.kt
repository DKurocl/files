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
    /** What the screens and operations list and write through: [fs], plus Android/data and Android/obb through Shizuku when it is ready. */
    val browseFs: ua.olex.files.fs.FileSystem = fs,
    val shizuku: ua.olex.files.fs.shizuku.ShizukuGateway = ua.olex.files.fs.shizuku.FixedShizuku(),
    /** Which folders need Shizuku (Android/data and Android/obb); tests point it at a temporary folder. */
    val isAppDataPath: (String) -> Boolean = ua.olex.files.fs.RoutingFileSystem.Companion::isAppDataPath,
    /** The saved network places (passwords encrypted) and the mounts that open them; connections close when Files is left alone. */
    val places: ua.olex.files.network.PlaceStore? = null,
    val mounts: ua.olex.files.network.NetworkMountFileSystem? = null,
) {
    val archives: ArchiveOps by lazy { ArchiveOps(ops, center, broker, browseFs, tempDir) }
    fun fileOf(entry: FileEntry): File = fs.toFile(entry.path)
}

@Composable
fun rememberFilesServices(): FilesServices {
    val context = LocalContext.current.applicationContext
    return remember(context) { (context as FilesApplication).services }
}

fun createFilesServices(context: Context): FilesServices {
    val fs = LocalFileSystem(File("/"))
    val shizuku = ua.olex.files.fs.shizuku.ShizukuHost(context)
    val appData = ua.olex.files.fs.RoutingFileSystem.appDataExcept(context.packageName)
    val routed = ua.olex.files.fs.RoutingFileSystem(fs, ua.olex.files.fs.shizuku.ShizukuFileSystem({ shizuku.service }), appData)
    val placePrefs = context.getSharedPreferences("places", Context.MODE_PRIVATE)
    val places = ua.olex.files.network.PlaceStore(placePrefs, ua.olex.files.network.CredentialVault(placePrefs, ::keystoreKey))
    val mounts = ua.olex.files.network.NetworkMountFileSystem(routed, { id ->
        places.get(id)?.let { p -> ua.olex.files.network.PlaceConnector.connect(p, places.password(id).orEmpty(), File(context.cacheDir, "webdav")) { places.rememberHostKey(id, it) } }
    })
    val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default)
    val center = ua.olex.files.ops.OperationCenter(ua.olex.files.ops.OperationEngine(mounts, scope))
    val broker = ConflictBroker()
    val trash = ua.olex.files.ops.Trash(mounts, { volumes(context).map { it.path } })
    return FilesServices(
        fs = fs, prefs = FilesPrefs(context), thumbnails = Thumbnails(context, { fs.toFile(it.path) }),
        volumes = { volumes(context) }, shortcuts = ::shortcuts, recent = { recentFiles(context) },
        launcher = SystemLauncher(context), hasAccess = { Environment.isExternalStorageManager() },
        center = center, broker = broker, ops = OpsController(context, center, broker, trash, scope), tempDir = File(context.cacheDir, "archives"), browseFs = mounts, shizuku = shizuku, places = places, mounts = mounts, isAppDataPath = appData,
    )
}
