package ua.olex.files.ops

/**
 * What a blocking job (extracting, compressing) reports to its [Operation]: how much there is, how much
 * is done, what it is on, what went wrong. [advance] is also the pause and cancel point, so call it as
 * bytes move; a paused job waits inside it and a cancelled one is stopped by it.
 */
class Work internal constructor(private val op: Operation, private val clock: () -> Long) {
    private val meter = SpeedMeter(clock)
    private var bytesDone = 0L
    private var bytesTotal = 0L
    private var filesDone = 0
    private var filesTotal = 0
    private var current = ""
    private var lastPublish = 0L
    private val problems = mutableListOf<Problem>()

    val failed: Boolean get() = problems.isNotEmpty()

    fun totals(bytes: Long, files: Int) { bytesTotal = bytes; filesTotal = files; publish(force = true) }
    fun current(name: String) { current = name; publish() }
    fun fileDone() { filesDone++; publish() }
    fun problem(path: String, e: Throwable) { problems += Problem(path, e.message ?: e.toString()); publish(force = true) }

    fun advance(bytes: Long) {
        bytesDone += bytes
        op.checkpointBlocking()
        publish()
    }

    /** Asks something that suspends (a conflict question) from blocking code; a cancel of the operation ends the wait. */
    fun <T> ask(block: suspend () -> T): T = op.askBlocking(block)

    /** A pause or cancel point with no bytes, for the gaps between files. */
    fun checkpoint() = op.checkpointBlocking()

    private fun publish(force: Boolean = false, state: OpState = OpState.Running) {
        val now = clock()
        if (!force && now - lastPublish < 100) return
        lastPublish = now
        val speed = meter.update(bytesDone)
        op.update { p -> p.copy(state = if (p.state == OpState.Paused && state == OpState.Running) p.state else state, bytesDone = bytesDone, bytesTotal = bytesTotal,
            filesDone = filesDone, filesTotal = filesTotal, current = current, bytesPerSecond = speed, etaSeconds = meter.etaSeconds(bytesTotal - bytesDone), problems = problems.toList()) }
    }

    internal fun finish() {
        val state = if (problems.isNotEmpty() && filesDone == 0 && bytesDone == 0L) OpState.Failed else OpState.Done
        lastPublish = 0
        publish(force = true, state = state)
        op.finish(op.progress.value.copy(state = state, bytesPerSecond = 0, etaSeconds = null))
    }
}
