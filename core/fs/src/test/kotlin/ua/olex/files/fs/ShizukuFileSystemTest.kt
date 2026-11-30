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

/** Commands go through the same fake binder: arguments arrive as given and the exit code and output come back. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ShizukuShellTest {
    private fun shell(): ua.olex.files.fs.shizuku.ShizukuShell {
        val service = IFileService.Stub.asInterface(Opaque(FileUserService(LocalFileSystem(Files.createTempDirectory("shell").toFile()))))
        return ua.olex.files.fs.shizuku.ShizukuShell({ service })
    }

    @org.junit.Test fun argumentsArriveWhole() {
        val r = shell().run(listOf("echo", "a b", "c;d", "\$HOME"))
        org.junit.Assert.assertEquals(0, r.exitCode); org.junit.Assert.assertEquals("a b c;d \$HOME", r.output.trim())
    }

    @org.junit.Test fun exitCodeAndErrorOutputComeBack() {
        val r = shell().run(listOf("sh", "-c", "echo oops >&2; exit 3"))
        org.junit.Assert.assertEquals(3, r.exitCode); org.junit.Assert.assertEquals("oops", r.output.trim())
    }

    @org.junit.Test fun aMissingProgramIsAFailureNotACrash() {
        val r = shell().run(listOf("definitely-not-a-program-xyz"))
        org.junit.Assert.assertTrue(r.exitCode != 0 || r.output.isNotEmpty())
    }

    @org.junit.Test fun withoutAHelperTheAnswerIsNotAvailable() {
        val r = ua.olex.files.fs.shizuku.ShizukuShell({ null }).run(listOf("echo", "x"))
        org.junit.Assert.assertEquals(-1, r.exitCode)
    }
}
