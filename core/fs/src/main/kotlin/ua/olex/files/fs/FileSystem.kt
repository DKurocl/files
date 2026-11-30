package ua.olex.files.fs

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import ua.olex.files.model.FileEntry

/** Why an operation failed, in terms every file system can express. */
enum class FsError { NotFound, AlreadyExists, PermissionDenied, NotADirectory, IsADirectory, NotEmpty, CrossVolume, Io }

class FsException(val error: FsError, message: String, cause: Throwable? = null) : IOException(message, cause)

/**
 * One place files live: the phone, a share, an archive. Every screen and every operation talks to this
 * and nothing else. Paths are absolute and "/" separated (see ua.olex.files.model.Paths); all calls block,
 * so callers run them off the main thread. Every implementation passes the same contract suite
 * (FileSystemContract), so behaviour does not depend on where the files are.
 */
interface FileSystem {
    /** Stable id of this file system ("local", "smb:nas"...). */
    val id: String

    /** Entries of a folder, unsorted. */
    fun list(path: String): List<FileEntry>

    /** The entry at [path] (a symbolic link is followed), or null when there is nothing. */
    fun stat(path: String): FileEntry?

    /** Opens a file for reading from [offset]. The caller closes it. */
    fun openRead(path: String, offset: Long = 0): InputStream

    /** Opens a file for writing (created, or truncated unless [append]). The parent must exist. The caller closes it. */
    fun openWrite(path: String, append: Boolean = false): OutputStream

    /** Creates one folder. Fails if it exists or its parent does not. */
    fun mkdir(path: String)

    /** Creates a folder and any missing parents; fine if it exists. */
    fun mkdirs(path: String)

    /** Renames or moves inside this file system. Fails if the target exists, and with [FsError.CrossVolume] when the target is on another volume (the caller then copies). */
    fun rename(from: String, to: String)

    /** Deletes a file or a folder; a folder with content needs [recursive]. A symbolic link is removed, never followed. */
    fun delete(path: String, recursive: Boolean = false)
}
