package ua.olex.files.network

import java.io.File
import java.nio.file.Files
import net.schmizz.sshj.transport.verification.PromiscuousVerifier
import org.apache.sshd.common.file.virtualfs.VirtualFileSystemFactory
import org.apache.sshd.server.SshServer
import org.apache.sshd.server.keyprovider.SimpleGeneratorHostKeyProvider
import org.apache.sshd.sftp.server.SftpSubsystemFactory
import ua.olex.files.fs.FileSystemContract

/** SFTP held to the contract, against Apache MINA's SFTP server running in the test JVM. */
class SftpFileSystemTest : FileSystemContract() {
    override fun open(): Fixture {
        val root = Files.createTempDirectory("files-sftp").toFile()
        val server = SshServer.setUpDefaultServer().apply {
            port = 0
            keyPairProvider = SimpleGeneratorHostKeyProvider(Files.createTempDirectory("files-sftp-key").resolve("host.ser"))
            setPasswordAuthenticator { user, pass, _ -> user == "files" && pass == "secret" }
            subsystemFactories = listOf(SftpSubsystemFactory())
            fileSystemFactory = VirtualFileSystemFactory(root.toPath())
        }
        server.start()
        val fs = SftpFileSystem("127.0.0.1", server.port, "files", "secret", PromiscuousVerifier())
        return Fixture(
            fs = fs,
            close = { fs.close(); server.stop(true); root.deleteRecursively() },
            symlink = { link, target -> Files.createSymbolicLink(File(root, link.removePrefix("/")).toPath(), File(root, target.removePrefix("/")).toPath()) },
        )
    }
}
