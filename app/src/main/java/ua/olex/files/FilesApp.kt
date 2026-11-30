package ua.olex.files

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import ua.olex.family.FamilyNavBar
import ua.olex.family.NavItem
import ua.olex.files.fs.FsError
import ua.olex.files.fs.shizuku.ShizukuState
import ua.olex.files.model.Conflicts
import ua.olex.files.network.Place
import ua.olex.files.network.PlaceConnector
import ua.olex.files.ops.OpState
import ua.olex.files.ops.OperationCenter
import ua.olex.files.ops.TrashItem
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ua.olex.family.EmptyState
import ua.olex.family.Glyph
import ua.olex.family.PageScaffold
import ua.olex.files.model.FileEntry
import ua.olex.files.model.Paths

/** Files needs "All files access" before it can show anything: one page that asks, and sends the owner to the system settings. */
@Composable
fun AccessGate(services: FilesServices, content: @Composable () -> Unit) {
    var granted by remember { mutableStateOf(services.hasAccess()) }
    LifecycleResumeEffect(Unit) { granted = services.hasAccess(); onPauseOrDispose { } }
    if (granted) content()
    else PageScaffold("Files", onBack = null) {
        EmptyState(Glyph.FOLDER, "Files needs access to all files",
            "Files shows and manages every folder on the phone, including Downloads and other apps' shared folders. Android asks you to allow this once, on its own settings page.",
            action = "Open settings", onAction = services.launcher::openAccessSettings)
    }
}

/** The dialogs a folder can raise: what to create, a rename, the more menu, a delete that cannot be undone. */
private sealed interface FolderDialog {
    data object New : FolderDialog
    data object More : FolderDialog
    data class Rename(val path: String) : FolderDialog
    data class DeleteForever(val paths: List<String>) : FolderDialog
    data class Compress(val paths: List<String>) : FolderDialog
}

private class PlaceDialogState(val place: Place?)

private sealed interface ArchiveDialog {
    data object Extract : ArchiveDialog
}

/** How many operations have finished: the folder reloads when it grows, so a paste shows up without a pull to refresh. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
private fun finishedCount(center: OperationCenter): Flow<Int> = center.operations.flatMapLatest { list ->
    if (list.isEmpty()) flowOf(0) else combine(list.map { it.progress }) { all -> all.count { it.finished } }
}

/**
 * The route: the home page, a folder (the view model's path), a picture or file being previewed, the
 * view options, the trash, an item's properties or the batch rename page. Back goes up one step; the
 * folder screens keep their scroll position.
 */
@Composable
fun FilesApp(services: FilesServices, vm: BrowseViewModel) {
    AccessGate(services) {
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        val state by vm.state.collectAsState()
        var preview by rememberSaveable { mutableStateOf<String?>(null) }
        var options by rememberSaveable { mutableStateOf(false) }
        var trashOpen by rememberSaveable { mutableStateOf(false) }
        var properties by rememberSaveable { mutableStateOf<String?>(null) }
        var batch by rememberSaveable { mutableStateOf(false) }
        var settingsOpen by rememberSaveable { mutableStateOf(false) }
        var tab by rememberSaveable { mutableIntStateOf(0) }
        val search = remember { SearchController(services.browseFs, { services.volumes().map { it.path } }, scope, MediaIndex(context)::find) }
        val searchState by search.state.collectAsState()
        val storage = remember { StorageController(services.browseFs, { services.volumes().map { it.path } }, scope, { apkInstalled(context.packageManager, it) }) }
        val storageState by storage.state.collectAsState()
        val duplicates by storage.duplicates.collectAsState()
        var storageList by rememberSaveable { mutableStateOf<StorageList?>(null) }
        var storageSelection by remember { mutableStateOf(emptySet<String>()) }
        var storageNotice by remember { mutableStateOf<String?>(null) }
        val appsSource = remember { AppsSource(context) }
        val apps = remember { AppsController(appsSource, scope) }
        val appsState by apps.state.collectAsState()
        var appDetail by rememberSaveable { mutableStateOf<String?>(null) }
        var appsPermissions by rememberSaveable { mutableStateOf(false) }
        var appNotice by remember { mutableStateOf<String?>(null) }
        var appConfirm by remember { mutableStateOf<Pair<AppAction, AppItem>?>(null) }
        var placeDialog by remember { mutableStateOf<PlaceDialogState?>(null) }
        var placeTest by remember { mutableStateOf<String?>(null) }
        var placeTick by remember { mutableIntStateOf(0) }
        var archive by rememberSaveable { mutableStateOf<String?>(null) }
        var archiveDialog by remember { mutableStateOf<ArchiveDialog?>(null) }
        var archiveNotice by remember { mutableStateOf<String?>(null) }
        val browser = remember(archive) { archive?.let { ArchiveBrowser(File(it), scope).also(ArchiveBrowser::open) } }
        val archiveState by (browser?.state ?: remember { MutableStateFlow<ArchiveState>(ArchiveState.Loading) }).collectAsState()
        var dialog by remember { mutableStateOf<FolderDialog?>(null) }
        var trashTick by remember { mutableIntStateOf(0) }
        var trashNotice by remember { mutableStateOf<String?>(null) }
        val operations by services.center.operations.collectAsState()
        val conflict by services.broker.pending.collectAsState()
        val volumes by produceState(emptyList<Volume>()) { value = withContext(Dispatchers.IO) { services.volumes() } }
        val home by produceState(HomeData.Empty, volumes, placeTick) {
            value = withContext(Dispatchers.IO) {
                val primary = volumes.firstOrNull { !it.removable }?.path
                HomeData(volumes, if (primary != null) services.shortcuts(primary) else emptyList(), services.recent(), services.places?.all().orEmpty())
            }
        }
        val trashItems by produceState(emptyList<TrashItem>(), trashTick, trashOpen) { if (trashOpen) value = withContext(Dispatchers.IO) { services.ops.trash.items() } }
        val shizukuState by services.shizuku.state.collectAsState()
        LifecycleResumeEffect(Unit) { services.shizuku.refresh(); onPauseOrDispose { } }
        LaunchedEffect(shizukuState) { if (shizukuState == ShizukuState.Ready && state.error == FsError.PermissionDenied) vm.refresh() }
        val appDataNotice = if (state.error == FsError.PermissionDenied && state.path?.let(services.isAppDataPath) == true) AppDataNotice.of(shizukuState) else null
        // No network is held while Files is out of sight with nothing running.
        androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_STOP) { if (services.center.active.isEmpty()) services.mounts?.releaseAll() }
        val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
        fun beforeOperation() {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        LaunchedEffect(Unit) { withContext(Dispatchers.IO) { runCatching { services.ops.trash.purge() }; runCatching { services.tempDir.deleteRecursively() } } }
        val finished by produceState(0, services.center) { finishedCount(services.center).collect { value = it } }
        LaunchedEffect(finished) { if (finished > 0) vm.refresh() }
        val navItems = remember { listOf(NavItem("Browse", "folder"), NavItem("Search", "search"), NavItem("Storage", "storage"), NavItem("Apps", "apps")) }
        val nav: @Composable () -> Unit = { FamilyNavBar(navItems, tab, { if (it != 2) storage.cancel(); if (it != 1) search.cancel(); tab = it }) }
        LaunchedEffect(tab) { if (tab == 2) storage.start() else storage.cancel(); if (tab == 3) apps.start() }
        androidx.activity.compose.BackHandler(enabled = tab != 0) { tab = 0 }
        val labels = remember(volumes) { volumes.associate { it.path to it.label } }
        val listStates = remember { mutableMapOf<String, LazyListState>() }
        val gridStates = remember { mutableMapOf<String, LazyGridState>() }
        val wide = with(androidx.compose.ui.platform.LocalDensity.current) { androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.width.toDp() } >= 720.dp
        // On a wide screen a folder and the preview of its file sit side by side, so the preview is not a route of its own there.
        val split = wide && tab == 0 && state.path != null && archive == null && !trashOpen && !options && !batch && properties == null && !settingsOpen
        val route = when {
            split -> "folder"
            settingsOpen -> "settings"; preview != null -> "preview:$preview"; properties != null -> "properties:$properties"; batch -> "batch"; options -> "options"; trashOpen -> "trash"; archive != null -> "archive"
            tab == 1 -> "search"; tab == 2 -> if (storageList != null) "storage-list" else "storage"
            tab == 3 -> if (appsPermissions) "permissions" else if (appDetail != null) "app" else "apps"
            state.path == null -> "home"; else -> "folder"
        }
        val effects = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
        val fast = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
        fun selectedEntries() = state.entries.filter { it.path in state.selection }
        fun act(action: FolderAction) {
            val paths = state.selection.toList()
            when (action) {
                FolderAction.Copy -> vm.copySelection()
                FolderAction.Move -> vm.cutSelection()
                FolderAction.Trash -> {
                    vm.clearSelection()
                    services.ops.moveToTrash(paths) { ok, bad ->
                        vm.say(if (bad.isEmpty()) "Moved ${ok.size} item${if (ok.size == 1) "" else "s"} to the trash." else "Could not move ${bad.size} item${if (bad.size == 1) "" else "s"} to the trash.")
                        vm.refresh()
                    }
                }
                FolderAction.Share -> { services.launcher.share(selectedEntries().filter { !it.isDirectory }.map(services::fileOf)); vm.clearSelection() }
                FolderAction.More -> dialog = FolderDialog.More
                FolderAction.New -> dialog = FolderDialog.New
                FolderAction.Paste -> {
                    val clip = state.clip; val target = state.path
                    if (clip != null && target != null) {
                        beforeOperation()
                        if (clip.move) { services.ops.move(clip.paths, target); vm.clearClip() } else services.ops.copy(clip.paths, target)
                    }
                }
                FolderAction.CancelClip -> vm.clearClip()
                FolderAction.DismissNotice -> vm.dismissNotice()
            }
        }
        Box {
            Row(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f)) {
            AnimatedContent(route, label = "Files route", transitionSpec = { fadeIn(effects) togetherWith fadeOut(fast) }) { r ->
                when {
                    r.startsWith("preview:") -> {
                        val path = r.removePrefix("preview:")
                        val entry = services.browseFs.stat(path) ?: FileEntry(path, false)
                        PreviewScreen(entry, services.fileOf(entry), { services.launcher.openWith(services.fileOf(entry)) }, { services.launcher.share(listOf(services.fileOf(entry))) }, { preview = null })
                    }
                    r.startsWith("properties:") -> {
                        val path = r.removePrefix("properties:")
                        PropertiesScreen(services.browseFs.stat(path) ?: FileEntry(path, false), services.browseFs) { properties = null }
                    }
                    r == "batch" -> {
                        val picked = selectedEntries().map { it.name }
                        BatchRenamePage(picked, state.raw.map { it.name }.toSet() - picked.toSet(), { plan -> batch = false; vm.renameBatch(plan) }, { batch = false })
                    }
                    r == "archive" -> {
                        val file = File(archive ?: return@AnimatedContent)
                        ArchiveScreen(file.name, archiveState, services.thumbnails,
                            if (operations.isEmpty()) null else ({ OperationsCard(operations) { op -> services.center.dismiss(op) } }), archiveNotice,
                            onEnter = { browser?.enter(it) },
                            onOpenFile = { e ->
                                val dir = File(services.tempDir, "open-${System.nanoTime()}")
                                scope.launch {
                                    val op = services.archives.extract(file, browser?.password, setOf(e.path), e.path.substringBeforeLast('/', ""), dir.path)
                                    val p = withContext(Dispatchers.IO) { op.await() }
                                    services.center.dismiss(op)
                                    if (p.state == OpState.Done && p.problems.isEmpty()) services.launcher.openWith(File(dir, e.name)) else archiveNotice = "Could not open ${e.name}: ${p.problems.firstOrNull()?.message ?: "failed"}"
                                }
                            },
                            onToggle = { browser?.toggle(it) }, onBack = { if (browser?.up() != true) { archive = null; archiveNotice = null } },
                            onAction = { a -> when (a) { ArchiveAction.Extract -> archiveDialog = ArchiveDialog.Extract; ArchiveAction.SelectAll -> browser?.selectAll(); ArchiveAction.Retry -> browser?.open() } },
                            onDismissNotice = { archiveNotice = null })
                    }
                    r == "search" -> SearchScreen(searchState, services.thumbnails, nav, search::setQuery, search::setType, search::setSize, search::setDate,
                        onOpen = { e -> if (e.isDirectory) { tab = 0; vm.open(e.path) } else if (looksLikeArchive(e.name)) { tab = 0; archive = e.path } else preview = e.path },
                        onReveal = { e -> tab = 0; vm.open(Paths.parent(e.path) ?: "/") })
                    r == "storage" -> StorageScreen(storageState, volumes, nav, storage::refresh, { l -> storageSelection = emptySet(); storageNotice = null; storageList = l; if (l == StorageList.Duplicates) storage.loadDuplicates() })
                    r == "storage-list" -> {
                        val list = storageList ?: return@AnimatedContent
                        val ready = storageState as? StorageState.Ready
                        val rows = when (list) {
                            StorageList.LargestFolders -> StorageRows(ready?.report?.largestFolders.orEmpty().map { it.first }, sizes = ready?.report?.largestFolders.orEmpty().associate { it.first.path to it.second })
                            StorageList.LargestFiles -> StorageRows(ready?.report?.largestFiles.orEmpty())
                            StorageList.Duplicates -> duplicates ?: StorageRows(emptyList(), loading = true)
                            StorageList.OldDownloads -> StorageRows(ready?.report?.oldDownloads.orEmpty())
                            StorageList.EmptyFolders -> StorageRows(ready?.report?.emptyFolders.orEmpty())
                            StorageList.InstalledApks -> StorageRows(ready?.installedApks.orEmpty())
                        }
                        StorageListPage(list, rows, emptyMap(), services.thumbnails, storageSelection, storageNotice,
                            onBack = { storageList = null; storageSelection = emptySet() },
                            onToggle = { p -> storageSelection = if (p in storageSelection) storageSelection - p else storageSelection + p },
                            onSelectAll = { storageSelection = rows.entries.map { it.path }.toSet() },
                            onKeepOne = { storageSelection = rows.groups.flatMap { g -> g.drop(1) }.map { it.path }.toSet() },
                            onTrash = {
                                val chosen = storageSelection.toList(); storageSelection = emptySet()
                                services.ops.moveToTrash(chosen) { ok, bad ->
                                    storage.forget(ok.map { it.originalPath }.toSet())
                                    storageNotice = if (bad.isEmpty()) "Moved ${ok.size} item${if (ok.size == 1) "" else "s"} to the trash." else "Moved ${ok.size}, could not move ${bad.size}."
                                }
                            }, onDismissNotice = { storageNotice = null })
                    }
                    r == "apps" -> AppsScreen(appsState, shizukuState, nav, onOpen = { appNotice = null; appDetail = it.pkg }, onPermissions = { appsPermissions = true },
                        onGrantUsage = { context.startActivity(appsSource.usageSettingsIntent()) },
                        onShizukuTap = { when (AppDataNotice.of(shizukuState).action) { ShizukuAction.Install -> services.launcher.openUrl(SHIZUKU_URL); ShizukuAction.OpenApp -> services.launcher.openShizuku(); ShizukuAction.Allow -> services.shizuku.requestPermission(); null -> Unit } })
                    r == "permissions" -> {
                        val ready = appsState as? AppsState.Ready
                        PermissionsPage(ready?.permissions.orEmpty(), ready?.apps.orEmpty().associate { it.pkg to it.label }, { appsPermissions = false }, { pkg -> appsPermissions = false; appNotice = null; appDetail = pkg })
                    }
                    r == "app" -> {
                        val app = (appsState as? AppsState.Ready)?.apps?.firstOrNull { it.pkg == appDetail }
                        if (app == null) { LaunchedEffect(Unit) { appDetail = null }; return@AnimatedContent }
                        AppDetailPage(app, shizukuState, appNotice, appsSource.launchIntent(app.pkg) != null, { appDetail = null }, { appNotice = null }) { action ->
                            fun shell(cmd: ua.olex.files.apps.ShellCommand, done: String) {
                                scope.launch(Dispatchers.IO) {
                                    val r = ua.olex.files.fs.shizuku.ShizukuShell({ services.shizuku.service }).run(cmd.argv)
                                    appNotice = ua.olex.files.apps.ShellResult(r.exitCode, r.output).summary(done)
                                    if (r.exitCode == 0) apps.reload()
                                }
                            }
                            when (action) {
                                AppAction.Open -> appsSource.launchIntent(app.pkg)?.let(context::startActivity)
                                AppAction.Info -> context.startActivity(appsSource.detailsIntent(app.pkg))
                                AppAction.Backup -> scope.launch(Dispatchers.IO) {
                                    val folder = ua.olex.files.apps.AppCommands.backupFolder(android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS).path, app.pkg, app.versionName)
                                    runCatching { services.browseFs.mkdirs(folder); beforeOperation(); services.ops.copy(app.apkPaths, folder) }.onFailure { appNotice = "Could not back up: ${it.message}" }.onSuccess { appNotice = "Copying the APK to $folder" }
                                }
                                AppAction.ForceStop -> shell(ua.olex.files.apps.AppCommands.forceStop(app.pkg), "Stopped ${app.label}.")
                                AppAction.Enable -> shell(ua.olex.files.apps.AppCommands.enable(app.pkg), "Enabled ${app.label}.")
                                AppAction.RestrictBackground -> shell(ua.olex.files.apps.AppCommands.restrictBackground(app.pkg, true), "Background activity restricted.")
                                AppAction.AllowBackground -> shell(ua.olex.files.apps.AppCommands.restrictBackground(app.pkg, false), "Background activity allowed.")
                                AppAction.ClearCache -> shell(ua.olex.files.apps.AppCommands.clearCache(app.pkg), "Cache cleared.")
                                AppAction.Disable, AppAction.Uninstall -> appConfirm = action to app
                            }
                        }
                    }
                    r == "settings" -> SettingsPage(state.showHidden, state.grid, services.hasAccess(), shizukuState, context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty(),
                        vm::setShowHidden, vm::setGrid, { services.launcher.openAccessSettings() },
                        { when (AppDataNotice.of(shizukuState).action) { ShizukuAction.Install -> services.launcher.openUrl(SHIZUKU_URL); ShizukuAction.OpenApp -> services.launcher.openShizuku(); ShizukuAction.Allow -> services.shizuku.requestPermission(); null -> services.launcher.openShizuku() } },
                        { settingsOpen = false })
                    r == "options" -> OptionsPage(state.grid, state.showHidden, state.sort, state.path in state.bookmarks, vm::setGrid, vm::setShowHidden, vm::setSort, { state.path?.let(vm::toggleBookmark) }, { options = false })
                    r == "trash" -> TrashScreen(trashItems, trashNotice, services.thumbnails,
                        onRestore = { item -> scope.launch(Dispatchers.IO) { trashNotice = runCatching { "Restored to ${services.ops.trash.restore(item)}." }.getOrElse { "Could not restore ${item.name}." }; trashTick++ } },
                        onDeleteForever = { item -> scope.launch(Dispatchers.IO) { trashNotice = runCatching { services.ops.trash.deleteForever(item); "Deleted ${item.name} for good." }.getOrElse { "Could not delete ${item.name}." }; trashTick++ } },
                        onEmpty = { scope.launch(Dispatchers.IO) { trashNotice = runCatching { "Removed ${services.ops.trash.empty()} items." }.getOrElse { "Could not empty the trash." }; trashTick++ } },
                        onDismissNotice = { trashNotice = null }, onBack = { trashOpen = false; trashNotice = null })
                    r == "home" -> HomeScreen(home, state.bookmarks, services.thumbnails, vm::open, { preview = it.path }, vm::toggleBookmark, { trashOpen = true },
                        bottomBar = nav, onSettings = { settingsOpen = true }, onPlace = { p -> vm.open(p.root) }, onPlaceMenu = { p -> placeTest = null; placeDialog = PlaceDialogState(p) }, onAddPlace = { placeTest = null; placeDialog = PlaceDialogState(null) })
                    else -> {
                        val path = state.path ?: return@AnimatedContent
                        FolderScreen(state, labels, services.thumbnails, listStates.getOrPut(path) { LazyListState() }, gridStates.getOrPut(path) { LazyGridState() }, if (operations.isEmpty()) null else ({ OperationsCard(operations) { op -> services.center.dismiss(op) } }),
                            onOpen = { e -> if (e.isDirectory) vm.open(e.path) else if (looksLikeArchive(e.name)) archive = e.path else preview = e.path }, onToggle = vm::toggle, onBack = { vm.up() }, onNavigate = vm::open,
                            onGrid = { vm.setGrid(!state.grid) }, onOptions = { options = true }, onSelectAll = vm::selectAll, onInvert = vm::invertSelection,
                            onAction = ::act, onRetry = vm::refresh, bottomBar = nav, appData = appDataNotice, onAppData = {
                                when (appDataNotice?.action) {
                                    ShizukuAction.Install -> services.launcher.openUrl(SHIZUKU_URL)
                                    ShizukuAction.OpenApp -> services.launcher.openShizuku()
                                    ShizukuAction.Allow -> services.shizuku.requestPermission()
                                    null -> Unit
                                }
                            })
                    }
                }
            }
            }
            if (split) Box(Modifier.weight(1f)) {
                val pv = preview
                if (pv != null) {
                    val entry = services.browseFs.stat(pv) ?: FileEntry(pv, false)
                    PreviewScreen(entry, services.fileOf(entry), { services.launcher.openWith(services.fileOf(entry)) }, { services.launcher.share(listOf(services.fileOf(entry))) }, { preview = null })
                } else PageScaffold("Preview", onBack = null) { EmptyState(Glyph.DESCRIPTION, "Pick a file", "Its preview opens here, next to the folder.") }
            }
            }
            when (val d = dialog) {
                FolderDialog.New -> NewItemDialog({ folder, name -> dialog = null; if (folder) vm.createFolder(name) else vm.createFile(name) }, { dialog = null })
                FolderDialog.More -> MoreDialog(state.selection.size == 1,
                    onRename = { dialog = FolderDialog.Rename(state.selection.first()) }, onRenameMany = { dialog = null; batch = true },
                    onProperties = { dialog = null; properties = state.selection.first(); vm.clearSelection() }, onSelectAll = { dialog = null; vm.selectAll() },
                    onCompress = { dialog = FolderDialog.Compress(state.selection.toList()) },
                    onDeleteForever = { dialog = FolderDialog.DeleteForever(state.selection.toList()) }, onDismiss = { dialog = null })
                is FolderDialog.Rename -> NameDialog("Rename", Paths.name(d.path), "Rename", { name -> dialog = null; vm.rename(d.path, name) }, { dialog = null }, selectStem = true)
                is FolderDialog.DeleteForever -> ConfirmDialog("Delete forever?", "${d.paths.size} item${if (d.paths.size == 1) "" else "s"} will be removed for good. This cannot be undone.", "Delete",
                    { dialog = null; vm.clearSelection(); beforeOperation(); services.ops.deleteForever(d.paths) }, { dialog = null }, danger = true)
                is FolderDialog.Compress -> CompressDialog(
                    defaultName = if (d.paths.size == 1) Paths.name(d.paths[0]) else Paths.name(state.path ?: "").ifEmpty { "Archive" },
                    onCreate = { format, name, password ->
                        dialog = null; vm.clearSelection(); beforeOperation()
                        val dir = state.path
                        if (dir != null) scope.launch(Dispatchers.IO) {
                            val taken = runCatching { services.browseFs.list(dir).map { it.name }.toSet() }.getOrDefault(emptySet())
                            val file = Conflicts.uniqueName(name.trim() + "." + format.extension, taken)
                            services.archives.compress(d.paths, services.fs.toFile(Paths.join(dir, file)), format, password?.toCharArray())
                        }
                    }, onDismiss = { dialog = null })
                null -> Unit
            }
            if (archive != null) {
                (archiveState as? ArchiveState.NeedsPassword)?.let { ask -> PasswordDialog(ask.wrong, { browser?.open(it) }, { archive = null }) }
                if (archiveDialog == ArchiveDialog.Extract) {
                    val ready = archiveState as? ArchiveState.Ready
                    val file = File(archive!!)
                    ExtractDialog(file.name, if (ready?.selection?.isNotEmpty() == true) "${ready.selection.size} selected" else "everything", { intoNewFolder ->
                        archiveDialog = null; beforeOperation()
                        val only = browser?.selected; val base = if (only != null) ready?.folder.orEmpty() else ""
                        scope.launch(Dispatchers.IO) {
                            val parent = Paths.parent(file.path) ?: "/"
                            val target = if (intoNewFolder) Paths.join(parent, Conflicts.uniqueName(archiveStem(file.name), runCatching { services.browseFs.list(parent).map { it.name }.toSet() }.getOrDefault(emptySet()))) else parent
                            services.archives.extract(file, browser?.password, only, base, target)
                            browser?.clearSelection()
                        }
                    }, { archiveDialog = null })
                }
            }
            placeDialog?.let { d ->
                PlaceDialog(d.place, placeTest,
                    onTest = { place, typed ->
                        placeTest = "Connecting..."
                        scope.launch(Dispatchers.IO) {
                            placeTest = runCatching {
                                val pw = typed ?: services.places?.password(place.id).orEmpty()
                                val fs = PlaceConnector.connect(place, pw, File(services.tempDir, "webdav"))
                                try { "Connected. ${fs.list("/").size} items at the top." } finally { (fs as? AutoCloseable)?.close() }
                            }.getOrElse { e -> "Could not connect: ${e.message ?: e.javaClass.simpleName}" }
                        }
                    },
                    onSave = { place, typed -> services.places?.save(place, typed); services.mounts?.release(place.id); placeDialog = null; placeTick++ },
                    onDelete = d.place?.let { old -> { services.places?.remove(old.id); services.mounts?.release(old.id); placeDialog = null; placeTick++ } },
                    onDismiss = { placeDialog = null })
            }
            appConfirm?.let { (action, app) ->
                val uninstall = action == AppAction.Uninstall
                ConfirmDialog(if (uninstall) (if (app.system) "Uninstall for this user?" else "Uninstall ${app.label}?") else "Disable ${app.label}?",
                    if (uninstall) (if (app.system) "${app.label} is part of the system. It is removed for you only and its data is deleted; the system keeps a copy that can be restored." else "${app.label} and its data will be removed.")
                    else "${app.label} will be hidden and stopped. Enable it again from this page.",
                    if (uninstall) "Uninstall" else "Disable", {
                        appConfirm = null
                        val cmd = if (uninstall) ua.olex.files.apps.AppCommands.uninstall(app.pkg, app.system) else ua.olex.files.apps.AppCommands.disable(app.pkg)
                        scope.launch(Dispatchers.IO) {
                            val r = ua.olex.files.fs.shizuku.ShizukuShell({ services.shizuku.service }).run(cmd.argv)
                            appNotice = ua.olex.files.apps.ShellResult(r.exitCode, r.output).summary(if (uninstall) "Uninstalled ${app.label}." else "Disabled ${app.label}.")
                            if (r.exitCode == 0) { apps.reload(); if (uninstall) appDetail = null }
                        }
                    }, { appConfirm = null }, danger = true)
            }
            conflict?.let { c -> ConflictDialog(c.conflict) { c.answer(it) } }
        }
    }
}
