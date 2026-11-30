package ua.olex.files.fs.shizuku;

import android.os.ParcelFileDescriptor;

/**
 * What the Shizuku UserService (running as the shell user, which may read Android/data) offers. Errors
 * cross the binder as ServiceSpecificException whose code is the ordinal of ua.olex.files.fs.FsError.
 * Entries travel as text lines ("name TAB flags TAB size TAB modified"), a listing through a pipe so a
 * folder of any size fits, and file content through file descriptors, so nothing is limited by the
 * binder's 1 MB transaction.
 */
interface IFileService {
    /** The id Shizuku reserves for tearing the service down. */
    void destroy() = 16777114;

    /** Read end of a pipe that carries every entry of the folder, one line each. */
    ParcelFileDescriptor list(String path) = 1;

    /** One line for the entry, or an empty string when there is none. */
    String stat(String path) = 2;

    /** The file opened for reading from its start; the caller seeks. */
    ParcelFileDescriptor openRead(String path) = 3;
    ParcelFileDescriptor openWrite(String path, boolean append) = 4;

    void mkdir(String path) = 5;
    void mkdirs(String path) = 6;
    void rename(String from, String to) = 7;
    void delete(String path, boolean recursive) = 8;

    /** Runs a command as the shell user and returns its exit code, a new line, then what it printed (merged output, at most 64 KB). */
    String run(in String[] argv) = 9;
}
