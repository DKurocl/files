package ua.olex.files

import android.text.format.Formatter
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import ua.olex.family.Accent
import ua.olex.family.AccentDisc
import ua.olex.family.EmptyState
import ua.olex.family.EntryIcon
import ua.olex.family.FamilyGroup
import ua.olex.family.FamilyRow
import ua.olex.family.Glyph
import ua.olex.family.PageScaffold
import ua.olex.family.RowPlace
import ua.olex.files.model.FileEntry
import ua.olex.files.network.Place
import ua.olex.files.model.Paths

/** What the home page lists, loaded off the main thread. */
data class HomeData(val volumes: List<Volume>, val shortcuts: List<Pair<String, String>>, val recent: List<FileEntry>, val places: List<Place> = emptyList()) {
    companion object { val Empty = HomeData(emptyList(), emptyList(), emptyList()) }
}

@Composable
fun HomeScreen(data: HomeData, bookmarks: List<String>, thumbnails: Thumbnails?, onFolder: (String) -> Unit, onFile: (FileEntry) -> Unit, onUnpin: (String) -> Unit, onTrash: () -> Unit, onPlace: (Place) -> Unit = {}, onPlaceMenu: (Place) -> Unit = {}, onAddPlace: () -> Unit = {}, bottomBar: @Composable () -> Unit = {}, onSettings: (() -> Unit)? = null) {
    val context = LocalContext.current
    PageScaffold("Files", onBack = null, bottomBar = bottomBar, actions = { if (onSettings != null) ua.olex.family.HeaderAction(Glyph.SETTINGS, "Settings", onSettings) }) {
        if (data.volumes.isEmpty() && data.recent.isEmpty()) {
            EmptyState(Glyph.FOLDER_OPEN, "No storage found", "Files could not list any storage on this phone.")
            return@PageScaffold
        }
        FamilyGroup("Storage", data.volumes.map { v -> { place ->
            val summary = if (v.total > 0) "${Formatter.formatShortFileSize(context, v.free)} free of ${Formatter.formatShortFileSize(context, v.total)}" else v.path
            FamilyRow(place, v.label, summary, leading = { AccentDisc(if (v.removable) Glyph.SD_CARD else Glyph.SMARTPHONE, Accent.STORAGE) }, onClick = { onFolder(v.path) })
        } })
        FamilyGroup("Shortcuts", data.shortcuts.map { (label, path) -> { place ->
            FamilyRow(place, label, Paths.normalize(path), leading = { EntryIcon(Glyph.FOLDER) }, onClick = { onFolder(path) })
        } })
        val placeRows = buildList<@Composable (RowPlace) -> Unit> {
            data.places.forEach { p -> add { place -> FamilyRow(place, p.name, "${p.protocol.label} \u00B7 ${p.host}", leading = { AccentDisc(Glyph.CLOUD, Accent.STORAGE) }, onLongClick = { onPlaceMenu(p) }, onClick = { onPlace(p) }) } }
            add { place -> FamilyRow(place, "Add place", "SMB, SFTP or WebDAV", leading = { EntryIcon(Glyph.ADD) }, onClick = onAddPlace) }
        }
        FamilyGroup("Places", placeRows)
        FamilyGroup("Pinned", bookmarks.map { path -> { place ->
            FamilyRow(place, Paths.name(path).ifEmpty { "/" }, path, leading = { EntryIcon(Glyph.BOOKMARK) }, onLongClick = { onUnpin(path) }, onClick = { onFolder(path) })
        } })
        FamilyGroup("Recent", data.recent.take(12).map { e -> { place ->
            FamilyRow(place, e.name, summaryOf(context, e), leading = { FileIcon(e, thumbnails) }, onClick = { onFile(e) })
        } })
        FamilyGroup(null, listOf { place ->
            FamilyRow(place, "Trash", "Deleted files stay for 30 days", leading = { EntryIcon(Glyph.DELETE) }, onClick = onTrash)
        })
    }
}
