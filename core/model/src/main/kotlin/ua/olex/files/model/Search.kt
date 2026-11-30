package ua.olex.files.model

/** What a search keeps: a kind of file, a smallest size, a newest-since time. Null or zero means no limit. */
data class SearchFilter(val category: Category? = null, val minSize: Long = 0, val modifiedAfter: Long = 0) {
    val isOpen: Boolean get() = category == null && minSize == 0L && modifiedAfter == 0L
}

object Search {
    /** Words of a query, lower-cased; every word must be somewhere in the name (a name with all of them, in any order). */
    fun words(query: String): List<String> = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }

    fun matches(entry: FileEntry, words: List<String>, filter: SearchFilter): Boolean {
        if (words.isEmpty()) return false
        val name = entry.name.lowercase()
        if (!words.all { it in name }) return false
        if (filter.category != null && (entry.isDirectory || Categories.of(entry.name) != filter.category)) return false
        if (filter.minSize > 0 && (entry.isDirectory || entry.size < filter.minSize)) return false
        if (filter.modifiedAfter > 0 && entry.modified < filter.modifiedAfter) return false
        return true
    }

    /** Best first: names that start with the query, then shorter names, then by name. */
    fun order(results: List<FileEntry>, words: List<String>): List<FileEntry> {
        val first = words.firstOrNull() ?: return results
        return results.sortedWith(compareBy<FileEntry> { if (it.name.lowercase().startsWith(first)) 0 else 1 }.thenBy { it.name.length }.thenComparator { a, b -> NaturalOrder.compare(a.name, b.name) })
    }
}
