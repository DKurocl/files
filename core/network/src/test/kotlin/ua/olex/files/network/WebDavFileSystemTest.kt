package ua.olex.files.network

import java.io.File
import java.nio.file.Files
import org.apache.catalina.Context
import org.apache.catalina.servlets.WebdavServlet
import org.apache.catalina.startup.Tomcat
import ua.olex.files.fs.FileSystemContract

/** WebDAV held to the contract, against Tomcat's own WebDAV servlet running in the test JVM. */
class WebDavFileSystemTest : FileSystemContract() {
    override fun open(): Fixture {
        val docs = Files.createTempDirectory("files-webdav").toFile()
        val tomcat = Tomcat().apply {
            setBaseDir(Files.createTempDirectory("files-tomcat").toString())
            setPort(0)
            connector
        }
        val context: Context = tomcat.addContext("", docs.absolutePath)
        val servlet = Tomcat.addServlet(context, "webdav", WebdavServlet())
        servlet.addInitParameter("readonly", "false")
        servlet.addInitParameter("listings", "true")
        context.addServletMappingDecoded("/*", "webdav")
        tomcat.start()
        val port = tomcat.connector.localPort
        return Fixture(
            fs = WebDavFileSystem("http://127.0.0.1:$port", tempDir = Files.createTempDirectory("files-webdav-tmp").toFile()),
            close = { tomcat.stop(); tomcat.destroy(); docs.deleteRecursively() },
        )
    }
}
