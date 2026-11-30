package ua.olex.files

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import ua.olex.family.EmptyState
import ua.olex.family.FamilyChip
import ua.olex.family.FamilyRow
import ua.olex.family.Glyph
import ua.olex.family.PageScaffold
import ua.olex.family.ROW_GAP_DP
import ua.olex.family.RowPlace
import ua.olex.family.rememberHaptics
import ua.olex.files.model.FileEntry
import ua.olex.files.model.Paths

/** Search across all storage as you type, with one row of choices each for type, size and date. A tap opens a file or a folder; a long press shows it in its folder. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SearchScreen(state: SearchState, thumbnails: Thumbnails?, bottomBar: @Composable () -> Unit, onQuery: (String) -> Unit, onType: (Int) -> Unit, onSize: (Int) -> Unit, onDate: (Int) -> Unit, onOpen: (FileEntry) -> Unit, onReveal: (FileEntry) -> Unit) {
    val context = LocalContext.current
    val haptics = rememberHaptics()
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (state.query.isEmpty()) runCatching { focus.requestFocus() } }
    PageScaffold("Search", onBack = null, scroll = false, bottomBar = bottomBar) {
        OutlinedTextField(state.query, onQuery, Modifier.fillMaxWidth().focusRequester(focus), singleLine = true, label = { Text("Search files and folders") },
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Search))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { typeChoices.forEachIndexed { i, (label, _) -> FamilyChip(label, state.type == i, { onType(i) }) } }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { sizeChoices.forEachIndexed { i, (label, _) -> FamilyChip(label, state.size == i, { onSize(i) }) } }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { dateChoices.forEachIndexed { i, (label, _) -> FamilyChip(label, state.date == i, { onDate(i) }) } }
        when {
            state.query.isBlank() -> EmptyState(Glyph.SEARCH, "Search everything on the phone", "Type part of a name. Words can come in any order.")
            state.results.isEmpty() && !state.searching -> EmptyState(Glyph.SEARCH, "Nothing found", "No name has all of those words with these filters.")
            else -> {
                if (state.searching && state.results.isEmpty()) Text("Searching...", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(ROW_GAP_DP.dp)) {
                    itemsIndexed(state.results, key = { _, e -> e.path }) { i, e ->
                        FamilyRow(RowPlace(i == 0, i == state.results.lastIndex), e.name, (Paths.parent(e.path) ?: "/") + if (e.isDirectory) "" else " · " + summaryOf(context, e), leading = { FileIcon(e, thumbnails) },
                            onLongClick = { haptics.longPress(); onReveal(e) }, onClick = { onOpen(e) })
                    }
                    if (state.searching || state.capped) item {
                        Text(if (state.capped) "Showing the first 500. Add words or filters to narrow it." else "Still looking...", Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

