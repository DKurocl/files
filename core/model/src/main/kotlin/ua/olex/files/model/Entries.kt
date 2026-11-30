package ua.olex.files.model

/** One file or folder as a list shows it. [modified] is milliseconds since the epoch, 0 when unknown. */
data class FileEntry(
    val path: String,
    val isDirectory: Boolean,
    val size: Long = 0,
    val modified: Long = 0,
    val isSymlink: Boolean = false,
    val isHidden: Boolean = false,
) {
    val name: String get() = Paths.name(path)
    val extension: String get() = if (isDirectory) "" else Paths.extension(name)
}

enum class SortKey { Name, Modified, Size, Type }

data class SortOrder(val key: SortKey = SortKey.Name, val descending: Boolean = false, val foldersFirst: Boolean = true)

object Sorting {
    /** The comparator for [order]. Folders first (when asked) whatever the direction; ties fall back to the natural name order. */
    fun comparator(order: SortOrder): Comparator<FileEntry> {
        val base: Comparator<FileEntry> = when (order.key) {
            SortKey.Name -> Comparator { a, b -> NaturalOrder.compare(a.name, b.name) }
            SortKey.Modified -> Comparator { a, b -> a.modified.compareTo(b.modified) }
            SortKey.Size -> Comparator { a, b -> a.size.compareTo(b.size) }
            SortKey.Type -> Comparator { a, b -> NaturalOrder.compare(a.extension, b.extension) }
        }
        val directed = if (order.descending) base.reversed() else base
        val withName = directed.thenComparing { a, b -> NaturalOrder.compare(a.name, b.name) }.thenComparing { a, b -> a.path.compareTo(b.path) }
        return if (order.foldersFirst) Comparator<FileEntry> { a, b -> b.isDirectory.compareTo(a.isDirectory) }.thenComparing(withName) else withName
    }

    fun sort(entries: List<FileEntry>, order: SortOrder): List<FileEntry> = entries.sortedWith(comparator(order))
}
