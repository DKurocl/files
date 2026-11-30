package ua.olex.files.fs

import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.channels.FileChannel
import java.nio.channels.Channels
import java.nio.file.AccessDeniedException
import java.nio.file.DirectoryNotEmptyException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.NoSuchFileException
import java.nio.file.NotDirectoryException
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import ua.olex.files.model.FileEntry
import ua.olex.files.model.Paths

/** The phone's own storage. [root] is what "/" means: the real root in the app, a temporary folder in tests. */
class LocalFileSystem(private val root: File = File("/"), override val id: String = "local") : FileSystem {
    private val rootPath: Path = root.toPath()

    /** The real [File] behind a path, for the things that need one (opening with another app, a PDF renderer). */
    fun toFile(path: String): File = real(path).toFile()

    private fun real(path: String): Path {
        val p = Paths.normalize(path)
        return if (p == Paths.ROOT) rootPath else rootPath.resolve(p.substring(1))
    }

    private inline fun <T> mapped(path: String, block: () -> T): T = try {
        block()
    } catch (e: FsException) {
        throw e
    } catch (e: NoSuchFileException) {
        throw FsException(FsError.NotFound, "Not found: $path", e)
    } catch (e: FileAlreadyExistsException) {
        throw FsException(FsError.AlreadyExists, "Already exists: $path", e)
    } catch (e: AccessDeniedException) {
        throw FsException(FsError.PermissionDenied, "Permission denied: $path", e)
    } catch (e: DirectoryNotEmptyException) {
        throw FsException(FsError.NotEmpty, "Folder is not empty: $path", e)
    } catch (e: java.nio.file.AtomicMoveNotSupportedException) {
        throw FsException(FsError.CrossVolume, "Cannot move across volumes: $path", e)
    } catch (e: NotDirectoryException) {
        throw FsException(FsError.NotADirectory, "Not a folder: $path", e)
    } catch (e: java.io.FileNotFoundException) {
        // The stream constructors report a directory, a missing parent and a denied read all as this.
        val p = real(path)
        throw when {
            Files.isDirectory(p) -> FsException(FsError.IsADirectory, "Is a folder: $path", e)
            !Files.exists(p, LinkOption.NOFOLLOW_LINKS) && p.parent != null && !Files.exists(p.parent) -> FsException(FsError.NotFound, "Not found: $path", e)
            e.message?.contains("Permission denied") == true -> FsException(FsError.PermissionDenied, "Permission denied: $path", e)
            else -> FsException(FsError.Io, "Cannot open $path: ${e.message}", e)
        }
    } catch (e: java.io.IOException) {
        if (e.message?.contains("Not a directory") == true) throw FsException(FsError.NotADirectory, "Not a folder: $path", e)
        if (e.message?.contains("Is a directory") == true) throw FsException(FsError.IsADirectory, "Is a folder: $path", e)
        throw FsException(FsError.Io, "I/O error on $path: ${e.message}", e)
    }

    private fun entry(path: String, p: Path): FileEntry {
        val link = Files.isSymbolicLink(p)
        val attrs = try { Files.readAttributes(p, java.nio.file.attribute.BasicFileAttributes::class.java) } catch (e: java.io.IOException) {
            // A dangling link: report the link itself.
            Files.readAttributes(p, java.nio.file.attribute.BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
        }
        val name = p.fileName?.toString() ?: ""
        return FileEntry(Paths.normalize(path), attrs.isDirectory, if (attrs.isDirectory) 0 else attrs.size(), attrs.lastModifiedTime().toMillis(), link, name.startsWith("."))
    }

    override fun list(path: String): List<FileEntry> = mapped(path) {
        val dir = real(path)
        if (!Files.exists(dir)) throw NoSuchFileException(path)
        if (!Files.isDirectory(dir)) throw NotDirectoryException(path)
        val base = Paths.normalize(path)
        Files.newDirectoryStream(dir).use { stream -> stream.map { entry(Paths.join(base, it.fileName.toString()), it) } }
    }

    override fun stat(path: String): FileEntry? = mapped(path) {
        val p = real(path)
        if (!Files.exists(p, LinkOption.NOFOLLOW_LINKS)) null else entry(path, p)
    }

    override fun openRead(path: String, offset: Long): InputStream = mapped(path) {
        val p = real(path)
        if (Files.isDirectory(p)) throw FsException(FsError.IsADirectory, "Is a folder: $path")
        val channel = FileChannel.open(p, StandardOpenOption.READ)
        if (offset > 0) channel.position(offset)
        Channels.newInputStream(channel)
    }

    override fun openWrite(path: String, append: Boolean): OutputStream = mapped(path) {
        val p = real(path)
        if (Files.isDirectory(p)) throw FsException(FsError.IsADirectory, "Is a folder: $path")
        val parent = p.parent
        if (parent != null && !Files.isDirectory(parent)) throw NoSuchFileException(path)
        val options = if (append) arrayOf(StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.APPEND)
            else arrayOf(StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING)
        Channels.newOutputStream(FileChannel.open(p, *options))
    }

    override fun mkdir(path: String) = mapped(path) { Files.createDirectory(real(path)); Unit }

    override fun mkdirs(path: String) = mapped(path) { Files.createDirectories(real(path)); Unit }

    override fun rename(from: String, to: String) = mapped(from) {
        val source = real(from); val target = real(to)
        if (!Files.exists(source, LinkOption.NOFOLLOW_LINKS)) throw NoSuchFileException(from)
        if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) throw FileAlreadyExistsException(to)
        if (Paths.isInside(to, from)) throw FsException(FsError.Io, "Cannot move a folder into itself: $from")
        Files.move(source, target, StandardCopyOption.ATOMIC_MOVE)
        Unit
    }

    override fun delete(path: String, recursive: Boolean) = mapped(path) {
        val p = real(path)
        if (!Files.exists(p, LinkOption.NOFOLLOW_LINKS)) throw NoSuchFileException(path)
        if (Paths.normalize(path) == Paths.ROOT) throw FsException(FsError.PermissionDenied, "The root cannot be deleted")
        if (recursive && Files.isDirectory(p, LinkOption.NOFOLLOW_LINKS)) deleteTree(p) else Files.delete(p)
    }

    private fun deleteTree(dir: Path) {
        Files.newDirectoryStream(dir).use { stream ->
            for (child in stream) if (Files.isDirectory(child, LinkOption.NOFOLLOW_LINKS)) deleteTree(child) else Files.delete(child)
        }
        Files.delete(dir)
    }
}
