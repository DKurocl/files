package ua.olex.files.network

import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.msfscc.FileAttributes
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2CreateOptions
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.mssmb2.SMBApiException
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.connection.Connection
import com.hierynomus.smbj.session.Session
import com.hierynomus.smbj.share.DiskShare
import com.hierynomus.smbj.share.File as SmbFile
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.EnumSet
import java.util.concurrent.TimeUnit
import ua.olex.files.fs.FileSystem
import ua.olex.files.fs.FsError
import ua.olex.files.fs.FsException
import ua.olex.files.model.FileEntry
import ua.olex.files.model.Paths

/**
 * One SMB 2/3 share over smbj. "/" is the share's root. It connects when first used and again after
 * a drop; [close] ends the session so nothing stays open in the background.
 */
class SmbFileSystem(
    private val host: String,
    private val port: Int,
    private val shareName: String,
    private val username: String,
    private val password: String,
    private val domain: String = "",
    override val id: String = "smb",
) : FileSystem, AutoCloseable {
    private var client: SMBClient? = null
    private var connection: Connection? = null
    private var session: Session? = null
    private var share: DiskShare? = null

    init { Crypto.useBouncyCastle() }

    @Synchronized private fun disk(): DiskShare {
        val existing = share
        if (existing != null && existing.isConnected) return existing
        close()
        try {
            val c = SMBClient(SmbConfig.builder().withTimeout(60, TimeUnit.SECONDS).withSoTimeout(60, TimeUnit.SECONDS).build())
            val conn = c.connect(host, port)
            val s = conn.authenticate(AuthenticationContext(username, password.toCharArray(), domain))
            val d = s.connectShare(shareName) as? DiskShare ?: throw FsException(FsError.Io, "$shareName is not a file share")
            client = c; connection = conn; session = s; share = d
            return d
        } catch (e: FsException) { close(); throw e }
        catch (e: SMBApiException) { close(); throw FsException(if (e.status.name.contains("LOGON") || e.status.name.contains("ACCESS_DENIED")) FsError.PermissionDenied else FsError.Io, "Cannot open $shareName on $host: ${e.message}", e) }
        catch (e: IOException) { close(); throw FsException(FsError.Io, "Cannot connect to $host: ${e.message}", e) }
    }

    @Synchronized override fun close() {
        try { share?.close() } catch (_: Exception) { }
        try { session?.close() } catch (_: Exception) { }
        try { connection?.close() } catch (_: Exception) { }
        try { client?.close() } catch (_: Exception) { }
        share = null; session = null; connection = null; client = null
    }

    private fun smbPath(path: String): String = Paths.normalize(path).removePrefix("/").replace('/', '\\')

    private inline fun <T> mapped(path: String, block: (DiskShare) -> T): T = try {
        block(disk())
    } catch (e: FsException) { throw e }
    catch (e: SMBApiException) {
        val name = e.status.name
        throw FsException(when {
            name in NOT_FOUND -> FsError.NotFound
            name == "STATUS_ACCESS_DENIED" || name == "STATUS_LOGON_FAILURE" -> FsError.PermissionDenied
            name == "STATUS_OBJECT_NAME_COLLISION" -> FsError.AlreadyExists
            name == "STATUS_DIRECTORY_NOT_EMPTY" -> FsError.NotEmpty
            name == "STATUS_NOT_A_DIRECTORY" -> FsError.NotADirectory
            name == "STATUS_FILE_IS_A_DIRECTORY" -> FsError.IsADirectory
            else -> FsError.Io
        }, "${e.message}: $path", e)
    } catch (e: IOException) { throw FsException(FsError.Io, "I/O error on $path: ${e.message}", e) }
    catch (e: com.hierynomus.protocol.transport.TransportException) { throw FsException(FsError.Io, "I/O error on $path: ${e.message}", e) }

    private fun isDirAttr(attributes: Long) = attributes and FileAttributes.FILE_ATTRIBUTE_DIRECTORY.value != 0L

    private fun entryOf(path: String, name: String, attributes: Long, size: Long, modified: Long) =
        FileEntry(Paths.normalize(path), isDirAttr(attributes), if (isDirAttr(attributes)) 0 else size, modified, false, name.startsWith(".") || attributes and FileAttributes.FILE_ATTRIBUTE_HIDDEN.value != 0L && name.startsWith("."))

    override fun list(path: String): List<FileEntry> = mapped(path) { d ->
        val p = smbPath(path)
        if (p.isNotEmpty() && !d.folderExists(p)) { if (d.fileExists(p)) throw FsException(FsError.NotADirectory, "Not a folder: $path") else throw FsException(FsError.NotFound, "Not found: $path") }
        val base = Paths.normalize(path)
        d.list(p).filter { it.fileName != "." && it.fileName != ".." }.map { entryOf(Paths.join(base, it.fileName), it.fileName, it.fileAttributes, it.endOfFile, it.lastWriteTime.toEpochMillis()) }
    }

    override fun stat(path: String): FileEntry? = mapped(path) { d ->
        val p = smbPath(path)
        if (p.isEmpty()) return@mapped FileEntry(Paths.ROOT, true, 0, 0)
        try {
            val info = d.getFileInformation(p)
            entryOf(path, Paths.name(path), info.basicInformation.fileAttributes, info.standardInformation.endOfFile, info.basicInformation.lastWriteTime.toEpochMillis())
        } catch (e: SMBApiException) { if (e.status.name in NOT_FOUND) null else throw e }
    }

    private fun open(d: DiskShare, p: String, access: Set<AccessMask>, disposition: SMB2CreateDisposition, options: Set<SMB2CreateOptions> = setOf(SMB2CreateOptions.FILE_NON_DIRECTORY_FILE)): SmbFile =
        d.openFile(p, EnumSet.copyOf(access), EnumSet.of(FileAttributes.FILE_ATTRIBUTE_NORMAL), EnumSet.of(SMB2ShareAccess.FILE_SHARE_READ, SMB2ShareAccess.FILE_SHARE_WRITE, SMB2ShareAccess.FILE_SHARE_DELETE), disposition, EnumSet.copyOf(options))

    override fun openRead(path: String, offset: Long): InputStream = mapped(path) { d ->
        val p = smbPath(path)
        if (d.folderExists(p)) throw FsException(FsError.IsADirectory, "Is a folder: $path")
        val file = open(d, p, setOf(AccessMask.GENERIC_READ), SMB2CreateDisposition.FILE_OPEN)
        object : InputStream() {
            private var position = offset
            private val one = ByteArray(1)
            override fun read(): Int { val n = read(one, 0, 1); return if (n <= 0) -1 else one[0].toInt() and 0xFF }
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (len == 0) return 0
                val n = file.read(b, position, off, len)
                if (n <= 0) return -1
                position += n
                return n
            }
            override fun skip(n: Long): Long { position += n; return n }
            override fun close() { file.close() }
        }
    }

    override fun openWrite(path: String, append: Boolean): OutputStream = mapped(path) { d ->
        val p = smbPath(path)
        val parent = Paths.parent(Paths.normalize(path))
        if (parent != null && smbPath(parent).isNotEmpty() && !d.folderExists(smbPath(parent))) throw FsException(FsError.NotFound, "Not found: $path")
        if (d.folderExists(p)) throw FsException(FsError.IsADirectory, "Is a folder: $path")
        val file = open(d, p, setOf(AccessMask.GENERIC_WRITE, AccessMask.GENERIC_READ), if (append) SMB2CreateDisposition.FILE_OPEN_IF else SMB2CreateDisposition.FILE_OVERWRITE_IF)
        val out = file.getOutputStream(append)
        object : java.io.FilterOutputStream(out) {
            override fun write(b: ByteArray, off: Int, len: Int) { this.out.write(b, off, len) }
            override fun close() { try { super.close() } finally { file.close() } }
        }
    }

    override fun mkdir(path: String) = mapped(path) { d ->
        val p = smbPath(path)
        if (d.folderExists(p) || d.fileExists(p)) throw FsException(FsError.AlreadyExists, "Already exists: $path")
        val parent = Paths.parent(Paths.normalize(path))
        if (parent != null && smbPath(parent).isNotEmpty() && !d.folderExists(smbPath(parent))) throw FsException(FsError.NotFound, "Not found: $path")
        d.mkdir(p)
    }

    override fun mkdirs(path: String) = mapped(path) { d ->
        var built = ""
        for (part in smbPath(path).split('\\').filter { it.isNotEmpty() }) {
            built = if (built.isEmpty()) part else "$built\\$part"
            if (d.fileExists(built)) throw FsException(FsError.NotADirectory, "Not a folder: $path")
            if (!d.folderExists(built)) d.mkdir(built)
        }
    }

    override fun rename(from: String, to: String) = mapped(from) { d ->
        val a = smbPath(from); val b = smbPath(to)
        val isDir = d.folderExists(a)
        if (!isDir && !d.fileExists(a)) throw FsException(FsError.NotFound, "Not found: $from")
        if (d.folderExists(b) || d.fileExists(b)) throw FsException(FsError.AlreadyExists, "Already exists: $to")
        if (Paths.isInside(to, from)) throw FsException(FsError.Io, "Cannot move a folder into itself: $from")
        val entry = d.open(a, EnumSet.of(AccessMask.DELETE, AccessMask.GENERIC_WRITE), EnumSet.of(FileAttributes.FILE_ATTRIBUTE_NORMAL),
            EnumSet.of(SMB2ShareAccess.FILE_SHARE_READ, SMB2ShareAccess.FILE_SHARE_WRITE, SMB2ShareAccess.FILE_SHARE_DELETE), SMB2CreateDisposition.FILE_OPEN,
            if (isDir) EnumSet.of(SMB2CreateOptions.FILE_DIRECTORY_FILE) else EnumSet.of(SMB2CreateOptions.FILE_NON_DIRECTORY_FILE))
        entry.use { it.rename(b, false) }
    }

    override fun delete(path: String, recursive: Boolean) = mapped(path) { d ->
        val p = smbPath(path)
        if (p.isEmpty()) throw FsException(FsError.PermissionDenied, "The root cannot be deleted")
        when {
            d.folderExists(p) -> {
                if (!recursive && d.list(p).any { it.fileName != "." && it.fileName != ".." }) throw FsException(FsError.NotEmpty, "Folder is not empty: $path")
                d.rmdir(p, recursive)
            }
            d.fileExists(p) -> d.rm(p)
            else -> throw FsException(FsError.NotFound, "Not found: $path")
        }
    }

    private companion object {
        val NOT_FOUND = setOf("STATUS_OBJECT_NAME_NOT_FOUND", "STATUS_OBJECT_PATH_NOT_FOUND", "STATUS_NO_SUCH_FILE", "STATUS_NOT_FOUND")
    }
}
