package ua.olex.files.network

import java.io.File
import ua.olex.files.fs.FileSystem
import ua.olex.files.fs.FsError
import ua.olex.files.fs.FsException
import ua.olex.files.model.FileEntry
import ua.olex.files.model.Paths

/** Builds the file system of a place: the one thing that differs per protocol. */
object PlaceConnector {
    fun connect(place: Place, password: String, tempDir: File, rememberHostKey: (String) -> Unit = {}): FileSystem = when (place.protocol) {
        Protocol.Smb -> SmbFileSystem(place.host, place.port, place.path.trim('/'), place.username, password, id = "smb:${place.id}")
        Protocol.Sftp -> SftpFileSystem(place.host, place.port, place.username, password, TrustOnFirstUse({ place.hostKey }, rememberHostKey), place.path.ifBlank { "/" }, id = "sftp:${place.id}")
        Protocol.WebDav -> {
            val scheme = if (place.useTls) "https" else "http"
            val path = "/" + place.path.trim('/')
            WebDavFileSystem("$scheme://${place.host}:${place.port}${if (path == "/") "" else path}", place.username.ifBlank { null }, password, tempDir.also { it.mkdirs() }, "webdav:${place.id}")
        }
    }
}

/**
 * The places as folders of one tree: "/net/<id>/..." is the place [id]'s file system. Connections
 * open when a place is first used and are all closed by [releaseAll] (called when Files leaves the
 * screen with nothing running), so no network is held while no share is open. Anything outside "/net"
 * goes to [other].
 */
class NetworkMountFileSystem(
    private val other: FileSystem,
    private val connect: (id: String) -> FileSystem?,
    override val id: String = "mounts",
) : FileSystem {
    private val open = HashMap<String, FileSystem>()

    private class Target(val placeId: String, val inner: String)

    private fun target(path: String): Target? {
        val p = Paths.normalize(path)
        if (p != "/net" && !p.startsWith("/net/")) return null
        val rest = p.removePrefix("/net").trim('/')
        if (rest.isEmpty()) return Target("", "/")
        val placeId = rest.substringBefore('/')
        return Target(placeId, "/" + rest.substringAfter('/', ""))
    }

    @Synchronized private fun fsOf(placeId: String): FileSystem =
        open.getOrPut(placeId) { connect(placeId) ?: throw FsException(FsError.NotFound, "That place no longer exists") }

    /** Closes every connection that is open. */
    @Synchronized fun releaseAll() {
        for (fs in open.values) (fs as? AutoCloseable)?.let { try { it.close() } catch (_: Exception) { } }
        open.clear()
    }

    @Synchronized fun release(placeId: String) { open.remove(placeId)?.let { (it as? AutoCloseable)?.close() } }

    private fun lift(placeId: String, e: FileEntry) = e.copy(path = Paths.normalize("/net/$placeId" + e.path))

    override fun list(path: String): List<FileEntry> {
        val t = target(path) ?: return other.list(path)
        if (t.placeId.isEmpty()) return emptyList()
        return fsOf(t.placeId).list(t.inner).map { lift(t.placeId, it) }
    }

    override fun stat(path: String): FileEntry? {
        val t = target(path) ?: return other.stat(path)
        if (t.placeId.isEmpty()) return FileEntry("/net", true, 0, 0)
        return fsOf(t.placeId).stat(t.inner)?.let { lift(t.placeId, it) }
    }

    override fun openRead(path: String, offset: Long) = target(path)?.let { fsOf(it.placeId).openRead(it.inner, offset) } ?: other.openRead(path, offset)
    override fun openWrite(path: String, append: Boolean) = target(path)?.let { fsOf(it.placeId).openWrite(it.inner, append) } ?: other.openWrite(path, append)
    override fun mkdir(path: String) { target(path)?.let { fsOf(it.placeId).mkdir(it.inner) } ?: other.mkdir(path) }
    override fun mkdirs(path: String) { target(path)?.let { fsOf(it.placeId).mkdirs(it.inner) } ?: other.mkdirs(path) }
    override fun delete(path: String, recursive: Boolean) { target(path)?.let { fsOf(it.placeId).delete(it.inner, recursive) } ?: other.delete(path, recursive) }

    override fun rename(from: String, to: String) {
        val a = target(from); val b = target(to)
        when {
            a == null && b == null -> other.rename(from, to)
            a != null && b != null && a.placeId == b.placeId && a.placeId.isNotEmpty() -> fsOf(a.placeId).rename(a.inner, b.inner)
            else -> throw FsException(FsError.CrossVolume, "Cannot move between places: $from")
        }
    }
}
