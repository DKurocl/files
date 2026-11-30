package ua.olex.files

import androidx.activity.compose.BackHandler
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

/**
 * The route: the home page, a folder (the view model's path), a picture or file being previewed, or the
 * view options. Back goes up one step; the folder screens keep their scroll position.
 */
@Composable
fun FilesApp(services: FilesServices, vm: BrowseViewModel) {
    AccessGate(services) {
        val state by vm.state.collectAsState()
        var preview by rememberSaveable { mutableStateOf<String?>(null) }
        var options by rememberSaveable { mutableStateOf(false) }
        val volumes by produceState(emptyList<Volume>()) { value = withContext(Dispatchers.IO) { services.volumes() } }
        val home by produceState(HomeData.Empty, volumes) {
            value = withContext(Dispatchers.IO) {
                val primary = volumes.firstOrNull { !it.removable }?.path
                HomeData(volumes, if (primary != null) services.shortcuts(primary) else emptyList(), services.recent())
            }
        }
        val labels = remember(volumes) { volumes.associate { it.path to it.label } }
        val listStates = remember { mutableMapOf<String, LazyListState>() }
        val gridStates = remember { mutableMapOf<String, LazyGridState>() }
        val route = when { preview != null -> "preview:$preview"; options -> "options"; state.path == null -> "home"; else -> "folder" }
        val effects = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
        val fast = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
        AnimatedContent(route, label = "Files route", transitionSpec = { fadeIn(effects) togetherWith fadeOut(fast) }) { r ->
            when {
                r.startsWith("preview:") -> {
                    val path = r.removePrefix("preview:")
                    val entry = services.fs.stat(path) ?: FileEntry(path, false)
                    PreviewScreen(entry, services.fileOf(entry), { services.launcher.openWith(services.fileOf(entry)) }, { services.launcher.share(listOf(services.fileOf(entry))) }, { preview = null })
                }
                r == "options" -> OptionsPage(state.grid, state.showHidden, state.sort, state.path in state.bookmarks, vm::setGrid, vm::setShowHidden, vm::setSort, { state.path?.let(vm::toggleBookmark) }, { options = false })
                r == "home" -> HomeScreen(home, state.bookmarks, services.thumbnails, vm::open, { preview = it.path }, vm::toggleBookmark)
                else -> {
                    val path = state.path ?: return@AnimatedContent
                    FolderScreen(state, labels, services.thumbnails, listStates.getOrPut(path) { LazyListState() }, gridStates.getOrPut(path) { LazyGridState() },
                        onOpen = { e -> if (e.isDirectory) vm.open(e.path) else preview = e.path }, onToggle = vm::toggle, onBack = { vm.up() }, onNavigate = vm::open,
                        onGrid = { vm.setGrid(!state.grid) }, onOptions = { options = true }, onSelectAll = vm::selectAll, onInvert = vm::invertSelection,
                        onShare = { services.launcher.share(state.entries.filter { it.path in state.selection && !it.isDirectory }.map(services::fileOf)); vm.clearSelection() }, onRetry = vm::refresh)
                }
            }
        }
    }
}
