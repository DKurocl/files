package ua.olex.files

import android.content.Context
import android.os.StatFs
import android.os.storage.StorageManager
import android.provider.MediaStore
import java.io.File
import ua.olex.files.model.FileEntry

data class Volume(val label: String, val path: String, val removable: Boolean, private val knownTotal: Long? = null, private val knownFree: Long? = null) {
    val total: Long get() = knownTotal ?: runCatching { StatFs(path).totalBytes }.getOrDefault(0)
    val free: Long get() = knownFree ?: runCatching { StatFs(path).availableBytes }.getOrDefault(0)
}

/** Mounted storage: the internal storage, and any SD card or USB drive that is in. */
fun volumes(context: Context): List<Volume> =
    context.getSystemService(StorageManager::class.java).storageVolumes
        .filter { it.state == "mounted" && it.directory != null }
        .map { Volume(it.getDescription(context), it.directory!!.path, it.isRemovable) }

/** Everyday folders of the internal storage that exist, in the order they are shown. */
fun shortcuts(primary: String): List<Pair<String, String>> =
    listOf("Downloads" to "Download", "Camera" to "DCIM/Camera", "Screenshots" to "Pictures/Screenshots", "Documents" to "Documents")
        .map { it.first to "$primary/${it.second}" }
        .filter { File(it.second).isDirectory }

/** Files added in the last [days] days, newest first, from the media index (no scanning of its own). */
fun recentFiles(context: Context, days: Int = 30, limit: Int = 40): List<FileEntry> {
    val cutoff = System.currentTimeMillis() / 1000 - days * 86_400L
    val uri = MediaStore.Files.getContentUri("external")
    val projection = arrayOf(MediaStore.Files.FileColumns.DATA, MediaStore.Files.FileColumns.SIZE, MediaStore.Files.FileColumns.DATE_MODIFIED)
    val out = ArrayList<FileEntry>()
    runCatching {
        context.contentResolver.query(uri, projection, "${MediaStore.Files.FileColumns.DATE_ADDED} > ? AND ${MediaStore.Files.FileColumns.SIZE} > 0 AND ${MediaStore.Files.FileColumns.IS_TRASHED} = 0 AND ${MediaStore.Files.FileColumns.MIME_TYPE} IS NOT NULL",
            arrayOf(cutoff.toString()), "${MediaStore.Files.FileColumns.DATE_ADDED} DESC")?.use { c ->
            while (c.moveToNext() && out.size < limit) {
                val path = c.getString(0) ?: continue
                if (!File(path).isFile) continue
                out += FileEntry(path, false, c.getLong(1), c.getLong(2) * 1000, false, File(path).name.startsWith("."))
            }
        }
    }
    return out
}
