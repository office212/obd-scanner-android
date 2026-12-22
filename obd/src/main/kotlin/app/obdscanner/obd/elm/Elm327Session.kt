package app.obdscanner.obd.elm

import app.obdscanner.obd.link.ElmLink
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Serialized command channel to an ELM327.
 *
 * Exactly one command is on the wire at a time (a [Mutex] acts as the FIFO command queue), so polling
 * can never flood the adapter or the vehicle bus. Every exchange waits for the `>` prompt or a deadline.
 * After a timeout the session pauses briefly and drains stale bytes so a late answer is not mistaken
 * for the next command's reply.
 */
class Elm327Session(
    val link: ElmLink,
    val log: CommandLog = CommandLog(),
    private val clock: () -> Long = System::currentTimeMillis,
    /** Minimum quiet time between two commands, to be gentle with slow ECUs and cheap clones. */
    private val minGapMs: Long = 15,
) {
    private val mutex = Mutex()
    private var lastCommandEnd = 0L

    /** Commands sent on this session (for drop diagnostics: how much load before the car went silent). */
    @Volatile var commandsSent: Long = 0
        private set

    @Volatile
    var closed: Boolean = false
        private set

    suspend fun execute(command: String, timeoutMs: Long = DEFAULT_TIMEOUT_MS): ElmResponse = mutex.withLock {
        check(!closed) { "Session closed" }
        val gap = clock() - lastCommandEnd
        if (gap < minGapMs) delay(minGapMs - gap)
        try {
            exchange(command, timeoutMs)
        } finally {
            lastCommandEnd = clock()
        }
    }

    private suspend fun exchange(command: String, timeoutMs: Long): ElmResponse {
        link.drain()
        commandsSent++
        log.add(LogKind.TX, command)
        val start = clock()
        link.write((command + "\r").toByteArray(Charsets.US_ASCII))
        val sb = StringBuilder()
        val deadline = start + timeoutMs
        var timedOut = false
        while (true) {
            val remaining = deadline - clock()
            if (remaining <= 0) {
                timedOut = true
                break
            }
            val chunk = link.read(remaining)
            if (chunk.isEmpty()) continue
            // Some clones emit NUL bytes; drop them.
            for (b in chunk) if (b.toInt() != 0) sb.append(b.toInt().toChar())
            if (sb.indexOf(">") >= 0) break
        }
        val duration = clock() - start
        val raw = sb.toString()
        val response = ElmResponseClassifier.classify(command, raw, duration, timedOut)
        if (timedOut) {
            log.add(LogKind.ERROR, "timeout after ${duration}ms ${if (raw.isNotBlank()) "(partial: ${raw.trim()})" else ""}")
            delay(RECOVERY_PAUSE_MS)
            runCatching { link.drain() }
        } else {
            log.add(LogKind.RX, raw.replace(">", "").trim().ifEmpty { "(empty)" } + "  [${duration}ms]")
        }
        return response
    }

    fun close() {
        closed = true
        link.close()
    }

    companion object {
        const val DEFAULT_TIMEOUT_MS = 2_500L
        const val RESET_TIMEOUT_MS = 5_000L
        /** First OBD request may trigger a protocol search through all protocols; allow plenty of time. */
        const val SEARCH_TIMEOUT_MS = 20_000L
        const val RECOVERY_PAUSE_MS = 300L
    }
}
