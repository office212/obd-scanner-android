package app.obdscanner.obd.sim

import app.obdscanner.obd.link.ElmLink
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException

/** In-memory [ElmLink] backed by [ElmEmulator]. Adds realistic latency so timing code is exercised. */
class SimulatedElmLink(
    val car: SimulatedCar,
    private val latencyMs: Long = 35,
) : ElmLink {
    override val description: String = "Simulator"
    override val isSimulated: Boolean = true

    /** Exposed so tests (and a future debug menu) can inject adapter faults. */
    val emulator = ElmEmulator(car)
    private val pending = StringBuilder()
    private val out = Channel<ByteArray>(Channel.UNLIMITED)
    @Volatile private var closed = false

    override suspend fun write(data: ByteArray) {
        if (closed) throw IOException("closed")
        pending.append(String(data, Charsets.US_ASCII))
        while (true) {
            val idx = pending.indexOf("\r")
            if (idx < 0) break
            val cmd = pending.substring(0, idx)
            pending.delete(0, idx + 1)
            delay(latencyMs)
            out.trySend(emulator.handle(cmd).toByteArray(Charsets.US_ASCII))
        }
    }

    override suspend fun read(timeoutMs: Long): ByteArray {
        if (closed) throw IOException("closed")
        return withTimeoutOrNull(timeoutMs) { out.receive() } ?: ByteArray(0)
    }

    override suspend fun drain() {
        while (out.tryReceive().isSuccess) Unit
    }

    override fun close() {
        closed = true
        out.close()
    }
}
