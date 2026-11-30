package ua.olex.files

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.RadioButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import ua.olex.family.ConnectedChoice
import ua.olex.family.FamilyGroup
import ua.olex.family.FamilyRow
import ua.olex.family.PageScaffold
import ua.olex.family.RowPlace
import ua.olex.family.SwitchRow
import ua.olex.files.model.SortOrder

/** How the folder is shown: list or grid, hidden files, sort order, and whether the folder is pinned to home. */
@Composable
fun OptionsPage(grid: Boolean, showHidden: Boolean, sort: SortOrder, pinned: Boolean, onGrid: (Boolean) -> Unit, onHidden: (Boolean) -> Unit, onSort: (SortOrder) -> Unit, onPin: (Boolean) -> Unit, onBack: () -> Unit) {
    PageScaffold("View", onBack) {
        ConnectedChoice(listOf("List", "Grid"), if (grid) 1 else 0, { onGrid(it == 1) }, Modifier.fillMaxWidth())
        SwitchRow(RowPlace.Alone, "Hidden files", "Show files and folders whose name starts with a dot.", showHidden, onChange = onHidden)
        SwitchRow(RowPlace.Alone, "Pin to home", "Keep this folder on the home page.", pinned, onChange = onPin)
        FamilyGroup("Sort by", sortChoices.map { (label, order) -> { place -> val chosen = order.key == sort.key && order.descending == sort.descending
        FamilyRow(place, label, null, selected = chosen, trailing = { RadioButton(selected = chosen, onClick = null) }, onClick = { onSort(order) }) } })
    }
}
