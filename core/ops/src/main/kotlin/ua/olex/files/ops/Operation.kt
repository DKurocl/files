package ua.olex.files.ops

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import ua.olex.files.model.ConflictPolicy
import ua.olex.files.model.FileEntry

enum class OpKind(val label: String, val past: String) { Copy("Copy", "Copied"), Move("Move", "Moved"), Delete("Delete", "Deleted"), Extract("Extract", "Extracted"), Compress("Compress", "Compressed") }

/** A name already taken at the target. */
data class Conflict(val source: FileEntry, val existing: FileEntry)

/** The answer to a [Conflict]; [forAll] applies it to every later conflict of the same operation. */
data class Resolution(val policy: ConflictPolicy, val forAll: Boolean = false, val cancel: Boolean = false)

/** Asked on the operation's own coroutine: the answer may take as long as a person needs. */
fun interface ConflictResolver {
    suspend fun resolve(conflict: Conflict): Resolution
}

/** One running or finished copy, move or delete. Watch [progress]; pause, resume and cancel from anywhere. */
class Operation internal constructor(val id: Long, val kind: OpKind, val title: String) {
    private val _progress = MutableStateFlow(Progress())
    val progress: StateFlow<Progress> = _progress
    private val gate = MutableStateFlow(true)
    private val done = CompletableDeferred<Progress>()
    internal var job: Job? = null

    /** What it works on, without the verb: "photos" or "12 items". */
    val subject: String get() = title.substringAfter(' ')

    fun pause() { if (!progress.value.finished) gate.value = false }
    fun resume() { gate.value = true }
    fun cancel() { gate.value = true; job?.cancel() }

    val paused: Boolean get() = !gate.value

    suspend fun await(): Progress = done.await()

    internal fun update(change: (Progress) -> Progress) = _progress.update(change)
    /** The first call wins; later ones (the completion handler after the body already finished) change nothing. */
    @Synchronized
    internal fun finish(final: Progress) { if (!done.isCompleted) { _progress.value = final; done.complete(final) } }

    internal fun <T> askBlocking(block: suspend () -> T): T = kotlinx.coroutines.runBlocking(job ?: kotlin.coroutines.EmptyCoroutineContext) { block() }

    /** For work that blocks its thread (a library reading an archive): stops while paused, throws when cancelled. */
    internal fun checkpointBlocking() {
        job?.ensureActive()
        if (!gate.value) {
            if (_progress.value.state == OpState.Running) update { it.copy(state = OpState.Paused) }
            kotlinx.coroutines.runBlocking(job ?: kotlin.coroutines.EmptyCoroutineContext) { gate.first { it } }
            update { if (it.state == OpState.Paused) it.copy(state = OpState.Running) else it }
        }
        job?.ensureActive()
    }

    /** Suspends while paused. Called between small chunks of work, so a pause takes effect within a buffer. */
    internal suspend fun checkpoint() {
        // A cancel must be noticed here even when nothing is paused: the work between checkpoints blocks.
        currentCoroutineContext().ensureActive()
        if (!gate.value) {
            val before = _progress.value.state
            if (before == OpState.Running) update { it.copy(state = OpState.Paused) }
            gate.first { it }
            update { if (it.state == OpState.Paused) it.copy(state = OpState.Running) else it }
        }
    }
}
