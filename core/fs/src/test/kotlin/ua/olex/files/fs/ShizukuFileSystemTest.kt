package ua.olex.files.fs

import android.os.IBinder
import android.os.IInterface
import java.io.File
import java.nio.file.Files
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ua.olex.files.fs.shizuku.FileUserService
import ua.olex.files.fs.shizuku.IFileService
import ua.olex.files.fs.shizuku.ShizukuFileSystem

/** Hides the local interface, so a call is marshalled through parcels like a call to another process. */
private class Opaque(private val inner: IBinder) : IBinder by inner {
    override fun queryLocalInterface(descriptor: String): IInterface? = null
}

/**
 * The Shizuku file system held to the same contract as the phone's own, with a fake binder: the real
 * service class on a temporary folder, reached through a proxy so every call goes through parcels.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ShizukuFileSystemTest : FileSystemContract() {
    override fun open(): Fixture {
        val root = Files.createTempDirectory("files-shizuku").toFile()
        val service = IFileService.Stub.asInterface(Opaque(FileUserService(LocalFileSystem(root))))
        check(service !is FileUserService) { "the fake binder must not be the local stub" }
        return Fixture(
            fs = ShizukuFileSystem({ service }),
            close = { root.deleteRecursively() },
            symlink = { link, target -> Files.createSymbolicLink(File(root, link.removePrefix("/")).toPath(), File(root, target.removePrefix("/")).toPath()) },
            denyRead = { path -> val f = File(root, path.removePrefix("/")); f.setReadable(false, false) && !f.canRead() },
        )
    }
}
