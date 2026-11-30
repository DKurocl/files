package ua.olex.files.model

/**
 * Finds identical files cheaply: only files of the same size can match, and only those are hashed.
 * [hash] reads a file's content hash (the caller decides how and may be slow), and is called at most
 * once per candidate; a hash that fails (null) leaves that file out.
 */
object Duplicates {
    fun group(files: List<FileEntry>, hash: (FileEntry) -> String?): List<List<FileEntry>> {
        val candidates = files.filter { !it.isDirectory && it.size > 0 }.groupBy { it.size }.values.filter { it.size > 1 }
        val groups = mutableListOf<List<FileEntry>>()
        for (sameSize in candidates) {
            val byHash = LinkedHashMap<String, MutableList<FileEntry>>()
            for (f in sameSize) { val h = hash(f) ?: continue; byHash.getOrPut(h) { mutableListOf() }.add(f) }
            byHash.values.filter { it.size > 1 }.forEach { groups.add(it.sortedBy { f -> f.path }) }
        }
        return groups.sortedWith(compareByDescending<List<FileEntry>> { it[0].size * (it.size - 1) }.thenBy { it[0].path })
    }

    /** Bytes a group would free if all but one copy were removed. */
    fun wasted(group: List<FileEntry>): Long = group.drop(1).sumOf { it.size }
}
