package ua.olex.files.ops

import ua.olex.files.fs.FileSystem
import ua.olex.files.fs.FsException
import ua.olex.files.model.Category
import ua.olex.files.model.Categories
import ua.olex.files.model.Duplicates
import ua.olex.files.model.FileEntry
import ua.olex.files.model.Hashes
import ua.olex.files.model.Paths
import ua.olex.files.model.Search
import ua.olex.files.model.SearchFilter

/** Folders Files does not walk: other apps' private data (Shizuku opens them one by one on request), Files' own trash, system pseudo folders. */
object Skip {
    fun walk(path: String): Boolean {
        val name = Paths.name(path)
        if (name == ".Trash-files" || name == ".thumbnails") return true
        return Regex("^(/storage/[^/]+(/[0-9]+)?|/sdcard)/Android/(data|obb)$").matches(path)
    }
}

/** Walks a tree depth first; [checkpoint] runs between entries so a caller can stop it (throw) or pause it. A folder that cannot be read is skipped, not fatal. */
object Walker {
    fun walk(fs: FileSystem, root: String, skip: (String) -> Boolean = Skip::walk, checkpoint: () -> Unit = {}, visit: (FileEntry, children: Int) -> Unit) {
        val stack = ArrayDeque<String>()
        stack.addLast(root)
        while (stack.isNotEmpty()) {
            checkpoint()
            val dir = stack.removeLast()
            val children = try { fs.list(dir) } catch (_: FsException) { continue } catch (_: java.io.IOException) { continue }
            for (c in children) {
                checkpoint()
                if (c.isDirectory) { if (!c.isSymlink && !skip(c.path)) stack.addLast(c.path) }
                visit(c, if (c.isDirectory) -1 else 0)
            }
        }
    }
}

object Searcher {
    /** Calls [onMatch] with each entry under [roots] whose name has every word of [query] and passes [filter]. */
    fun search(fs: FileSystem, roots: List<String>, query: String, filter: SearchFilter = SearchFilter(), checkpoint: () -> Unit = {}, onMatch: (FileEntry) -> Unit) {
        val words = Search.words(query)
        if (words.isEmpty()) return
        for (root in roots) Walker.walk(fs, root, checkpoint = checkpoint) { e, _ -> if (Search.matches(e, words, filter)) onMatch(e) }
    }
}

/** What Storage shows. Sizes are bytes; folders are cumulative (everything below them). */
class StorageReport(
    val byCategory: Map<Category, Long>,
    val totalBytes: Long,
    val largestFolders: List<Pair<FileEntry, Long>>,
    val largestFiles: List<FileEntry>,
    /** Files of equal size (4 KB and up) that may be copies; [StorageScan.duplicates] hashes them. */
    val sameSize: List<List<FileEntry>>,
    val oldDownloads: List<FileEntry>,
    val emptyFolders: List<FileEntry>,
    val apks: List<FileEntry>,
)

object StorageScan {
    const val MIN_DUPLICATE_SIZE = 4096L

    /** One walk of [roots] that collects everything Storage lists. [oldBefore] is the time before which a file in a Download folder counts as old. */
    fun scan(fs: FileSystem, roots: List<String>, oldBefore: Long, checkpoint: () -> Unit = {}, topFolders: Int = 30, topFiles: Int = 50): StorageReport {
        val byCategory = HashMap<Category, Long>()
        val folderBytes = HashMap<String, Long>()
        val folderFiles = HashMap<String, Int>()
        val folders = HashMap<String, FileEntry>()
        val sizes = HashMap<Long, MutableList<FileEntry>>()
        val biggest = java.util.PriorityQueue<FileEntry>(compareBy { it.size })
        val old = mutableListOf<FileEntry>(); val apks = mutableListOf<FileEntry>()
        var total = 0L
        for (root in roots) {
            Walker.walk(fs, root, checkpoint = checkpoint) { e, _ ->
                if (e.isDirectory) { folders[e.path] = e; folderFiles.putIfAbsent(e.path, 0); return@walk }
                total += e.size
                byCategory.merge(Categories.of(e.name), e.size, Long::plus)
                // Credit the file to every folder above it, up to its root.
                var p = Paths.parent(e.path)
                while (p != null && (p == root || Paths.isInside(p, root))) {
                    folderBytes.merge(p, e.size, Long::plus); folderFiles.merge(p, 1, Int::plus)
                    if (p == root) break
                    p = Paths.parent(p)
                }
                if (e.size > 0) { biggest.add(e); if (biggest.size > topFiles) biggest.poll() }
                if (e.size >= MIN_DUPLICATE_SIZE) sizes.getOrPut(e.size) { mutableListOf() }.add(e)
                if (Categories.of(e.name) == Category.Apks) apks += e
                if (e.modified in 1 until oldBefore && "/Download/" in e.path + "/") old += e
            }
        }
        val empty = folders.values.filter { (folderFiles[it.path] ?: 0) == 0 }
            // Report only the top of an empty tree, not every empty child of it.
            .let { all -> val set = all.map { it.path }.toSet(); all.filter { f -> Paths.parent(f.path) !in set } }
        return StorageReport(
            byCategory = byCategory, totalBytes = total,
            largestFolders = folderBytes.entries.sortedByDescending { it.value }.take(topFolders).map { (path, bytes) -> (folders[path] ?: FileEntry(path, true)) to bytes },
            largestFiles = biggest.sortedByDescending { it.size },
            sameSize = sizes.values.filter { it.size > 1 }.sortedByDescending { it[0].size * it.size },
            oldDownloads = old.sortedByDescending { it.size }, emptyFolders = empty.sortedBy { it.path }, apks = apks.sortedByDescending { it.size },
        )
    }

    /** Groups [candidates] (same-size files) by content: the first 64 KB tells most apart cheaply, the whole file settles the rest. */
    fun duplicates(fs: FileSystem, candidates: List<List<FileEntry>>, checkpoint: () -> Unit = {}): List<List<FileEntry>> {
        val flat = candidates.flatten()
        val quick = HashMap<String, String?>()
        val partial = Duplicates.group(flat) { f -> checkpoint(); quick.getOrPut(f.path) { hash(fs, f, 64 * 1024, checkpoint) } }
        return Duplicates.group(partial.flatten()) { f -> checkpoint(); hash(fs, f, Long.MAX_VALUE, checkpoint) }
    }

    private fun hash(fs: FileSystem, f: FileEntry, limit: Long, checkpoint: () -> Unit): String? = try {
        fs.openRead(f.path).use { input ->
            val digest = java.security.MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(64 * 1024); var left = limit
            while (left > 0) { checkpoint(); val n = input.read(buffer, 0, minOf(buffer.size.toLong(), left).toInt()); if (n < 0) break; digest.update(buffer, 0, n); left -= n }
            digest.digest().joinToString("") { "%02x".format(it) }
        }
    } catch (_: java.io.IOException) { null }
}
