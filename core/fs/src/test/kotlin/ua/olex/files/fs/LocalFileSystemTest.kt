package ua.olex.files.fs

import java.io.File
import java.nio.file.Files
import ua.olex.files.model.FileEntry

class LocalFileSystemTest : FileSystemContract() {
    override fun open(): Fixture {
        val root = Files.createTempDirectory("files-contract").toFile()
        val fs = LocalFileSystem(root)
        return Fixture(
            fs = fs,
            close = { root.deleteRecursively() },
            symlink = { link, target -> Files.createSymbolicLink(File(root, link.removePrefix("/")).toPath(), File(root, target.removePrefix("/")).toPath()) },
            denyRead = { path -> val f = File(root, path.removePrefix("/")); f.setReadable(false, false) && !f.canRead() },
        )
    }
}
