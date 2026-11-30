package ua.olex.files.fs.shizuku

import android.os.ParcelFileDescriptor
import android.os.RemoteException
import java.io.InputStream
import java.io.OutputStream
import ua.olex.files.fs.FileSystem
import ua.olex.files.fs.FsError
import ua.olex.files.fs.FsException
import ua.olex.files.model.FileEntry
import ua.olex.files.model.Paths

/**
 * The folders only the shell user can reach, through the [IFileService] a Shizuku UserService
 * offers. [service] returns null while Shizuku is not ready; every call then fails with
 * [FsError.PermissionDenied], which is what the screens turn into "turn on Shizuku".
 */
class ShizukuFileSystem(private val service: () -> IFileService?, override val id: String = "shizuku") : FileSystem {
    private inline fun <T> call(path: String, block: (IFileService) -> T): T {
        val s = service() ?: throw FsException(FsError.PermissionDenied, "Shizuku is not available: $path")
        try {
            return block(s)
        } catch (e: IllegalStateException) {
            // The service reports a failure as an IllegalStateException, one of the few exception types a binder carries.
            val (error, message) = Wire.parseError(e.message) ?: throw FsException(FsError.Io, "Shizuku failed: ${e.message}", e)
            throw FsException(error, message.ifEmpty { "$error: $path" }, e)
        } catch (e: RemoteException) {
            throw FsException(FsError.Io, "Shizuku stopped answering: ${e.message}", e)
        } catch (e: SecurityException) {
            throw FsException(FsError.PermissionDenied, "Shizuku refused: ${e.message}", e)
        }
    }

    override fun list(path: String): List<FileEntry> = call(path) { s ->
        val base = Paths.normalize(path)
        val pfd = s.list(base)
        ParcelFileDescriptor.AutoCloseInputStream(pfd).bufferedReader().use { r -> r.lineSequence().filter { it.isNotEmpty() }.map { Wire.parse(base, it) }.toList() }
    }

    override fun stat(path: String): FileEntry? = call(path) { s ->
        val p = Paths.normalize(path)
        val line = s.stat(p)
        if (line.isEmpty()) null else Wire.parse(Paths.parent(p) ?: "/", line).let { if (p == Paths.ROOT) it.copy(path = Paths.ROOT) else it }
    }

    override fun openRead(path: String, offset: Long): InputStream = call(path) { s ->
        val input = ParcelFileDescriptor.AutoCloseInputStream(s.openRead(Paths.normalize(path)))
        // FileInputStream.skip is an lseek, so starting deep into a big file costs nothing.
        var left = offset
        while (left > 0) { val n = input.skip(left); if (n <= 0) break; left -= n }
        input
    }

    override fun openWrite(path: String, append: Boolean): OutputStream = call(path) { s -> ParcelFileDescriptor.AutoCloseOutputStream(s.openWrite(Paths.normalize(path), append)) }

    override fun mkdir(path: String) = call(path) { it.mkdir(Paths.normalize(path)) }
    override fun mkdirs(path: String) = call(path) { it.mkdirs(Paths.normalize(path)) }
    override fun rename(from: String, to: String) = call(from) { it.rename(Paths.normalize(from), Paths.normalize(to)) }
    override fun delete(path: String, recursive: Boolean) = call(path) { it.delete(Paths.normalize(path), recursive) }
}

/** The result of a command run through the service: its exit code and its output. */
data class ShellOutput(val exitCode: Int, val output: String)

/** Runs commands as the shell user through the Shizuku service, or says plainly that it cannot. */
class ShizukuShell(private val service: () -> IFileService?) {
    fun run(argv: List<String>): ShellOutput {
        val s = service() ?: return ShellOutput(-1, "Shizuku is not available")
        return try {
            val text = s.run(argv.toTypedArray())
            ShellOutput(text.substringBefore('\n').toIntOrNull() ?: -1, text.substringAfter('\n', ""))
        } catch (e: RemoteException) { ShellOutput(-1, "Shizuku stopped answering: ${e.message}") }
        catch (e: IllegalStateException) { ShellOutput(-1, e.message ?: "Shizuku failed") }
        catch (e: IllegalArgumentException) { ShellOutput(-1, e.message ?: "Bad command") }
    }
}
