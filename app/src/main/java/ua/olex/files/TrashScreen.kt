package ua.olex.files

import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import ua.olex.family.EmptyState
import ua.olex.family.FamilyGroup
import ua.olex.family.FamilyRow
import ua.olex.family.Glyph
import ua.olex.family.HeaderAction
import ua.olex.family.PageScaffold
import ua.olex.files.model.FileEntry
import ua.olex.files.model.Paths
import ua.olex.files.ops.TrashItem

/** Deleted items, newest first. Tap one to put it back or remove it for good; the top bar empties everything. */
@Composable
fun TrashScreen(items: List<TrashItem>, notice: String?, thumbnails: Thumbnails?, onRestore: (TrashItem) -> Unit, onDeleteForever: (TrashItem) -> Unit, onEmpty: () -> Unit, onDismissNotice: () -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    var chosen by remember { mutableStateOf<TrashItem?>(null) }
    var confirmEmpty by remember { mutableStateOf(false) }
    PageScaffold("Trash", onBack, actions = { if (items.isNotEmpty()) HeaderAction(Glyph.DELETE, "Empty the trash", { confirmEmpty = true }) }) {
        notice?.let { NoticeBanner(it, onDismissNotice) }
        if (items.isEmpty()) EmptyState(Glyph.DELETE, "The trash is empty", "Deleted files wait here for 30 days, then they are removed.")
        else FamilyGroup(null, items.map { item -> { place ->
            val entry = FileEntry(item.originalPath, item.isDirectory, item.size, item.deletedAt)
            val when_ = DateUtils.getRelativeTimeSpanString(item.deletedAt, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()
            val size = if (item.isDirectory) "" else Formatter.formatShortFileSize(context, item.size) + ", "
            FamilyRow(place, item.name, "$size$when_ from ${Paths.parent(item.originalPath) ?: "/"}", leading = { FileIcon(entry, null) }, onClick = { chosen = item })
        } })
    }
    chosen?.let { item ->
        FamilyDialog({ chosen = null }) {
            Text(item.name, style = androidx.compose.material3.MaterialTheme.typography.headlineSmall)
            Text("From ${Paths.parent(item.originalPath) ?: "/"}", style = androidx.compose.material3.MaterialTheme.typography.bodyMedium, color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { chosen = null }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Cancel") }
                TextButton(onClick = { chosen = null; onDeleteForever(item) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Delete forever", color = androidx.compose.material3.MaterialTheme.colorScheme.error) }
                TextButton(onClick = { chosen = null; onRestore(item) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Restore") }
            }
        }
    }
    if (confirmEmpty) ConfirmDialog("Empty the trash?", "${items.size} item${if (items.size == 1) "" else "s"} will be removed for good. This cannot be undone.", "Empty", { confirmEmpty = false; onEmpty() }, { confirmEmpty = false }, danger = true)
}
