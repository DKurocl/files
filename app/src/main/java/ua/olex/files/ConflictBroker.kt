package ua.olex.files

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import ua.olex.files.ops.Conflict
import ua.olex.files.ops.ConflictResolver
import ua.olex.files.ops.Resolution

/** A conflict waiting for the owner, with the way to answer it. */
class PendingConflict(val conflict: Conflict, private val answer: CompletableDeferred<Resolution>) {
    fun answer(resolution: Resolution) { answer.complete(resolution) }
}

/**
 * Turns the engine's "this name is taken" question into something a screen can show. One question at a
 * time across all operations; while it waits, its operation waits too, and a notification can bring the
 * owner back.
 */
class ConflictBroker {
    private val _pending = MutableStateFlow<PendingConflict?>(null)
    val pending: StateFlow<PendingConflict?> = _pending
    private val one = Mutex()

    val resolver = ConflictResolver { conflict ->
        one.withLock {
            val deferred = CompletableDeferred<Resolution>()
            _pending.value = PendingConflict(conflict, deferred)
            try { deferred.await() } finally { _pending.value = null }
        }
    }
}
