package ua.olex.files

import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import ua.olex.family.Accent
import ua.olex.family.EmptyState
import ua.olex.family.EntryIcon
import ua.olex.family.FamilyFab
import ua.olex.family.FamilyGroup
import ua.olex.family.FamilyRow
import ua.olex.family.Glyph
import ua.olex.family.HeaderAction
import ua.olex.family.PageScaffold
import ua.olex.family.ROW_GAP_DP
import ua.olex.family.RowPlace
import ua.olex.family.rememberFabState
import ua.olex.family.rememberHaptics
import ua.olex.files.model.Category
import ua.olex.files.model.Duplicates
import ua.olex.files.model.FileEntry
import ua.olex.files.model.Paths
import ua.olex.files.ops.StorageReport

private fun accentOf(c: Category) = when (c) {
    Category.Images -> Accent.CONNECTION; Category.Video -> Accent.DISPLAY; Category.Audio -> Accent.SOUND; Category.Documents -> Accent.STORAGE
    Category.Apks -> Accent.BATTERY; Category.Archives -> Accent.SYSTEM; Category.Other -> Accent.APPS
}

/** The whole storage as one bar split by kind of file, then the lists that say where the space went. */
@Composable
fun StorageScreen(state: StorageState, volumes: List<Volume>, bottomBar: @Composable () -> Unit, onRefresh: () -> Unit, onOpenList: (StorageList) -> Unit) {
    val context = LocalContext.current
    PageScaffold("Storage", onBack = null, bottomBar = bottomBar, actions = { if (state is StorageState.Ready) HeaderAction(Glyph.SYNC, "Scan again", onRefresh) }) {
        val total = volumes.sumOf { it.total }; val free = volumes.sumOf { it.free }
        when (state) {
            StorageState.Idle -> Unit
            is StorageState.Scanning -> {
                Text("Looking at your files: ${state.files} so far", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            is StorageState.Failed -> EmptyState(Glyph.STORAGE, "Could not read the storage", state.message, action = "Try again", onAction = onRefresh)
            is StorageState.Ready -> {
                CategoryBar(state.report, total)
                if (total > 0) Text("${Formatter.formatFileSize(context, total - free)} used of ${Formatter.formatFileSize(context, total)}, ${Formatter.formatFileSize(context, free)} free", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                val legend = Category.entries.filter { (state.report.byCategory[it] ?: 0) > 0 }
                FamilyGroup("What is using it", legend.map { c -> { place -> FamilyRow(place, c.label, Formatter.formatFileSize(context, state.report.byCategory.getValue(c)), leading = { Dot(c) }) } })
                val r = state.report
                val lists = listOf(
                    // The biggest one and its size say more than how many the list holds (it is capped).
                    StorageList.LargestFolders to (r.largestFolders.firstOrNull()?.let { (folder, bytes) -> "${folder.name} · ${Formatter.formatFileSize(context, bytes)}" } ?: "None"),
                    StorageList.LargestFiles to (r.largestFiles.firstOrNull()?.let { "${it.name} · ${Formatter.formatFileSize(context, it.size)}" } ?: "None"),
                    StorageList.Duplicates to "Files with the same content",
                    StorageList.OldDownloads to if (r.oldDownloads.isEmpty()) "Nothing older than 90 days" else "${r.oldDownloads.size} files, ${Formatter.formatFileSize(context, r.oldDownloads.sumOf { it.size })}",
                    StorageList.EmptyFolders to if (r.emptyFolders.isEmpty()) "None" else "${r.emptyFolders.size} folders",
                    StorageList.InstalledApks to if (state.installedApks.isEmpty()) "None" else "${state.installedApks.size} files, ${Formatter.formatFileSize(context, state.installedApks.sumOf { it.size })}",
                )
                FamilyGroup("Free up space", lists.map { (list, summary) -> { place -> FamilyRow(place, list.title, summary, leading = { EntryIcon(Glyph.FOLDER_OPEN) }, onClick = { onOpenList(list) }) } })
            }
        }
    }
}

@Composable
private fun Dot(c: Category) = Box(Modifier.size(16.dp).clip(CircleShape).background(Color(accentOf(c).disc)))

@Composable
private fun CategoryBar(report: StorageReport, total: Long) {
    val used = report.byCategory.values.sum()
    val whole = maxOf(total, used).coerceAtLeast(1)
    Row(Modifier.fillMaxWidth().height(20.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        for (c in Category.entries) {
            val bytes = report.byCategory[c] ?: 0
            if (bytes > 0) Box(Modifier.weight((bytes.toFloat() / whole).coerceAtLeast(0.004f)).height(20.dp).background(Color(accentOf(c).disc)))
        }
        val rest = (whole - used).toFloat() / whole
        if (rest > 0.0001f) Box(Modifier.weight(rest).height(20.dp))
    }
}

/**
 * One list of Storage with checkboxes by long press, "Select all", and moving the selection to the trash.
 * Duplicates are grouped, and "Keep one" selects every copy but the first of each group.
 */
@Composable
fun StorageListPage(list: StorageList, rows: StorageRows, folderSizes: Map<String, Long>, thumbnails: Thumbnails?, selection: Set<String>, notice: String?,
                    onBack: () -> Unit, onToggle: (String) -> Unit, onSelectAll: () -> Unit, onKeepOne: () -> Unit, onTrash: () -> Unit, onDismissNotice: () -> Unit) {
    val context = LocalContext.current
    val haptics = rememberHaptics()
    val fab = rememberFabState()
    PageScaffold(if (selection.isNotEmpty()) "${selection.size} selected" else list.title, onBack, scroll = false, fab = fab,
        actions = {
            if (rows.entries.isNotEmpty()) HeaderAction(Glyph.SELECT_ALL, "Select all", onSelectAll)
            if (list == StorageList.Duplicates && rows.groups.isNotEmpty()) HeaderAction(Glyph.CONTENT_COPY, "Keep one of each", onKeepOne)
        },
        floatingActionButton = { if (selection.isNotEmpty()) FamilyFab("Move to trash", Glyph.DELETE, fab, onTrash) }) {
        notice?.let { NoticeBanner(it, onDismissNotice) }
        when {
            rows.loading -> { Text("Comparing files...", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant); LinearProgressIndicator(Modifier.fillMaxWidth()) }
            rows.entries.isEmpty() -> EmptyState(Glyph.FOLDER_OPEN, "Nothing here", "Nothing in this list needs attention.")
            list == StorageList.Duplicates -> LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(ROW_GAP_DP.dp)) {
                rows.groups.forEach { g ->
                    item(key = "h" + g[0].path) { Text("${g.size} copies of ${g[0].name}, ${Formatter.formatShortFileSize(context, Duplicates.wasted(g))} to free", Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary) }
                    itemsIndexed(g, key = { _, e -> e.path }) { i, e -> EntryRow(e, RowPlace(i == 0, i == g.lastIndex), (Paths.parent(e.path) ?: "/"), thumbnails, e.path in selection, onToggle) }
                }
            }
            else -> LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(ROW_GAP_DP.dp)) {
                itemsIndexed(rows.entries, key = { _, e -> e.path }) { i, e ->
                    val size = rows.sizes[e.path] ?: folderSizes[e.path] ?: e.size
                    EntryRow(e, RowPlace(i == 0, i == rows.entries.lastIndex), (Paths.parent(e.path) ?: "/") + " · " + Formatter.formatShortFileSize(context, size), thumbnails, e.path in selection, onToggle)
                }
            }
        }
    }
}

@Composable
private fun EntryRow(e: FileEntry, place: RowPlace, summary: String, thumbnails: Thumbnails?, selected: Boolean, onToggle: (String) -> Unit) {
    val haptics = rememberHaptics()
    FamilyRow(place, e.name, summary, leading = { FileIcon(e, thumbnails) }, highlighted = selected, onLongClick = { haptics.longPress(); onToggle(e.path) }, onClick = { onToggle(e.path) })
}
