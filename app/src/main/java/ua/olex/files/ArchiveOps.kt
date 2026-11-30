package ua.olex.files

import java.io.File
import ua.olex.files.archive.ArchiveFormat
import ua.olex.files.archive.Archiver
import ua.olex.files.fs.FileSystem
import ua.olex.files.ops.OperationCenter
import ua.olex.files.ops.Operation

/** Extract and compress as operations the service keeps alive, like copy and move. [tempDir] holds files opened from inside an archive. */
class ArchiveOps(private val ops: OpsController, private val center: OperationCenter, private val broker: ConflictBroker, private val fs: FileSystem, val tempDir: File) {
    fun extract(archive: File, password: CharArray?, only: Set<String>?, baseFolder: String, targetDir: String): Operation =
        ops.run(Archiver.extract(center.engine, fs, archive, password, only, baseFolder, targetDir, broker.resolver))

    fun compress(sources: List<String>, target: File, format: ArchiveFormat, password: CharArray?): Operation =
        ops.run(Archiver.compress(center.engine, fs, sources, target, format, password))
}
