package ua.olex.files

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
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
        var dialog by remember { mutableStateOf<FolderDialog?>(null) }
        var trashTick by remember { mutableIntStateOf(0) }
        var trashNotice by remember { mutableStateOf<String?>(null) }
        val operations by services.center.operations.collectAsState()
        val conflict by services.broker.pending.collectAsState()
        val volumes by produceState(emptyList<Volume>()) { value = withContext(Dispatchers.IO) { services.volumes() } }
        val home by produceState(HomeData.Empty, volumes) {
            value = withContext(Dispatchers.IO) {
                val primary = volumes.firstOrNull { !it.removable }?.path
                HomeData(volumes, if (primary != null) services.shortcuts(primary) else emptyList(), services.recent())
            }
        }
        val trashItems by produceState(emptyList<TrashItem>(), trashTick, trashOpen) { if (trashOpen) value = withContext(Dispatchers.IO) { services.ops.trash.items() } }
        val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
        fun beforeOperation() {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        LaunchedEffect(Unit) { withContext(Dispatchers.IO) { runCatching { services.ops.trash.purge() } } }
        val finished by produceState(0, services.center) { finishedCount(services.center).collect { value = it } }
        LaunchedEffect(finished) { if (finished > 0) vm.refresh() }
        val labels = remember(volumes) { volumes.associate { it.path to it.label } }
        val listStates = remember { mutableMapOf<String, LazyListState>() }
        val gridStates = remember { mutableMapOf<String, LazyGridState>() }
        val route = when {
            preview != null -> "preview:$preview"; properties != null -> "properties:$properties"; batch -> "batch"; options -> "options"; trashOpen -> "trash"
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
            AnimatedContent(route, label = "Files route", transitionSpec = { fadeIn(effects) togetherWith fadeOut(fast) }) { r ->
                when {
                    r.startsWith("preview:") -> {
                        val path = r.removePrefix("preview:")
                        val entry = services.fs.stat(path) ?: FileEntry(path, false)
                        PreviewScreen(entry, services.fileOf(entry), { services.launcher.openWith(services.fileOf(entry)) }, { services.launcher.share(listOf(services.fileOf(entry))) }, { preview = null })
                    }
                    r.startsWith("properties:") -> {
                        val path = r.removePrefix("properties:")
                        PropertiesScreen(services.fs.stat(path) ?: FileEntry(path, false), services.fs) { properties = null }
                    }
                    r == "batch" -> {
                        val picked = selectedEntries().map { it.name }
                        BatchRenamePage(picked, state.raw.map { it.name }.toSet() - picked.toSet(), { plan -> batch = false; vm.renameBatch(plan) }, { batch = false })
                    }
                    r == "options" -> OptionsPage(state.grid, state.showHidden, state.sort, state.path in state.bookmarks, vm::setGrid, vm::setShowHidden, vm::setSort, { state.path?.let(vm::toggleBookmark) }, { options = false })
                    r == "trash" -> TrashScreen(trashItems, trashNotice, services.thumbnails,
                        onRestore = { item -> scope.launch(Dispatchers.IO) { trashNotice = runCatching { "Restored to ${services.ops.trash.restore(item)}." }.getOrElse { "Could not restore ${item.name}." }; trashTick++ } },
                        onDeleteForever = { item -> scope.launch(Dispatchers.IO) { trashNotice = runCatching { services.ops.trash.deleteForever(item); "Deleted ${item.name} for good." }.getOrElse { "Could not delete ${item.name}." }; trashTick++ } },
                        onEmpty = { scope.launch(Dispatchers.IO) { trashNotice = runCatching { "Removed ${services.ops.trash.empty()} items." }.getOrElse { "Could not empty the trash." }; trashTick++ } },
                        onDismissNotice = { trashNotice = null }, onBack = { trashOpen = false; trashNotice = null })
                    r == "home" -> HomeScreen(home, state.bookmarks, services.thumbnails, vm::open, { preview = it.path }, vm::toggleBookmark, { trashOpen = true })
                    else -> {
                        val path = state.path ?: return@AnimatedContent
                        FolderScreen(state, labels, services.thumbnails, listStates.getOrPut(path) { LazyListState() }, gridStates.getOrPut(path) { LazyGridState() }, if (operations.isEmpty()) null else ({ OperationsCard(operations) { op -> services.center.dismiss(op) } }),
                            onOpen = { e -> if (e.isDirectory) vm.open(e.path) else preview = e.path }, onToggle = vm::toggle, onBack = { vm.up() }, onNavigate = vm::open,
                            onGrid = { vm.setGrid(!state.grid) }, onOptions = { options = true }, onSelectAll = vm::selectAll, onInvert = vm::invertSelection,
                            onAction = ::act, onRetry = vm::refresh)
                    }
                }
            }
            when (val d = dialog) {
                FolderDialog.New -> NewItemDialog({ folder, name -> dialog = null; if (folder) vm.createFolder(name) else vm.createFile(name) }, { dialog = null })
                FolderDialog.More -> MoreDialog(state.selection.size == 1,
                    onRename = { dialog = FolderDialog.Rename(state.selection.first()) }, onRenameMany = { dialog = null; batch = true },
                    onProperties = { dialog = null; properties = state.selection.first(); vm.clearSelection() }, onSelectAll = { dialog = null; vm.selectAll() },
                    onDeleteForever = { dialog = FolderDialog.DeleteForever(state.selection.toList()) }, onDismiss = { dialog = null })
                is FolderDialog.Rename -> NameDialog("Rename", Paths.name(d.path), "Rename", { name -> dialog = null; vm.rename(d.path, name) }, { dialog = null }, selectStem = true)
                is FolderDialog.DeleteForever -> ConfirmDialog("Delete forever?", "${d.paths.size} item${if (d.paths.size == 1) "" else "s"} will be removed for good. This cannot be undone.", "Delete",
                    { dialog = null; vm.clearSelection(); beforeOperation(); services.ops.deleteForever(d.paths) }, { dialog = null }, danger = true)
                null -> Unit
            }
            conflict?.let { c -> ConflictDialog(c.conflict) { c.answer(it) } }
        }
    }
}
