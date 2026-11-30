package ua.olex.files.network

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.PublicKey
import java.util.EnumSet
import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.common.SecurityUtils
import net.schmizz.sshj.sftp.FileMode
import net.schmizz.sshj.sftp.OpenMode
import net.schmizz.sshj.sftp.RemoteFile
import net.schmizz.sshj.sftp.RemoteResourceInfo
import net.schmizz.sshj.sftp.Response
import net.schmizz.sshj.sftp.SFTPClient
import net.schmizz.sshj.sftp.SFTPException
import net.schmizz.sshj.transport.verification.HostKeyVerifier
import ua.olex.files.fs.FileSystem
import ua.olex.files.fs.FsError
import ua.olex.files.fs.FsException
import ua.olex.files.model.FileEntry
import ua.olex.files.model.Paths

/** Trust on first use: the first key a server shows is remembered; later a different key is refused. */
class TrustOnFirstUse(private val known: () -> String?, private val remember: (String) -> Unit) : HostKeyVerifier {
    override fun verify(hostname: String, port: Int, key: PublicKey): Boolean {
        val fingerprint = SecurityUtils.getFingerprint(key)
        val before = known()
        if (before == null) { remember(fingerprint); return true }
        return before == fingerprint
    }

    override fun findExistingAlgorithms(hostname: String, port: Int): List<String> = emptyList()
}

/**
 * An SFTP server over sshj. [basePath] is what "/" means on the server. It connects when first used
 * and again after a drop; [close] ends the connection (nothing stays open in the background).
 */
class SftpFileSystem(
    private val host: String,
    private val port: Int,
    private val username: String,
    private val password: String,
    private val verifier: HostKeyVerifier,
    private val basePath: String = "/",
    override val id: String = "sftp",
) : FileSystem, AutoCloseable {
    private var ssh: SSHClient? = null
    private var sftp: SFTPClient? = null

    init { Crypto.useBouncyCastle() }

    @Synchronized private fun client(): SFTPClient {
        val existing = sftp
        if (existing != null && ssh?.isConnected == true && ssh?.isAuthenticated == true) return existing
        close()
        try {
            val c = SSHClient()
            c.addHostKeyVerifier(verifier)
            c.connectTimeout = 15_000; c.timeout = 60_000
            c.connect(host, port)
            c.authPassword(username, password)
            ssh = c; sftp = c.newSFTPClient()
        } catch (e: IOException) {
            close()
            throw FsException(if (e.message?.contains("Auth fail", true) == true || e.message?.contains("authenticat", true) == true) FsError.PermissionDenied else FsError.Io, "Cannot connect to $host: ${e.message}", e)
        }
        return sftp!!
    }

    @Synchronized override fun close() {
        try { sftp?.close() } catch (_: IOException) { }
        try { ssh?.disconnect() } catch (_: IOException) { }
        sftp = null; ssh = null
    }

    private fun remote(path: String): String {
        val p = Paths.normalize(path)
        val b = basePath.trimEnd('/')
        return if (p == Paths.ROOT) b.ifEmpty { "/" } else b + p
    }

    private inline fun <T> mapped(path: String, block: (SFTPClient) -> T): T = try {
        block(client())
    } catch (e: FsException) { throw e }
    catch (e: SFTPException) {
        throw FsException(when (e.statusCode) {
            Response.StatusCode.NO_SUCH_FILE, Response.StatusCode.NO_SUCH_PATH -> FsError.NotFound
            Response.StatusCode.PERMISSION_DENIED -> FsError.PermissionDenied
            Response.StatusCode.FILE_ALREADY_EXISTS -> FsError.AlreadyExists
            Response.StatusCode.DIR_NOT_EMPTY -> FsError.NotEmpty
            Response.StatusCode.NOT_A_DIRECTORY -> FsError.NotADirectory
            Response.StatusCode.FILE_IS_A_DIRECTORY -> FsError.IsADirectory
            else -> FsError.Io
        }, "${e.message ?: e.statusCode}: $path", e)
    } catch (e: IOException) { throw FsException(FsError.Io, "I/O error on $path: ${e.message}", e) }

    private fun entry(path: String, name: String, attrs: net.schmizz.sshj.sftp.FileAttributes, link: Boolean = false): FileEntry {
        val dir = attrs.type == FileMode.Type.DIRECTORY
        return FileEntry(Paths.normalize(path), dir, if (dir) 0 else attrs.size, attrs.mtime * 1000L, link, name.startsWith("."))
    }

    override fun list(path: String): List<FileEntry> = mapped(path) { c ->
        val base = Paths.normalize(path)
        val st = c.statExistence(remote(path)) ?: throw FsException(FsError.NotFound, "Not found: $path")
        if (st.type != FileMode.Type.DIRECTORY) throw FsException(FsError.NotADirectory, "Not a folder: $path")
        c.ls(remote(path)).filter { it.name != "." && it.name != ".." }.map { r: RemoteResourceInfo ->
            val child = Paths.join(base, r.name)
            // A link is shown as what it points at when that can be read, else as itself.
            val target = if (r.attributes.type == FileMode.Type.SYMLINK) c.statExistence(r.path) else null
            if (r.attributes.type == FileMode.Type.SYMLINK) entry(child, r.name, target ?: r.attributes, link = true) else entry(child, r.name, r.attributes)
        }
    }

    override fun stat(path: String): FileEntry? = mapped(path) { c ->
        val p = Paths.normalize(path)
        val attrs = try { c.lstat(remote(p)) } catch (e: SFTPException) { if (e.statusCode == Response.StatusCode.NO_SUCH_FILE) return@mapped null else throw e }
        if (attrs.type == FileMode.Type.SYMLINK) { val target = c.statExistence(remote(p)); entry(p, Paths.name(p), target ?: attrs, link = true) } else entry(p, Paths.name(p), attrs)
    }

    override fun openRead(path: String, offset: Long): InputStream = mapped(path) { c ->
        val st = c.statExistence(remote(path)) ?: throw FsException(FsError.NotFound, "Not found: $path")
        if (st.type == FileMode.Type.DIRECTORY) throw FsException(FsError.IsADirectory, "Is a folder: $path")
        val file: RemoteFile = c.open(remote(path), EnumSet.of(OpenMode.READ))
        val stream = file.ReadAheadRemoteFileInputStream(16, offset)
        object : java.io.FilterInputStream(stream) { override fun close() { try { super.close() } finally { file.close() } } }
    }

    override fun openWrite(path: String, append: Boolean): OutputStream = mapped(path) { c ->
        val parent = Paths.parent(Paths.normalize(path))
        if (parent != null && c.statExistence(remote(parent))?.type != FileMode.Type.DIRECTORY) throw FsException(FsError.NotFound, "Not found: $path")
        val existing = c.statExistence(remote(path))
        if (existing?.type == FileMode.Type.DIRECTORY) throw FsException(FsError.IsADirectory, "Is a folder: $path")
        val modes = if (append) EnumSet.of(OpenMode.WRITE, OpenMode.CREAT, OpenMode.APPEND) else EnumSet.of(OpenMode.WRITE, OpenMode.CREAT, OpenMode.TRUNC)
        val file = c.open(remote(path), modes)
        val stream = file.RemoteFileOutputStream(if (append) existing?.size ?: 0 else 0, 16)
        object : java.io.FilterOutputStream(stream) {
            override fun write(b: ByteArray, off: Int, len: Int) { out.write(b, off, len) }
            override fun close() { try { super.close() } finally { file.close() } }
        }
    }

    override fun mkdir(path: String) = mapped(path) { c ->
        if (c.statExistence(remote(path)) != null) throw FsException(FsError.AlreadyExists, "Already exists: $path")
        c.mkdir(remote(path))
    }

    override fun mkdirs(path: String) = mapped(path) { c ->
        val existing = c.statExistence(remote(path))
        if (existing != null) { if (existing.type != FileMode.Type.DIRECTORY) throw FsException(FsError.NotADirectory, "Not a folder: $path"); return@mapped }
        c.mkdirs(remote(path))
    }

    override fun rename(from: String, to: String) = mapped(from) { c ->
        if (c.statExistence(remote(from)) == null) throw FsException(FsError.NotFound, "Not found: $from")
        if (c.statExistence(remote(to)) != null) throw FsException(FsError.AlreadyExists, "Already exists: $to")
        if (Paths.isInside(to, from)) throw FsException(FsError.Io, "Cannot move a folder into itself: $from")
        c.rename(remote(from), remote(to))
    }

    override fun delete(path: String, recursive: Boolean): Unit = mapped(path) { c ->
        val p = Paths.normalize(path)
        if (p == Paths.ROOT) throw FsException(FsError.PermissionDenied, "The root cannot be deleted")
        val attrs = try { c.lstat(remote(p)) } catch (e: SFTPException) { if (e.statusCode == Response.StatusCode.NO_SUCH_FILE) throw FsException(FsError.NotFound, "Not found: $path") else throw e }
        if (attrs.type == FileMode.Type.DIRECTORY) {
            val children = c.ls(remote(p)).filter { it.name != "." && it.name != ".." }
            if (children.isNotEmpty() && !recursive) throw FsException(FsError.NotEmpty, "Folder is not empty: $path")
            for (child in children) delete(Paths.join(p, child.name), true)
            c.rmdir(remote(p))
        } else c.rm(remote(p))
    }
}
