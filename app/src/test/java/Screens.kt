package ua.olex.files

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ua.olex.files.archive.ArchiveEntry
import ua.olex.files.archive.ArchiveFormat
import ua.olex.files.fs.LocalFileSystem
import ua.olex.files.network.Place
import ua.olex.files.network.Protocol
import ua.olex.files.fs.shizuku.ShizukuState
import ua.olex.files.model.Category
import ua.olex.files.ops.Conflict
import ua.olex.files.ops.OpState
import ua.olex.files.ops.Problem
import ua.olex.files.ops.Progress
import ua.olex.files.ops.TrashItem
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
        listOf(Place("n", "Home NAS", Protocol.Smb, "192.168.1.10", 445, "media", "olex"), Place("w", "Cloud", Protocol.WebDav, "dav.example.com", 443, "/remote.php/dav/files/olex", "olex"), Place("s", "Server", Protocol.Sftp, "example.org", 22, "/", "olex")),
    )

    @Composable
    private fun folder(state: BrowseState, appData: AppDataNotice? = null) {
        FolderScreen(state, volumes, null, remember { LazyListState() }, remember { LazyGridState() }, null, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, appData)
    }

    private fun centred(content: @Composable () -> Unit): @Composable () -> Unit = {
        androidx.compose.foundation.layout.Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { content() }
    }

    private val running = Progress(OpState.Running, 412_000_000, 1_200_000_000, 3, 9, "Holiday 004.mp4", 38_000_000, 21)
    private val problems = Progress(OpState.Done, 5_000_000, 5_000_000, 7, 9, "", 0, null, problems = listOf(Problem("/storage/emulated/0/Download/Locked.pdf", "Permission denied"), Problem("/storage/emulated/0/Download/Broken.zip", "Input/output error")))
    private val trashed = listOf(
        TrashItem("a1", "/storage/emulated/0/Download/Report final.pdf", now - 2 * 3_600_000L, 1_240_000, false, "/storage/emulated/0"),
        TrashItem("a2", "/storage/emulated/0/DCIM/Camera/Holiday 001.jpg", now - 3 * DAY, 3_400_000, false, "/storage/emulated/0"),
        TrashItem("a3", "/storage/emulated/0/Documents/Old projects", now - 20 * DAY, 0, true, "/storage/emulated/0"),
    )
    private val photo = f("Holiday 001.jpg", 3_400_000)

    private val archiveEntries = listOf(
        ArchiveEntry("data", true, 0, now - 9 * DAY), ArchiveEntry("data/random.bin", false, 70_000, now - 9 * DAY), ArchiveEntry("docs", true, 0, now - 9 * DAY),
        ArchiveEntry("docs/note.txt", false, 24, now - 9 * DAY), ArchiveEntry("docs/\u0444\u043e\u0442\u043e \u0432\u0456\u0434\u043f\u0443\u0441\u0442\u043a\u0438.txt", false, 13, now - 9 * DAY),
        ArchiveEntry("docs/deep", true, 0, now - 9 * DAY), ArchiveEntry("readme.txt", false, 25, now - 9 * DAY),
    )

    private fun archiveReady(folder: String): ArchiveState.Ready {
        val shown = Sorting.sort(archiveEntries.filter { it.path.substringBeforeLast('/', "") == folder }.map { FileEntry(it.path, it.isDirectory, it.size, it.modified) }, SortOrder())
        return ArchiveState.Ready(ArchiveFormat.Zip, archiveEntries, folder, shown, emptySet(), false)
    }

    @Composable
    private fun ArchiveShown(state: ArchiveState) {
        ArchiveScreen("Holiday photos.zip", state, null, null, null, {}, {}, {}, {}, {}, {})
    }

    private val apps = listOf(
        AppItem("com.example.game", "Mountain Game", false, true, 412_000_000, now - 3 * DAY, "2.4.1", emptyList(), null),
        AppItem("com.example.old", "Old Reader", false, false, 12_000_000, 0, "1.0", emptyList(), null),
        AppItem("com.android.systemui", "System UI", true, true, 88_000_000, now - DAY, "17", emptyList(), "The status bar, notifications and quick settings"),
    )

    private val report = ua.olex.files.ops.StorageReport(
        mapOf(Category.Images to 41_000_000_000, Category.Video to 62_000_000_000, Category.Audio to 9_000_000_000, Category.Documents to 3_000_000_000, Category.Apks to 1_200_000_000, Category.Archives to 6_000_000_000, Category.Other to 14_000_000_000),
        136_200_000_000, emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList())

    private fun cache(name: String, text: String): File = File(Files.createTempDirectory("files-gallery").toFile(), name).also { it.writeText(text) }

    val all: List<Pair<String, @Composable () -> Unit>> = listOf(
        "home" to { HomeScreen(homeData, listOf("/storage/emulated/0/Documents/Work"), null, {}, {}, {}, {}) },
        "access" to { PageScaffoldForGate() },
        "folder-list" to { folder(base) },
        "folder-grid" to { folder(base.copy(grid = true)) },
        "folder-selecting" to { folder(base.copy(selection = setOf(entries[3].path, entries[5].path))) },
        "folder-empty" to { folder(base.copy(raw = emptyList(), entries = emptyList())) },
        "folder-hidden-only" to { folder(base.copy(raw = listOf(f(".nomedia", 0)), entries = emptyList())) },
        "folder-denied" to { folder(base.copy(raw = emptyList(), entries = emptyList(), error = FsError.PermissionDenied, path = "/storage/emulated/0/Android/data")) },
        "folder-deep" to { folder(base.copy(path = "/storage/emulated/0/Pictures/Screenshots/2026/November/Holiday in the mountains")) },
        "folder-clip" to { folder(base.copy(clip = Clip(listOf(entries[3].path, entries[4].path), false))) },
        "folder-move-clip" to { folder(base.copy(clip = Clip(listOf(entries[3].path), true), notice = "Moved 2 items to the trash.")) },
        "folder-ops-running" to { FolderWithOps(base, listOf(OpRow("Copying 9 items", running, false))) },
        "folder-ops-paused" to { FolderWithOps(base, listOf(OpRow("Moving 9 items", running.copy(state = OpState.Paused), true))) },
        "folder-ops-problems" to { FolderWithOps(base, listOf(OpRow("Copying 9 items", problems, false))) },
        "dialog-new" to centred { NewItemDialog({ _, _ -> }, {}) },
        "dialog-rename" to centred { NameDialog("Rename", "Holiday 001.jpg", "Rename", {}, {}, selectStem = true) },
        "dialog-conflict" to centred { ConflictDialog(Conflict(f("Holiday 001.jpg", 3_400_000, 1), f("Holiday 001.jpg", 2_900_000, 40)), {}) },
        "dialog-more-one" to centred { MoreDialog(true, {}, {}, {}, {}, {}, {}, {}) },
        "dialog-more-many" to centred { MoreDialog(false, {}, {}, {}, {}, {}, {}, {}) },
        "dialog-delete" to centred { ConfirmDialog("Delete forever?", "2 items will be removed for good. This cannot be undone.", "Delete", {}, {}, danger = true) },
        "trash" to { TrashScreen(trashed, null, null, {}, {}, {}, {}, {}) },
        "trash-empty" to { TrashScreen(emptyList(), null, null, {}, {}, {}, {}, {}) },
        "properties-file" to { PropertiesScreen(photo, LocalFileSystem(File("/")), {}) },
        "properties-folder" to { PropertiesScreen(entries[0], LocalFileSystem(File("/")), {}) },
        "batch-rename" to { BatchRenamePage(listOf("IMG_0412.jpg", "IMG_0413.jpg", "IMG_0414.jpg", "Holiday.png"), setOf("Notes.txt"), {}, {}) },
        "archive-root" to { ArchiveShown(archiveReady("")) },
        "archive-folder" to { ArchiveShown(archiveReady("docs")) },
        "archive-selecting" to { ArchiveShown(archiveReady("").let { it.copy(selection = setOf("data", "readme.txt")) }) },
        "archive-password" to { ArchiveShown(ArchiveState.NeedsPassword(false)) },
        "archive-failed" to { ArchiveShown(ArchiveState.Failed("The file is damaged or not an archive Files can read.")) },
        "dialog-password" to centred { PasswordDialog(false, {}, {}) },
        "dialog-password-wrong" to centred { PasswordDialog(true, {}, {}) },
        "dialog-extract" to centred { ExtractDialog("Photos.tar.gz", "everything", {}, {}) },
        "dialog-compress" to centred { CompressDialog("Holiday", { _, _, _ -> }, {}) },
        "appdata-missing" to { folder(base.copy(raw = emptyList(), entries = emptyList(), error = FsError.PermissionDenied, path = "/storage/emulated/0/Android/data"), AppDataNotice.of(ShizukuState.Missing)) },
        "appdata-not-running" to { folder(base.copy(raw = emptyList(), entries = emptyList(), error = FsError.PermissionDenied, path = "/storage/emulated/0/Android/data"), AppDataNotice.of(ShizukuState.NotRunning)) },
        "appdata-permission" to { folder(base.copy(raw = emptyList(), entries = emptyList(), error = FsError.PermissionDenied, path = "/storage/emulated/0/Android/obb"), AppDataNotice.of(ShizukuState.NeedsPermission)) },
        "dialog-place-new" to centred { PlaceDialog(null, null, { _, _ -> }, { _, _ -> }, null, {}) },
        "dialog-place-edit" to centred { PlaceDialog(Place("n", "Home NAS", Protocol.Smb, "192.168.1.10", 445, "media", "olex"), "Connected. 14 items at the top.", { _, _ -> }, { _, _ -> }, {}, {}) },
        "dialog-place-error" to centred { PlaceDialog(Place("w", "Cloud", Protocol.WebDav, "dav.example.com", 443, "/remote.php/dav/files/olex", "olex"), "Could not connect: the server refused the login", { _, _ -> }, { _, _ -> }, {}, {}) },
        "network-denied" to { folder(base.copy(raw = emptyList(), entries = emptyList(), error = FsError.PermissionDenied, path = "/net/n/media")) },
        "network-unreachable" to { folder(base.copy(raw = emptyList(), entries = emptyList(), error = FsError.Io, path = "/net/n/media")) },
        "search-empty" to { SearchScreen(SearchState(), null, {}, {}, {}, {}, {}, {}, {}) },
        "search-results" to { SearchScreen(SearchState(query = "holiday", results = entries.filter { it.name.contains("o") }.take(6), searching = true), null, {}, {}, {}, {}, {}, {}, {}) },
        "search-none" to { SearchScreen(SearchState(query = "zzzz"), null, {}, {}, {}, {}, {}, {}, {}) },
        "storage-scanning" to { StorageScreen(StorageState.Scanning(12500), homeData.volumes.map { Volume(it.label, it.path, it.removable, 256_000_000_000, 80_000_000_000) }, {}, {}, {}) },
        "storage-ready" to { StorageScreen(StorageState.Ready(report, emptyList()), homeData.volumes.map { Volume(it.label, it.path, it.removable, 256_000_000_000, 80_000_000_000) }, {}, {}, {}) },
        "storage-largest" to { StorageListPage(StorageList.LargestFiles, StorageRows(entries.filter { !it.isDirectory }), emptyMap(), null, setOf(entries[5].path), null, {}, {}, {}, {}, {}, {}) },
        "storage-duplicates" to { StorageListPage(StorageList.Duplicates, StorageRows(entries.filter { !it.isDirectory }.take(4), groups = listOf(entries.filter { !it.isDirectory }.take(2), entries.filter { !it.isDirectory }.drop(2).take(2))), emptyMap(), null, setOf(entries[4].path), null, {}, {}, {}, {}, {}, {}) },
        "storage-loading" to { StorageListPage(StorageList.Duplicates, StorageRows(emptyList(), loading = true), emptyMap(), null, emptySet(), null, {}, {}, {}, {}, {}, {}) },
        "storage-empty-list" to { StorageListPage(StorageList.EmptyFolders, StorageRows(emptyList()), emptyMap(), null, emptySet(), null, {}, {}, {}, {}, {}, {}) },
        "apps-list" to { AppsScreen(AppsState.Ready(apps, false, emptyList()), ShizukuState.NotRunning, {}, {}, {}, {}, {}) },
        "apps-loading" to { AppsScreen(AppsState.Loading, ShizukuState.Ready, {}, {}, {}, {}, {}) },
        "app-detail" to { AppDetailPage(apps[0], ShizukuState.Ready, "Cache cleared.", true, {}, {}, {}) },
        "app-detail-protected" to { AppDetailPage(apps[2], ShizukuState.Ready, null, true, {}, {}, {}) },
        "app-detail-no-shizuku" to { AppDetailPage(apps[1], ShizukuState.Missing, null, false, {}, {}, {}) },
        "permissions" to { PermissionsPage(listOf(ua.olex.files.apps.PermissionGroup("android.permission.CAMERA", listOf("com.example.camera", "com.example.chat")), ua.olex.files.apps.PermissionGroup("android.permission.RECORD_AUDIO", listOf("com.example.chat"))), emptyMap(), {}, {}) },
        "options" to { OptionsPage(false, false, SortOrder(), true, {}, {}, {}, {}, {}) },
        "preview-text" to { PreviewScreen(f("notes.txt", 2100), cache("notes.txt", "Shopping\n- bread\n- milk\n\nКупити хліб і молоко.\n日本語のメモ\n"), {}, {}, {}) },
        "preview-none" to { PreviewScreen(f("clip.mp4", 220_000_000), File("/nonexistent/clip.mp4"), {}, {}, {}) },
    )
}

private class OpRow(val title: String, val progress: Progress, val paused: Boolean)

/** The folder with its operations card drawn from fixed progress, since a real operation cannot be frozen mid-way. */
@Composable
private fun FolderWithOps(state: BrowseState, rows: List<OpRow>) {
    FolderScreen(state, mapOf("/storage/emulated/0" to "Internal storage"), null, remember { LazyListState() }, remember { LazyGridState() },
        { androidx.compose.foundation.layout.Column(verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) { for (r in rows) OperationRowContent(r.title, r.progress, r.paused, {}, {}, {}, {}) } },
        {}, {}, {}, {}, {}, {}, {}, {}, {}, {})
}

@Composable
private fun PageScaffoldForGate() {
    ua.olex.family.PageScaffold("Files", onBack = null) {
        ua.olex.family.EmptyState(ua.olex.family.Glyph.FOLDER, "Files needs access to all files",
            "Files shows and manages every folder on the phone, including Downloads and other apps' shared folders. Android asks you to allow this once, on its own settings page.",
            action = "Open settings", onAction = {})
    }
}
