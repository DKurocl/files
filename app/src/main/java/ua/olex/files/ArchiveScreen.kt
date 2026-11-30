package ua.olex.files

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import ua.olex.family.ConnectedChoice
import ua.olex.family.EmptyState
import ua.olex.family.FamilyFab
import ua.olex.family.FamilyRow
import ua.olex.family.Glyph
import ua.olex.family.HeaderAction
import ua.olex.family.PageScaffold
import ua.olex.family.ROW_GAP_DP
import ua.olex.family.RowPlace
import ua.olex.family.rememberFabState
import ua.olex.family.rememberHaptics
import ua.olex.files.archive.ArchiveFormat
import ua.olex.files.model.FileEntry

/** What the archive screen asks of the code around it. */
enum class ArchiveAction { Extract, SelectAll, Retry }

/**
 * An archive as a folder tree: tap a folder to go in, tap a file to open it, long press to select.
 * The one FAB extracts what is selected, or everything.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ArchiveScreen(
    name: String, state: ArchiveState, thumbnails: Thumbnails?, operations: (@Composable () -> Unit)?, notice: String?,
    onEnter: (String) -> Unit, onOpenFile: (FileEntry) -> Unit, onToggle: (String) -> Unit, onBack: () -> Unit, onAction: (ArchiveAction) -> Unit, onDismissNotice: () -> Unit,
) {
    val context = LocalContext.current
    val haptics = rememberHaptics()
    val fab = rememberFabState()
    val ready = state as? ArchiveState.Ready
    val selecting = ready?.selection?.isNotEmpty() == true
    PageScaffold(if (selecting) "${ready!!.selection.size} selected" else name, onBack, scroll = false, fab = fab,
        actions = { if (selecting) HeaderAction(Glyph.SELECT_ALL, "Select all", { onAction(ArchiveAction.SelectAll) }) },
        floatingActionButton = { if (ready != null && ready.entries.isNotEmpty()) FamilyFab(if (selecting) "Extract selected" else "Extract all", Glyph.UPLOAD, fab, { onAction(ArchiveAction.Extract) }) }) {
        operations?.invoke()
        notice?.let { NoticeBanner(it, onDismissNotice) }
        when (state) {
            ArchiveState.Loading -> Unit
            is ArchiveState.NeedsPassword -> EmptyState(Glyph.LOCK, "This archive is protected", "Enter its password to look inside.", action = "Enter password", onAction = { onAction(ArchiveAction.Retry) })
            is ArchiveState.Failed -> EmptyState(Glyph.FOLDER_ZIP, "Cannot open this archive", state.message, action = "Try again", onAction = { onAction(ArchiveAction.Retry) })
            is ArchiveState.Ready -> {
                ArchiveCrumbs(state.format, state.folder, name, onEnter)
                if (state.shown.isEmpty()) EmptyState(Glyph.FOLDER_OPEN, "Nothing here", "This archive has no files.")
                else LazyColumn(Modifier.weight(1f).fillMaxWidth(), remember { LazyListState() }, verticalArrangement = Arrangement.spacedBy(ROW_GAP_DP.dp)) {
                    itemsIndexed(state.shown, key = { _, e -> e.path }) { i, e ->
                        FamilyRow(RowPlace(i == 0, i == state.shown.lastIndex), e.name, if (e.isDirectory) null else summaryOf(context, e.copy(modified = e.modified)), leading = { FileIcon(e, thumbnails) },
                            highlighted = e.path in state.selection, onLongClick = { haptics.longPress(); onToggle(e.path) },
                            onClick = { if (selecting) onToggle(e.path) else if (e.isDirectory) onEnter(e.path) else onOpenFile(e) })
                    }
                }
            }
        }
    }
}

@Composable
private fun ArchiveCrumbs(format: ArchiveFormat, folder: String, name: String, onEnter: (String) -> Unit) {
    val parts = if (folder.isEmpty()) emptyList() else folder.split('/')
    val scroll = rememberScrollState()
    LaunchedEffect(folder) { scroll.scrollTo(scroll.maxValue) }
    Row(Modifier.fillMaxWidth().horizontalScroll(scroll), verticalAlignment = Alignment.CenterVertically) {
        val items = listOf("${format.label} " + "archive" to "") + parts.mapIndexed { i, p -> p to parts.take(i + 1).joinToString("/") }
        items.forEachIndexed { i, (label, path) ->
            if (i > 0) Text("/", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = { onEnter(path) }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1, color = if (i == items.lastIndex) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** The password of an archive. [wrong] says the last try failed. */
@Composable
fun PasswordDialog(wrong: Boolean, onSubmit: (String) -> Unit, onDismiss: () -> Unit) {
    var value by remember { mutableStateOf("") }
    FamilyDialog(onDismiss) {
        Text("Password", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onSurface)
        OutlinedTextField(value, { value = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Password") }, isError = wrong,
            supportingText = { if (wrong) Text("That password is wrong.") }, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Cancel") }
            TextButton(onClick = { onSubmit(value) }, modifier = Modifier.heightIn(min = 48.dp), enabled = value.isNotEmpty()) { Text("Open") }
        }
    }
}

/** Where extracted files go: into a new folder named like the archive, or straight into the archive's own folder. */
@Composable
fun ExtractDialog(archiveName: String, count: String, onExtract: (intoNewFolder: Boolean) -> Unit, onDismiss: () -> Unit) {
    var newFolder by remember { mutableStateOf(true) }
    FamilyDialog(onDismiss) {
        Text("Extract $count", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onSurface)
        Text("Files go next to the archive.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        ConnectedChoice(listOf("New folder", "Same folder"), if (newFolder) 0 else 1, { newFolder = it == 0 }, Modifier.fillMaxWidth())
        Text(if (newFolder) "Into “${archiveStem(archiveName)}”" else "Mixed in with what is already there", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Cancel") }
            TextButton(onClick = { onExtract(newFolder) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Extract") }
        }
    }
}

/** Packing the selection: a name, a format, and a password for the two formats that have one. */
@Composable
fun CompressDialog(defaultName: String, onCreate: (format: ArchiveFormat, name: String, password: String?) -> Unit, onDismiss: () -> Unit) {
    val formats = ArchiveFormat.entries.filter { it.writable }
    var format by remember { mutableStateOf(ArchiveFormat.Zip) }
    var name by remember { mutableStateOf(defaultName) }
    var password by remember { mutableStateOf("") }
    FamilyDialog(onDismiss) {
        Text("Compress", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onSurface)
        OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Name") }, suffix = { Text(".${format.extension}") }, keyboardOptions = KeyboardOptions(autoCorrectEnabled = false))
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (f in formats) ua.olex.family.FamilyChip(f.label, f == format, { format = f })
        }
        if (format.supportsPassword) OutlinedTextField(password, { password = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Password (optional)") }, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Cancel") }
            TextButton(onClick = { onCreate(format, name, password.takeIf { format.supportsPassword && it.isNotEmpty() }) }, modifier = Modifier.heightIn(min = 48.dp), enabled = name.isNotBlank()) { Text("Create") }
        }
    }
}
