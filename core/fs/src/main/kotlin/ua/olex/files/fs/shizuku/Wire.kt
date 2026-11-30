package ua.olex.files.fs.shizuku

import ua.olex.files.model.FileEntry
import ua.olex.files.model.Paths

/** The text form of an entry that crosses the binder: "name TAB flags TAB size TAB modified", flags being d (folder), l (link), h (hidden) in any order, "-" for none. */
internal object Wire {
    private fun escape(s: String) = s.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n")

    private fun unescape(s: String): String {
        if ('\\' !in s) return s
        val out = StringBuilder()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) { out.append(when (s[i + 1]) { 't' -> '\t'; 'n' -> '\n'; else -> s[i + 1] }); i += 2 } else { out.append(c); i++ }
        }
        return out.toString()
    }

    private const val ERROR_PREFIX = "files-fs:"

    /** An error as text that survives the binder: "files-fs:ORDINAL:message". */
    fun error(error: ua.olex.files.fs.FsError, message: String?): String = "$ERROR_PREFIX${error.ordinal}:${message ?: ""}"

    fun parseError(text: String?): Pair<ua.olex.files.fs.FsError, String>? {
        if (text == null || !text.startsWith(ERROR_PREFIX)) return null
        val rest = text.removePrefix(ERROR_PREFIX)
        val ordinal = rest.substringBefore(':').toIntOrNull() ?: return null
        return (ua.olex.files.fs.FsError.entries.getOrNull(ordinal) ?: ua.olex.files.fs.FsError.Io) to rest.substringAfter(':', "")
    }

    fun line(e: FileEntry): String {
        val flags = buildString { if (e.isDirectory) append('d'); if (e.isSymlink) append('l'); if (e.isHidden) append('h') }.ifEmpty { "-" }
        return "${escape(e.name)}\t$flags\t${e.size}\t${e.modified}"
    }

    /** Parses a line into an entry inside [folder]. */
    fun parse(folder: String, line: String): FileEntry {
        val parts = line.split('\t')
        require(parts.size == 4) { "Bad entry line: $line" }
        val flags = parts[1]
        val name = unescape(parts[0])
        return FileEntry(Paths.join(folder, name), 'd' in flags, parts[2].toLong(), parts[3].toLong(), 'l' in flags, 'h' in flags)
    }
}
