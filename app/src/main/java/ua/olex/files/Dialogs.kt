package ua.olex.files

import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import ua.olex.family.ConnectedChoice
import ua.olex.family.LocalInline
import ua.olex.family.Surfaces
import ua.olex.family.rememberHaptics
import ua.olex.files.model.ConflictPolicy
import ua.olex.files.model.Paths
import ua.olex.files.ops.Conflict
import ua.olex.files.ops.Resolution

/** The dialog frame of the family: 28 dp corners on the card tone. Drawn inline where a real window cannot be captured (tests, the gallery). */
@Composable
fun FamilyDialog(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    val body: @Composable () -> Unit = { Surface(shape = RoundedCornerShape(28.dp), color = Surfaces.card, tonalElevation = 0.dp) { Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) { content() } } }
    if (LocalInline.current) body() else Dialog(onDismissRequest = onDismiss) { body() }
}

@Composable
private fun DialogTitle(text: String) = Text(text, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onSurface)

@Composable
private fun DialogText(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

/** One short question with two answers. */
@Composable
fun ConfirmDialog(title: String, text: String, confirmLabel: String, onConfirm: () -> Unit, onDismiss: () -> Unit, danger: Boolean = false) {
    FamilyDialog(onDismiss) {
        DialogTitle(title); DialogText(text)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Cancel") }
            TextButton(onClick = onConfirm, modifier = Modifier.heightIn(min = 48.dp)) { Text(confirmLabel, color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary) }
        }
    }
}

/** One input: a name. [selectStem] preselects the name without its extension, which is what renaming wants. */
@Composable
fun NameDialog(title: String, initial: String, confirmLabel: String, onConfirm: (String) -> Unit, onDismiss: () -> Unit, selectStem: Boolean = false) {
    var value by remember { mutableStateOf(TextFieldValue(initial, if (selectStem) TextRange(0, Paths.nameWithoutExtension(initial).length) else TextRange(initial.length))) }
    FamilyDialog(onDismiss) {
        DialogTitle(title)
        OutlinedTextField(value, { value = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Name") }, keyboardOptions = KeyboardOptions(autoCorrectEnabled = false))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Cancel") }
            TextButton(onClick = { onConfirm(value.text) }, modifier = Modifier.heightIn(min = 48.dp), enabled = value.text.isNotBlank()) { Text(confirmLabel) }
        }
    }
}

/** What to create here: a folder or an empty text file, and its name. */
@Composable
fun NewItemDialog(onCreate: (folder: Boolean, name: String) -> Unit, onDismiss: () -> Unit) {
    var folder by remember { mutableStateOf(true) }
    var value by remember { mutableStateOf(TextFieldValue("")) }
    FamilyDialog(onDismiss) {
        DialogTitle("New")
        ConnectedChoice(listOf("Folder", "Text file"), if (folder) 0 else 1, { folder = it == 0 }, Modifier.fillMaxWidth())
        OutlinedTextField(value, { value = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Name") }, keyboardOptions = KeyboardOptions(autoCorrectEnabled = false))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Cancel") }
            TextButton(onClick = { onCreate(folder, value.text) }, modifier = Modifier.heightIn(min = 48.dp), enabled = value.text.isNotBlank()) { Text("Create") }
        }
    }
}

/** A name is taken: replace, keep both or skip, once or for every later one. The owner may also stop the whole operation. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ConflictDialog(conflict: Conflict, onAnswer: (Resolution) -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val haptics = rememberHaptics()
    var forAll by remember { mutableStateOf(false) }
    fun answer(policy: ConflictPolicy) { haptics.tick(); onAnswer(Resolution(policy, forAll)) }
    FamilyDialog({ onAnswer(Resolution(ConflictPolicy.Skip, cancel = true)) }) {
        DialogTitle("“${conflict.source.name}” already exists")
        DialogText("Already here: ${summaryOf(context, conflict.existing)}\nComing in: ${summaryOf(context, conflict.source)}")
        Row(Modifier.fillMaxWidth().toggleable(forAll, role = Role.Checkbox, onValueChange = { forAll = it }).heightIn(min = 48.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Checkbox(forAll, null); Text("Do this for all the others", style = MaterialTheme.typography.bodyMedium)
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ToolButtonRow("Keep both", { answer(ConflictPolicy.KeepBoth) }, primary = true)
            ToolButtonRow("Replace", { answer(ConflictPolicy.Replace) })
            ToolButtonRow("Skip", { answer(ConflictPolicy.Skip) })
        }
        TextButton(onClick = { onAnswer(Resolution(ConflictPolicy.Skip, cancel = true)) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Stop the whole operation") }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ToolButtonRow(label: String, onClick: () -> Unit, primary: Boolean = false) {
    if (primary) androidx.compose.material3.Button(onClick = onClick, modifier = Modifier.fillMaxWidth(), shapes = androidx.compose.material3.ButtonDefaults.shapes()) { Text(label) }
    else androidx.compose.material3.FilledTonalButton(onClick = onClick, modifier = Modifier.fillMaxWidth(), shapes = androidx.compose.material3.ButtonDefaults.shapes()) { Text(label) }
}

/** The less common things to do with a selection. */
@Composable
fun MoreDialog(single: Boolean, onRename: () -> Unit, onRenameMany: () -> Unit, onProperties: () -> Unit, onSelectAll: () -> Unit, onCompress: () -> Unit, onDeleteForever: () -> Unit, onDismiss: () -> Unit) {
    val rows = buildList<Triple<String, ua.olex.family.Glyph, () -> Unit>> {
        if (single) { add(Triple("Rename", ua.olex.family.Glyph.EDIT, onRename)); add(Triple("Properties", ua.olex.family.Glyph.INFO, onProperties)) }
        else add(Triple("Rename with a pattern", ua.olex.family.Glyph.EDIT, onRenameMany))
        add(Triple("Compress", ua.olex.family.Glyph.FOLDER_ZIP, onCompress))
        add(Triple("Select all", ua.olex.family.Glyph.SELECT_ALL, onSelectAll))
        add(Triple("Delete forever", ua.olex.family.Glyph.DELETE, onDeleteForever))
    }
    FamilyDialog(onDismiss) {
        DialogTitle("More")
        Column(verticalArrangement = Arrangement.spacedBy(ua.olex.family.ROW_GAP_DP.dp)) {
            rows.forEachIndexed { i, (label, glyph, action) ->
                ua.olex.family.FamilyRow(ua.olex.family.RowPlace(i == 0, i == rows.lastIndex), label, null, danger = label == "Delete forever", leading = { ua.olex.family.EntryIcon(glyph) }, onClick = action)
            }
        }
    }
}
