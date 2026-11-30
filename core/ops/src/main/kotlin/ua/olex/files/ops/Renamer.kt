package ua.olex.files.ops

import java.util.Random
import ua.olex.files.fs.FileSystem
import ua.olex.files.fs.FsError
import ua.olex.files.fs.FsException
import ua.olex.files.model.Paths

/**
 * Renames several files of one folder at once, correctly even when the names swap (a to b while b to c).
 * Every file first goes to a unique temporary name, then to its final one; if anything fails, every
 * file is put back under its old name, so a batch is all or nothing.
 */
object Renamer {
    fun apply(fs: FileSystem, dir: String, renames: List<Pair<String, String>>) {
        val token = "%06x".format(Random().nextInt(0xFFFFFF))
        val temp = renames.mapIndexed { i, (old, _) -> Triple(old, Paths.join(dir, ".renaming-$token-$i"), renames[i].second) }
        val moved = mutableListOf<Triple<String, String, String>>()
        val finished = mutableListOf<Triple<String, String, String>>()
        try {
            for (t in temp) { fs.rename(Paths.join(dir, t.first), t.second); moved += t }
            for (t in temp) {
                val target = Paths.join(dir, t.third)
                if (fs.stat(target) != null) throw FsException(FsError.AlreadyExists, "Already exists: ${t.third}")
                fs.rename(t.second, target); finished += t
            }
        } catch (e: Throwable) {
            for (t in finished.asReversed()) runCatching { fs.rename(Paths.join(dir, t.third), t.second) }
            for (t in moved.asReversed()) runCatching { fs.rename(t.second, Paths.join(dir, t.first)) }
            throw e
        }
    }
}
