package ua.olex.files.network

import org.junit.Assume.assumeTrue
import ua.olex.files.fs.FileSystemContract

/**
 * SMB held to the contract against a real Samba server. CI starts one as a service container and
 * passes it in FILES_SMB_*; without it this test is skipped (no SMB server runs on the JVM).
 */
class SmbFileSystemTest : FileSystemContract() {
    override fun open(): Fixture {
        val host = System.getenv("FILES_SMB_HOST")
        assumeTrue("FILES_SMB_HOST is not set: no Samba server to test against", host != null)
        val fs = SmbFileSystem(host!!, System.getenv("FILES_SMB_PORT")?.toInt() ?: 445, System.getenv("FILES_SMB_SHARE") ?: "share", System.getenv("FILES_SMB_USER") ?: "files", System.getenv("FILES_SMB_PASSWORD") ?: "secret")
        // The contract starts from an empty share.
        fun empty() { for (e in fs.list("/")) runCatching { fs.delete(e.path, recursive = true) } }
        empty()
        // SMB refuses " < > | : * ? in names by protocol; Samba cannot delete a name of the full 255 bytes (it fails on close), so the long-name test uses 240.
        return Fixture(fs = fs, close = { empty(); fs.close() }, refusedChars = "\"<>|:*?", longestName = 240, caseInsensitive = true)
    }
}
