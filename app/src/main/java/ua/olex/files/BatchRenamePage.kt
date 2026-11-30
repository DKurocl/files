package ua.olex.files

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import ua.olex.family.FamilyFab
import ua.olex.family.FamilyGroup
import ua.olex.family.FamilyRow
import ua.olex.family.Glyph
import ua.olex.family.PageScaffold
import ua.olex.family.rememberFabState
import ua.olex.files.model.BatchRename
import ua.olex.files.model.RenamePattern
import ua.olex.files.model.RenamePlan

/** Rename several items by a pattern, with the result shown before anything changes. */
@Composable
fun BatchRenamePage(names: List<String>, namesOutside: Set<String>, onApply: (RenamePlan) -> Unit, onBack: () -> Unit) {
    var pattern by rememberSaveable { mutableStateOf("{name}") }
    var start by rememberSaveable { mutableStateOf("1") }
    var step by rememberSaveable { mutableStateOf("1") }
    var pad by rememberSaveable { mutableStateOf("0") }
    val plan = remember(names, namesOutside, pattern, start, step, pad) {
        BatchRename.plan(names, RenamePattern(pattern, start.toIntOrNull() ?: 1, step.toIntOrNull() ?: 1, pad.toIntOrNull() ?: 0), namesOutside)
    }
    val fab = rememberFabState()
    val number = KeyboardOptions(keyboardType = KeyboardType.Number)
    PageScaffold("Rename ${names.size} items", onBack, fab = fab, floatingActionButton = {
        if (plan.ok && plan.renames.isNotEmpty()) FamilyFab("Rename", Glyph.EDIT, fab, { onApply(plan) })
    }) {
        OutlinedTextField(pattern, { pattern = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Pattern") },
            supportingText = { Text("{name} old name, {ext} old extension, {n} counter") }, keyboardOptions = KeyboardOptions(autoCorrectEnabled = false))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(start, { start = it.filter(Char::isDigit).take(6) }, Modifier.weight(1f), singleLine = true, label = { Text("Start") }, keyboardOptions = number)
            OutlinedTextField(step, { step = it.filter { c -> c.isDigit() || c == '-' }.take(4) }, Modifier.weight(1f), singleLine = true, label = { Text("Step") }, keyboardOptions = number)
            OutlinedTextField(pad, { pad = it.filter(Char::isDigit).take(2) }, Modifier.weight(1f), singleLine = true, label = { Text("Digits") }, keyboardOptions = number)
        }
        for (problem in plan.problems) Text(problem, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
        val shown = names.map { old -> old to (plan.renames.firstOrNull { it.first == old }?.second ?: old) }
        FamilyGroup("Result", shown.map { (old, new) -> { place -> FamilyRow(place, new, if (old == new) "Unchanged" else "was $old") } })
    }
}
