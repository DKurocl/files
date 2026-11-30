package ua.olex.files.model

/**
 * Paths as the app sees them: always absolute, "/" separated, no trailing slash except the root, no "."
 * or ".." segments. Every file system speaks this form, whatever its real syntax is.
 */
object Paths {
    const val ROOT = "/"

    /** Cleans a path: collapses repeated slashes, resolves "." and "..", drops a trailing slash. */
    fun normalize(path: String): String {
        val out = ArrayList<String>()
        for (part in path.split('/')) {
            when (part) {
                "", "." -> Unit
                ".." -> if (out.isNotEmpty()) out.removeAt(out.lastIndex)
                else -> out.add(part)
            }
        }
        return if (out.isEmpty()) ROOT else "/" + out.joinToString("/")
    }

    fun parent(path: String): String? {
        val p = normalize(path)
        if (p == ROOT) return null
        val i = p.lastIndexOf('/')
        return if (i <= 0) ROOT else p.substring(0, i)
    }

    fun name(path: String): String = normalize(path).let { if (it == ROOT) "" else it.substringAfterLast('/') }

    fun join(parent: String, child: String): String {
        require('/' !in child) { "A name has no slash: $child" }
        return normalize("$parent/$child")
    }

    /** The extension without its dot, lower case, or "" (a leading dot is part of the name: ".bashrc" has none). */
    fun extension(name: String): String {
        val dot = name.lastIndexOf('.')
        return if (dot <= 0 || dot == name.lastIndex) "" else name.substring(dot + 1).lowercase()
    }

    fun nameWithoutExtension(name: String): String {
        val dot = name.lastIndexOf('.')
        return if (dot <= 0 || dot == name.lastIndex) name else name.substring(0, dot)
    }

    /** The folders from the root to [path], each with its full path: what a breadcrumb bar shows. */
    fun breadcrumb(path: String): List<Pair<String, String>> {
        val p = normalize(path)
        val result = ArrayList<Pair<String, String>>()
        result.add("" to ROOT)
        if (p == ROOT) return result
        var current = ""
        for (part in p.substring(1).split('/')) {
            current += "/$part"
            result.add(part to current)
        }
        return result
    }

    fun isInside(path: String, folder: String): Boolean {
        val p = normalize(path); val f = normalize(folder)
        return f == ROOT && p != ROOT || p.startsWith("$f/")
    }
}
