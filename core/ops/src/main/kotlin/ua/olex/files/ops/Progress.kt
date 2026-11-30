package ua.olex.files.ops

enum class OpState { Planning, Running, Paused, Done, Cancelled, Failed }

data class Problem(val path: String, val message: String)

/** What a notification and a progress page show for one operation. */
data class Progress(
    val state: OpState = OpState.Planning,
    val bytesDone: Long = 0,
    val bytesTotal: Long = 0,
    val filesDone: Int = 0,
    val filesTotal: Int = 0,
    val current: String = "",
    val bytesPerSecond: Long = 0,
    val etaSeconds: Long? = null,
    val problems: List<Problem> = emptyList(),
) {
    val finished: Boolean get() = state == OpState.Done || state == OpState.Cancelled || state == OpState.Failed
    val fraction: Float get() = if (bytesTotal <= 0) (if (filesTotal == 0) 0f else filesDone.toFloat() / filesTotal) else (bytesDone.toFloat() / bytesTotal).coerceIn(0f, 1f)
}

/**
 * Speed as a smoothed rate over about two seconds, and the time left from it. [clock] is milliseconds;
 * a test passes its own so the maths can be checked without waiting.
 */
class SpeedMeter(private val clock: () -> Long = System::currentTimeMillis) {
    private var lastTime = clock()
    private var lastBytes = 0L
    private var rate = 0.0

    val bytesPerSecond: Long get() = rate.toLong()

    /** Records that [totalBytes] have been done so far; returns the smoothed rate. */
    fun update(totalBytes: Long): Long {
        val now = clock()
        val dt = now - lastTime
        if (dt >= 250) {
            val instant = (totalBytes - lastBytes) * 1000.0 / dt
            rate = if (rate == 0.0) instant else rate * 0.7 + instant * 0.3
            lastTime = now; lastBytes = totalBytes
        }
        return bytesPerSecond
    }

    fun etaSeconds(remaining: Long): Long? = if (rate < 1.0 || remaining <= 0) null else (remaining / rate).toLong() + 1
}
