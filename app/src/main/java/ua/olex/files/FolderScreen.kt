package ua.olex.files

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ua.olex.family.EmptyState
import ua.olex.family.FamilyFab
import ua.olex.family.rememberFabState
import ua.olex.family.FamilyRow
import ua.olex.family.Glyph
import ua.olex.family.HeaderAction
import ua.olex.family.PageScaffold
import ua.olex.family.ROW_GAP_DP
import ua.olex.family.RowPlace
import ua.olex.family.Surfaces
import ua.olex.family.UiTokens
import ua.olex.family.rememberHaptics
import ua.olex.files.fs.FsError
import ua.olex.files.model.FileEntry
import ua.olex.files.model.Paths

/** Where a path starts to count: the volume root it is under, with the volume's name. */
fun breadcrumbOf(path: String, volumes: Map<String, String>): List<Pair<String, String>> {
    val p = Paths.normalize(path)
    val root = volumes.keys.filter { p == it || Paths.isInside(p, it) }.maxByOrNull { it.length }
        ?: return Paths.breadcrumb(p).map { (name, full) -> (name.ifEmpty { "Root" }) to full }
    val result = mutableListOf(volumes.getValue(root) to root)
    var current = root
    for (part in p.removePrefix(root).split('/').filter { it.isNotEmpty() }) { current = Paths.join(current, part); result += part to current }
    return result
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Breadcrumb(path: String, volumes: Map<String, String>, onOpen: (String) -> Unit, onCopy: (String) -> Unit) {
    val segments = breadcrumbOf(path, volumes)
    val scroll = rememberScrollState()
    LaunchedEffect(path) { scroll.scrollTo(scroll.maxValue) }
    Row(Modifier.fillMaxWidth().horizontalScroll(scroll), verticalAlignment = Alignment.CenterVertically) {
        segments.forEachIndexed { i, (label, full) ->
            if (i > 0) Text("/", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1,
                color = if (i == segments.lastIndex) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.heightIn(min = 48.dp).combinedClickable(onClick = { onOpen(full) }, onLongClick = { onCopy(full) }).padding(horizontal = 8.dp).wrapContentCenter())
        }
    }
}

private fun Modifier.wrapContentCenter() = this.then(Modifier.padding(vertical = 12.dp))

/** What the folder screen asks of its owner-facing logic: the selection bar, the FAB and the notice. */
enum class FolderAction { Copy, Move, Trash, Share, More, Paste, New, CancelClip, DismissNotice }

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FolderScreen(
    state: BrowseState, volumes: Map<String, String>, thumbnails: Thumbnails?,
    listState: LazyListState, gridState: LazyGridState, operations: (@Composable () -> Unit)?,
    onOpen: (FileEntry) -> Unit, onToggle: (String) -> Unit, onBack: () -> Unit, onNavigate: (String) -> Unit,
    onGrid: () -> Unit, onOptions: () -> Unit, onSelectAll: () -> Unit, onInvert: () -> Unit, onAction: (FolderAction) -> Unit, onRetry: () -> Unit,
    /** Set when this folder is Android/data or Android/obb and Shizuku is not ready: one row says what to do. */
    appData: AppDataNotice? = null, onAppData: () -> Unit = {}, bottomBar: @Composable () -> Unit = {},
) {
    val context = LocalContext.current
    val haptics = rememberHaptics()
    val path = state.path ?: return
    val selecting = state.selection.isNotEmpty()
    val title = when {
        selecting -> "${state.selection.size} selected"
        else -> breadcrumbOf(path, volumes).last().first
    }
    val fab = rememberFabState()
    PageScaffold(title, onBack, scroll = false,
        actions = {
            if (selecting) {
                HeaderAction(Glyph.SELECT_ALL, "Select all", onSelectAll)
                HeaderAction(Glyph.FLIP_TO_BACK, "Invert selection", onInvert)
            } else HeaderAction(if (state.grid) Glyph.VIEW_LIST else Glyph.GRID_VIEW, if (state.grid) "Show as list" else "Show as grid", onGrid)
        }, overflow = if (selecting) null else onOptions, fab = fab,
        bottomBar = {
            if (!selecting) bottomBar() else SelectionBar(state.entries.filter { it.path in state.selection }.none { it.isDirectory }, { onAction(FolderAction.Copy) }, { onAction(FolderAction.Move) }, { onAction(FolderAction.Trash) }, { onAction(FolderAction.Share) }, { onAction(FolderAction.More) })
        },
        floatingActionButton = {
            when {
                selecting -> Unit
                state.clip != null -> FamilyFab("Paste here", Glyph.CONTENT_PASTE, fab, { onAction(FolderAction.Paste) })
                else -> FamilyFab("New", Glyph.ADD, fab, { onAction(FolderAction.New) })
            }
        }) {
        Breadcrumb(path, volumes, onNavigate) { full ->
            context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Path", full))
            haptics.confirm()
        }
        operations?.invoke()
        state.clip?.let { clip -> ClipBanner(clip, onCancel = { onAction(FolderAction.CancelClip) }) }
        state.notice?.let { NoticeBanner(it, onDismiss = { onAction(FolderAction.DismissNotice) }) }
        when {
            state.loading && state.entries.isEmpty() -> Unit
            state.error != null && appData != null -> FamilyRow(RowPlace.Alone, appData.title, appData.summary, leading = { ua.olex.family.EntryIcon(Glyph.LOCK) }, onClick = if (appData.action != null) onAppData else null)
            state.error != null -> {
                val network = path.startsWith("/net/")
                val (heading, line) = when (state.error) {
                    FsError.PermissionDenied -> if (network) "Login refused" to "The server did not accept the username and password. Check them in the place's settings (long press it on the home page)." else "Cannot open this folder" to "Android keeps this folder private, so Files has no access to it."
                    FsError.NotFound -> "This folder is gone" to "It was moved or deleted."
                    else -> if (network) "Cannot reach the server" to "Check that the phone is on the right network and the address and port are right." else "Cannot open this folder" to "Something went wrong while reading it."
                }
                EmptyState(Glyph.LOCK, heading, line, action = "Try again", onAction = onRetry)
            }
            state.entries.isEmpty() -> EmptyState(Glyph.FOLDER_OPEN, "This folder is empty", if (!state.showHidden && state.raw.isNotEmpty()) "Only hidden files are here. Turn on hidden files in the view options." else "Nothing in it yet.")
            state.grid -> LazyVerticalGrid(GridCells.Adaptive(128.dp), Modifier.weight(1f).fillMaxWidth(), gridState,
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(state.entries, key = { it.path }) { e ->
                    FileTile(e, thumbnails, e.path in state.selection, onClick = { if (selecting) onToggle(e.path) else onOpen(e) }, onLongClick = { haptics.longPress(); onToggle(e.path) })
                }
            }
            else -> LazyColumn(Modifier.weight(1f).fillMaxWidth(), listState, verticalArrangement = Arrangement.spacedBy(ROW_GAP_DP.dp)) {
                itemsIndexed(state.entries, key = { _, e -> e.path }) { i, e ->
                    FamilyRow(RowPlace(i == 0, i == state.entries.lastIndex), e.name, summaryOf(context, e), leading = { FileIcon(e, thumbnails) },
                        highlighted = e.path in state.selection, onLongClick = { haptics.longPress(); onToggle(e.path) }, onClick = { if (selecting) onToggle(e.path) else onOpen(e) })
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FileTile(e: FileEntry, thumbnails: Thumbnails?, selected: Boolean, onClick: () -> Unit, onLongClick: () -> Unit) {
    Surface(shape = RoundedCornerShape(UiTokens.outerCorner), color = if (selected) MaterialTheme.colorScheme.secondaryContainer else Surfaces.card,
        modifier = Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = onLongClick)) {
        Column(Modifier.padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FileIcon(e, thumbnails, size = 96.dp)
            Text(e.name, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis, color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface)
        }
    }
}

/** What is waiting to be pasted, and a way to drop it. */
@Composable
fun ClipBanner(clip: Clip, onCancel: () -> Unit) {
    val n = clip.paths.size
    Surface(shape = RoundedCornerShape(UiTokens.outerCorner), color = MaterialTheme.colorScheme.secondaryContainer) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${if (clip.move) "Moving" else "Copying"} $n item${if (n == 1) "" else "s"}. Open the target folder and paste.", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
            androidx.compose.material3.TextButton(onClick = onCancel, modifier = Modifier.heightIn(min = 48.dp)) { Text("Clear") }
        }
    }
}

/** One line about what just happened or failed. */
@Composable
fun NoticeBanner(text: String, onDismiss: () -> Unit) {
    Surface(shape = RoundedCornerShape(UiTokens.outerCorner), color = Surfaces.card) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
            androidx.compose.material3.TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("OK") }
        }
    }
}
