package ua.olex.files.fs

import java.io.InputStream
import java.io.OutputStream
import ua.olex.files.model.FileEntry
import ua.olex.files.model.Paths

/**
 * One file system for the screens: the phone's own, except the folders only a privileged helper can
 * reach (Android/data and Android/obb of any volume), which go to [privileged]. A rename between the
 * two is [FsError.CrossVolume], so the caller copies, verifies and deletes.
 */
class RoutingFileSystem(
    private val local: FileSystem,
    private val privileged: FileSystem,
    private val isPrivileged: (String) -> Boolean = Companion::isAppDataPath,
    override val id: String = "routing",
) : FileSystem {
    private fun pick(path: String) = if (isPrivileged(Paths.normalize(path))) privileged else local

    override fun list(path: String) = pick(path).list(path)
    override fun stat(path: String): FileEntry? = pick(path).stat(path)
    override fun openRead(path: String, offset: Long): InputStream = pick(path).openRead(path, offset)
    override fun openWrite(path: String, append: Boolean): OutputStream = pick(path).openWrite(path, append)
    override fun mkdir(path: String) = pick(path).mkdir(path)
    override fun mkdirs(path: String) = pick(path).mkdirs(path)
    override fun delete(path: String, recursive: Boolean) = pick(path).delete(path, recursive)

    override fun rename(from: String, to: String) {
        val a = pick(from); val b = pick(to)
        if (a !== b) throw FsException(FsError.CrossVolume, "Cannot move between ${a.id} and ${b.id}: $from")
        a.rename(from, to)
    }

    companion object {
        private val appData = Regex("^(/storage/(?:emulated/\\d+|[^/]+)|/sdcard|/data/media/\\d+|/mnt/[^/]+/[^/]+)/Android/(data|obb)(/.*)?$")

        /** True for Android/data and Android/obb (and what is inside them) on any volume. */
        fun isAppDataPath(path: String): Boolean = appData.matches(path)

        /** Like [isAppDataPath], but an app's own folder (Android/data/<package>) is its own to open, so it stays with the local file system. */
        fun appDataExcept(ownPackage: String): (String) -> Boolean {
            val own = Regex("^.*/Android/(data|obb)/" + Regex.escape(ownPackage) + "(/.*)?$")
            return { path -> appData.matches(path) && !own.matches(path) }
        }
    }
}
