package ua.olex.files

import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import ua.olex.files.ops.Operation
import ua.olex.files.ops.OperationCenter
import ua.olex.files.ops.Trash
import ua.olex.files.ops.TrashItem

/** What the screens ask for: copy, move, trash, delete for good. Each runs as an operation the service keeps alive. */
class OpsController(
    private val center: OperationCenter,
    private val broker: ConflictBroker,
    val trash: Trash,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val startService: () -> Unit,
) {
    constructor(context: Context, center: OperationCenter, broker: ConflictBroker, trash: Trash, scope: CoroutineScope) :
        this(center, broker, trash, scope, Dispatchers.IO, { context.startForegroundService(Intent(context, OperationService::class.java)) })

    /** Starts watching an operation made elsewhere (extract, compress) and keeps the service alive for it. */
    fun run(op: Operation): Operation { center.track(op); startService(); return op }
    private fun begin(op: Operation): Operation = run(op)

    fun copy(paths: List<String>, targetDir: String) = begin(center.engine.copy(paths, targetDir, broker.resolver))
    fun move(paths: List<String>, targetDir: String) = begin(center.engine.move(paths, targetDir, broker.resolver))
    fun deleteForever(paths: List<String>) = begin(center.engine.delete(paths))

    /** Moves to the trash (a rename on the same volume, so it is quick). [done] gets what went in and what failed. */
    fun moveToTrash(paths: List<String>, done: (trashed: List<TrashItem>, failed: List<String>) -> Unit = { _, _ -> }) {
        scope.launch(io) {
            val ok = mutableListOf<TrashItem>(); val bad = mutableListOf<String>()
            for (p in paths) runCatching { trash.moveToTrash(p) }.onSuccess { ok += it }.onFailure { bad += p }
            done(ok, bad)
        }
    }
}
