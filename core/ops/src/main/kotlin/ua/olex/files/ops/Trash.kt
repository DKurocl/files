package ua.olex.files.ops

import java.util.Random
import ua.olex.files.fs.FileSystem
import ua.olex.files.fs.FsError
import ua.olex.files.fs.FsException
import ua.olex.files.model.Conflicts
import ua.olex.files.model.Paths

data class TrashItem(val id: String, val originalPath: String, val deletedAt: Long, val size: Long, val isDirectory: Boolean, val root: String) {
    val name: String get() = Paths.name(originalPath)
}

/**
 * Files' own trash: ".Trash-files" at the root of the volume the file lives on, so moving into it is a
 * rename (instant, whatever the size) and nothing crosses volumes. Inside: "files/<id>" holds the item
 * and "index.tsv" says where each came from and when. Restore puts it back (a numbered name if the
 * place is taken); items older than [keepDays] are removed when Files next opens, with no background job.
 */
class Trash(private val fs: FileSystem, private val roots: () -> List<String>, private val clock: () -> Long = System::currentTimeMillis) {
    private fun rootOf(path: String): String {
        val p = Paths.normalize(path)
        return roots().map(Paths::normalize).filter { p == it || Paths.isInside(p, it) }.maxByOrNull { it.length } ?: Paths.ROOT
    }

    private fun folder(root: String) = Paths.join(root, ".Trash-files")
    private fun filesDir(root: String) = Paths.join(folder(root), "files")
    private fun indexPath(root: String) = Paths.join(folder(root), "index.tsv")

    private fun escape(s: String) = s.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n")
    private fun unescape(s: String): String {
        val out = StringBuilder(); var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) { out.append(when (s[i + 1]) { 't' -> '\t'; 'n' -> '\n'; else -> s[i + 1] }); i += 2 } else { out.append(c); i++ }
        }
        return out.toString()
    }

    private fun read(root: String): List<TrashItem> {
        if (fs.stat(indexPath(root)) == null) return emptyList()
        val text = fs.openRead(indexPath(root)).use { String(it.readBytes(), Charsets.UTF_8) }
        return text.lines().filter { it.isNotBlank() }.mapNotNull { line ->
            val f = line.split('\t')
            if (f.size < 5) null else TrashItem(f[0], unescape(f[1]), f[2].toLongOrNull() ?: 0, f[3].toLongOrNull() ?: 0, f[4] == "d", root)
        }.filter { fs.stat(Paths.join(filesDir(root), it.id)) != null }
    }

    private fun write(root: String, items: List<TrashItem>) {
        fs.mkdirs(folder(root))
        val temp = Paths.join(folder(root), "index.tmp")
        fs.openWrite(temp).use { out -> out.write(items.joinToString("\n") { "${it.id}\t${escape(it.originalPath)}\t${it.deletedAt}\t${it.size}\t${if (it.isDirectory) "d" else "f"}" }.toByteArray(Charsets.UTF_8)) }
        if (fs.stat(indexPath(root)) != null) fs.delete(indexPath(root))
        fs.rename(temp, indexPath(root))
    }

    /** Moves [path] into the trash of its volume and records where it came from. */
    @Synchronized
    fun moveToTrash(path: String): TrashItem {
        val entry = fs.stat(path) ?: throw FsException(FsError.NotFound, "Not found: $path")
        val root = rootOf(path)
        val id = "%x%06x".format(clock(), Random().nextInt(0xFFFFFF))
        fs.mkdirs(filesDir(root))
        fs.rename(path, Paths.join(filesDir(root), id))
        val item = TrashItem(id, Paths.normalize(path), clock(), if (entry.isDirectory) 0 else entry.size, entry.isDirectory, root)
        write(root, read(root) + item)
        return item
    }

    /** Everything in every volume's trash, newest first. */
    @Synchronized
    fun items(): List<TrashItem> = (roots().map(Paths::normalize) + Paths.ROOT).distinct().flatMap { runCatching { read(it) }.getOrDefault(emptyList()) }.sortedByDescending { it.deletedAt }

    /** Puts the item back where it was; a taken name gets " (2)". Returns the path it ended up at. */
    @Synchronized
    fun restore(item: TrashItem): String {
        val target = Paths.normalize(item.originalPath)
        val parent = Paths.parent(target) ?: Paths.ROOT
        fs.mkdirs(parent)
        val name = if (fs.stat(target) == null) Paths.name(target) else Conflicts.uniqueName(Paths.name(target), fs.list(parent).map { it.name }.toSet())
        val finalPath = Paths.join(parent, name)
        fs.rename(Paths.join(filesDir(item.root), item.id), finalPath)
        write(item.root, read(item.root).filter { it.id != item.id })
        return finalPath
    }

    /** Removes one item for good. */
    @Synchronized
    fun deleteForever(item: TrashItem) {
        fs.delete(Paths.join(filesDir(item.root), item.id), recursive = true)
        write(item.root, read(item.root).filter { it.id != item.id })
    }

    /** Removes everything; returns how many items went. */
    @Synchronized
    fun empty(): Int = items().onEach { deleteForever(it) }.size

    /** Removes items trashed more than [keepDays] days ago; returns how many went. */
    @Synchronized
    fun purge(keepDays: Int = 30): Int {
        val cutoff = clock() - keepDays * 86_400_000L
        return items().filter { it.deletedAt < cutoff }.onEach { deleteForever(it) }.size
    }
}
