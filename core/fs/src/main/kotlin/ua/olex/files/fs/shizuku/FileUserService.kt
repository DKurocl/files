package ua.olex.files.fs.shizuku

import android.os.ParcelFileDescriptor
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import ua.olex.files.fs.FileSystem
import ua.olex.files.fs.FsError
import ua.olex.files.fs.FsException
import ua.olex.files.fs.LocalFileSystem
import ua.olex.files.model.Paths

/**
 * Runs in the process Shizuku starts as the shell user (it can read and write Android/data and
 * Android/obb, which the app itself cannot). It is the local file system behind a binder; [fs] is
 * replaced by a temporary folder in tests. Shizuku creates it with the no-argument constructor.
 */
class FileUserService @JvmOverloads constructor(private val fs: FileSystem = LocalFileSystem(File("/"))) : IFileService.Stub() {
    private inline fun <T> mapped(block: () -> T): T = try {
        block()
    } catch (e: FsException) {
        throw IllegalStateException(Wire.error(e.error, e.message))
    } catch (e: IOException) {
        throw IllegalStateException(Wire.error(FsError.Io, e.message))
    }

    override fun destroy() { System.exit(0) }

    override fun list(path: String): ParcelFileDescriptor = mapped {
        val bytes = fs.list(path).joinToString("") { Wire.line(it) + "\n" }.toByteArray(Charsets.UTF_8)
        val pipe = ParcelFileDescriptor.createPipe()
        val writeEnd = pipe[1]
        val write = {
            try { ParcelFileDescriptor.AutoCloseOutputStream(writeEnd).use { it.write(bytes) } } catch (_: IOException) { /* the reader went away */ }
        }
        // What fits in the pipe's buffer is written before returning, so the reader never waits for a thread; a bigger listing needs the thread, since nobody reads until this call returns.
        if (bytes.size <= PIPE_BUFFER) write() else Thread(write, "files-list").start()
        pipe[0]
    }

    override fun stat(path: String): String = mapped { fs.stat(path)?.let(Wire::line) ?: "" }

    override fun openRead(path: String): ParcelFileDescriptor = mapped {
        val entry = fs.stat(path) ?: throw FsException(FsError.NotFound, "Not found: $path")
        if (entry.isDirectory) throw FsException(FsError.IsADirectory, "Is a folder: $path")
        // Open through the file system's own checks, but hand the descriptor out: the reader streams from it directly.
        val real = (fs as? LocalFileSystem)?.toFile(path) ?: throw FsException(FsError.Io, "No descriptor for $path")
        if (!real.canRead()) throw FsException(FsError.PermissionDenied, "Permission denied: $path")
        ParcelFileDescriptor.open(real, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun openWrite(path: String, append: Boolean): ParcelFileDescriptor = mapped {
        val parent = Paths.parent(path)
        if (parent != null && fs.stat(parent)?.isDirectory != true) throw FsException(FsError.NotFound, "Not found: $path")
        val existing = fs.stat(path)
        if (existing?.isDirectory == true) throw FsException(FsError.IsADirectory, "Is a folder: $path")
        val real = (fs as? LocalFileSystem)?.toFile(path) ?: throw FsException(FsError.Io, "No descriptor for $path")
        try {
            val mode = ParcelFileDescriptor.MODE_WRITE_ONLY or ParcelFileDescriptor.MODE_CREATE or (if (append) ParcelFileDescriptor.MODE_APPEND else ParcelFileDescriptor.MODE_TRUNCATE)
            ParcelFileDescriptor.open(real, mode)
        } catch (e: java.io.FileNotFoundException) {
            throw FsException(if (e.message?.contains("Permission denied") == true) FsError.PermissionDenied else FsError.Io, e.message ?: "Cannot open $path", e)
        }
    }

    override fun mkdir(path: String) = mapped { fs.mkdir(path) }
    override fun mkdirs(path: String) = mapped { fs.mkdirs(path) }
    override fun rename(from: String, to: String) = mapped { fs.rename(from, to) }
    override fun delete(path: String, recursive: Boolean) = mapped { fs.delete(path, recursive) }

    override fun run(argv: Array<String>): String {
        if (argv.isEmpty()) throw IllegalArgumentException("No command")
        val process = try { ProcessBuilder(*argv).redirectErrorStream(true).start() } catch (e: IOException) { return "127\n${e.message}" }
        val out = java.io.ByteArrayOutputStream()
        val reader = Thread { process.inputStream.use { input -> val b = ByteArray(8192); while (true) { val n = input.read(b); if (n < 0) break; if (out.size() < MAX_OUTPUT) out.write(b, 0, minOf(n, MAX_OUTPUT - out.size())) } } }
        reader.start()
        if (!process.waitFor(30, java.util.concurrent.TimeUnit.SECONDS)) { process.destroyForcibly(); reader.join(1000); return "124\nTimed out after 30 seconds" }
        reader.join(2000)
        return "${process.exitValue()}\n${out.toString(Charsets.UTF_8)}"
    }

    private companion object { const val PIPE_BUFFER = 32 * 1024; const val MAX_OUTPUT = 64 * 1024 }
}
