package ua.olex.files.ops

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/** The operations of this run of the app, running or finished, for the progress card and the notification. */
class OperationCenter(val engine: OperationEngine) {
    private val _operations = MutableStateFlow<List<Operation>>(emptyList())
    val operations: StateFlow<List<Operation>> = _operations

    fun track(op: Operation): Operation { _operations.update { it + op }; return op }

    val active: List<Operation> get() = _operations.value.filter { !it.progress.value.finished }

    /** Forgets one operation the owner has seen the result of. */
    fun dismiss(op: Operation) { _operations.update { it - op } }

    /** Forgets operations that are over (the owner has seen the result). */
    fun dismissFinished() { _operations.update { list -> list.filter { !it.progress.value.finished } } }

    fun pauseAll() = active.forEach { it.pause() }
    fun resumeAll() = active.forEach { it.resume() }
    fun cancelAll() = active.forEach { it.cancel() }
}
