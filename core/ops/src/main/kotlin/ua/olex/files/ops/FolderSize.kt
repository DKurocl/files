package ua.olex.files.ops

import ua.olex.files.fs.FileSystem
import ua.olex.files.fs.FsException
import ua.olex.files.model.Paths

/** What a folder holds in total: bytes of every file below it, and how many files and folders. */
data class FolderTotals(val bytes: Long, val files: Int, val folders: Int)

object FolderSize {
    /** Walks [path] (a file counts as itself). Unreadable subfolders are skipped, not fatal; [checkpoint] lets a caller stop the walk. */
    fun of(fs: FileSystem, path: String, checkpoint: () -> Unit = {}): FolderTotals {
        var bytes = 0L; var files = 0; var folders = 0
        val pending = ArrayDeque<String>()
        val root = fs.stat(path) ?: return FolderTotals(0, 0, 0)
        if (!root.isDirectory) return FolderTotals(root.size, 1, 0)
        pending += path
        while (pending.isNotEmpty()) {
            checkpoint()
            val dir = pending.removeLast()
            val children = try { fs.list(dir) } catch (_: FsException) { continue }
            for (c in children) {
                if (c.isDirectory) { folders++; pending += Paths.join(dir, c.name) } else { files++; bytes += c.size }
            }
        }
        return FolderTotals(bytes, files, folders)
    }
}
