package ua.olex.files.model

/**
 * Batch rename with a pattern. Tokens: {name} the old name without extension, {ext} the old extension
 * (with its dot, or nothing), {n} a counter. The counter starts at [start], goes up by [step], and is
 * padded with zeros to [pad] digits. A pattern without {ext} keeps the old extension at the end, since
 * a rename that silently drops it is rarely what anyone wants.
 */
data class RenamePattern(val pattern: String, val start: Int = 1, val step: Int = 1, val pad: Int = 0)

data class RenamePlan(val renames: List<Pair<String, String>>, val problems: List<String>) {
    val ok: Boolean get() = problems.isEmpty()
}

object BatchRename {
    private val forbidden = setOf('/', '\u0000')

    fun plan(names: List<String>, p: RenamePattern, existingOutside: Set<String> = emptySet()): RenamePlan {
        val problems = mutableListOf<String>()
        if (p.pattern.isBlank()) problems += "The pattern is empty."
        if (p.step == 0) problems += "The step cannot be zero."
        val keepsExtension = "{ext}" in p.pattern
        val renames = names.mapIndexed { i, old ->
            val (stem, ext) = Conflicts.split(old)
            val counter = (p.start.toLong() + i.toLong() * p.step).toString().let { if (p.pad > it.length) it.padStart(p.pad, '0') else it }
            var new = p.pattern.replace("{name}", stem).replace("{ext}", ext).replace("{n}", counter)
            if (!keepsExtension) new += ext
            old to new
        }
        for ((old, new) in renames) {
            if (new.isBlank()) problems += "$old would get an empty name."
            if (new.any { it in forbidden }) problems += "$old would get a name with a slash: $new"
            if (new == "." || new == "..") problems += "$old would get an invalid name: $new"
        }
        val targets = renames.map { it.second }
        for (dup in targets.groupBy { it }.filter { it.value.size > 1 }.keys) problems += "Several files would be named $dup."
        // A new name may equal an old one only if that file is renamed too (a shuffle), never a file left alone.
        val renamedOld = renames.map { it.first }.toSet()
        for ((old, new) in renames) if (new != old && new in existingOutside && new !in renamedOld) problems += "$new already exists."
        return RenamePlan(renames.filter { it.first != it.second }, problems.distinct())
    }
}
