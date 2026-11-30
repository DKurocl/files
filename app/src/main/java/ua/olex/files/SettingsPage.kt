package ua.olex.files

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import ua.olex.family.ConnectedChoice
import ua.olex.family.EntryIcon
import ua.olex.family.FamilyGroup
import ua.olex.family.FamilyRow
import ua.olex.family.Glyph
import ua.olex.family.PageScaffold
import ua.olex.family.RowPlace
import ua.olex.family.SwitchRow
import ua.olex.files.fs.shizuku.ShizukuState

/** What Files does by default, and the state of the two permissions it leans on. */
@Composable
fun SettingsPage(showHidden: Boolean, grid: Boolean, allFilesAccess: Boolean, shizuku: ShizukuState, version: String, onHidden: (Boolean) -> Unit, onGrid: (Boolean) -> Unit, onAccess: () -> Unit, onShizuku: () -> Unit, onBack: () -> Unit) {
    PageScaffold("Settings", onBack) {
        FamilyGroup("Browsing", listOf(
            { p -> SwitchRow(p, "Hidden files", "Show files and folders whose name starts with a dot.", showHidden, onChange = onHidden) },
        ))
        ConnectedChoice(listOf("List", "Grid"), if (grid) 1 else 0, { onGrid(it == 1) }, Modifier.fillMaxWidth())
        FamilyGroup("Access", listOf(
            { p -> FamilyRow(p, "All files access", if (allFilesAccess) "Allowed. Tap to change it in Android settings." else "Not allowed. Files cannot show anything without it.", leading = { EntryIcon(Glyph.FOLDER_OPEN) }, onClick = onAccess) },
            { p -> FamilyRow(p, "Shizuku", shizukuLine(shizuku), leading = { EntryIcon(Glyph.LOCK) }, onClick = onShizuku) },
        ))
        FamilyGroup("About", listOf(
            { p -> FamilyRow(p, "Version", version) },
            { p -> FamilyRow(p, "Trash", "Deleted files wait 30 days, then they are removed the next time Files opens.") },
            { p -> FamilyRow(p, "Background", "Nothing runs in the background except a copy, move or delete you started.") },
        ))
    }
}

private fun shizukuLine(s: ShizukuState) = when (s) {
    ShizukuState.Ready -> "Ready. Android/data and Android/obb are open, and app actions work."
    ShizukuState.Missing -> "Not installed. Tap to get it."
    ShizukuState.Outdated -> "Too old. Tap to update it."
    ShizukuState.NotRunning -> "Installed but not running. Tap to open it."
    ShizukuState.NeedsPermission -> "Running. Tap to allow Files."
    ShizukuState.Denied -> "Files was refused. Allow it in the Shizuku app."
    ShizukuState.Connecting -> "Connecting..."
}
