package ua.olex.files

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import java.io.File
import java.nio.file.Files
import ua.olex.files.fs.FsError
import ua.olex.files.model.FileEntry
import ua.olex.files.model.SortOrder
import ua.olex.files.model.Sorting

/** Every screen in its states with sample data: what the gallery renders and the accessibility walk checks. */
object Screens {
    private val volumes = mapOf("/storage/emulated/0" to "Internal storage")
    private const val DAY = 86_400_000L
    private val now = 1_795_000_000_000L

    private fun f(name: String, size: Long, days: Int = 1, dir: String = "/storage/emulated/0/Download") = FileEntry("$dir/$name", false, size, now - days * DAY, false, name.startsWith("."))
    private fun d(name: String, days: Int = 2, dir: String = "/storage/emulated/0/Download") = FileEntry("$dir/$name", true, 0, now - days * DAY)

    private val entries = Sorting.sort(listOf(
        d("Фото відпустки"), d("Work"), d("Музика"),
        f("Holiday 001.jpg", 3_400_000), f("Report final.pdf", 1_240_000, 3), f("Backup.tar.gz", 84_000_000, 9), f("Song.flac", 31_000_000, 5),
        f("setup.apk", 12_500_000, 4), f("notes.txt", 2_100, 1), f("日本語のファイル.txt", 540, 12), f("clip.mp4", 220_000_000, 2), f("README", 900, 30),
    ), SortOrder())

    private val path = "/storage/emulated/0/Download"
    private val base = BrowseState(path = path, raw = entries, entries = entries)
    private val homeData = HomeData(
        listOf(Volume("Internal storage", "/storage/emulated/0", false), Volume("SD card", "/storage/1234-5678", true)),
        listOf("Downloads" to "/storage/emulated/0/Download", "Camera" to "/storage/emulated/0/DCIM/Camera", "Screenshots" to "/storage/emulated/0/Pictures/Screenshots"),
        entries.filter { !it.isDirectory }.take(5),
    )

    @Composable
    private fun folder(state: BrowseState) {
        FolderScreen(state, volumes, null, remember { LazyListState() }, remember { LazyGridState() }, {}, {}, {}, {}, {}, {}, {}, {}, {}, {})
    }

    private fun cache(name: String, text: String): File = File(Files.createTempDirectory("files-gallery").toFile(), name).also { it.writeText(text) }

    val all: List<Pair<String, @Composable () -> Unit>> = listOf(
        "home" to { HomeScreen(homeData, listOf("/storage/emulated/0/Documents/Work"), null, {}, {}, {}) },
        "access" to { PageScaffoldForGate() },
        "folder-list" to { folder(base) },
        "folder-grid" to { folder(base.copy(grid = true)) },
        "folder-selecting" to { folder(base.copy(selection = setOf(entries[3].path, entries[5].path))) },
        "folder-empty" to { folder(base.copy(raw = emptyList(), entries = emptyList())) },
        "folder-hidden-only" to { folder(base.copy(raw = listOf(f(".nomedia", 0)), entries = emptyList())) },
        "folder-denied" to { folder(base.copy(raw = emptyList(), entries = emptyList(), error = FsError.PermissionDenied, path = "/storage/emulated/0/Android/data")) },
        "folder-deep" to { folder(base.copy(path = "/storage/emulated/0/Pictures/Screenshots/2026/November/Holiday in the mountains")) },
        "options" to { OptionsPage(false, false, SortOrder(), true, {}, {}, {}, {}, {}) },
        "preview-text" to { PreviewScreen(f("notes.txt", 2100), cache("notes.txt", "Shopping\n- bread\n- milk\n\nКупити хліб і молоко.\n日本語のメモ\n"), {}, {}, {}) },
        "preview-none" to { PreviewScreen(f("clip.mp4", 220_000_000), File("/nonexistent/clip.mp4"), {}, {}, {}) },
    )
}

@Composable
private fun PageScaffoldForGate() {
    ua.olex.family.PageScaffold("Files", onBack = null) {
        ua.olex.family.EmptyState(ua.olex.family.Glyph.FOLDER, "Files needs access to all files",
            "Files shows and manages every folder on the phone, including Downloads and other apps' shared folders. Android asks you to allow this once, on its own settings page.",
            action = "Open settings", onAction = {})
    }
}
