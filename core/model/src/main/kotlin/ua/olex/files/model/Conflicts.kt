package ua.olex.files.model

/** What to do when the target of a copy or move already exists. */
enum class ConflictPolicy { Replace, KeepBoth, Skip }

object Conflicts {
    private val compound = setOf("tar.gz", "tar.bz2", "tar.xz", "tar.zst", "tar.lz")

    /**
     * A name that is not in [existing], by adding " (2)", " (3)" before the extension: "photo.jpg" becomes
     * "photo (2).jpg". Compared the way file systems compare for this check: exact text, since the owner's
     * shares may be case sensitive. A name already ending in " (n)" continues from n + 1.
     */
    fun uniqueName(name: String, existing: Set<String>): String {
        if (name !in existing) return name
        val (stem, ext) = split(name)
        val match = Regex("^(.*) \\((\\d+)\\)$").matchEntire(stem)
        val base = match?.groupValues?.get(1) ?: stem
        var n = (match?.groupValues?.get(2)?.toIntOrNull() ?: 1) + 1
        while (true) {
            val candidate = "$base ($n)$ext"
            if (candidate !in existing) return candidate
            n++
        }
    }

    /** (stem, extension with its dot) where a known compound extension like .tar.gz stays together. */
    fun split(name: String): Pair<String, String> {
        val lower = name.lowercase()
        for (c in compound) if (lower.endsWith(".$c") && name.length > c.length + 1) return name.dropLast(c.length + 1) to name.takeLast(c.length + 1)
        val dot = name.lastIndexOf('.')
        return if (dot <= 0 || dot == name.lastIndex) name to "" else name.substring(0, dot) to name.substring(dot)
    }
}
