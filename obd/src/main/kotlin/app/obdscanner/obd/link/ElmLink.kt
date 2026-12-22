package app.obdscanner.obd.link

import java.io.Closeable

/**
 * A raw byte pipe to an ELM327-compatible adapter (TCP socket, or the built-in simulator).
 *
 * The link knows nothing about the ELM327 protocol. [app.obdscanner.obd.elm.Elm327Session]
 * owns prompt handling, timeouts and command serialization.
 */
interface ElmLink : Closeable {
    /** Human readable endpoint, e.g. "192.168.0.10:35000" or "Simulator". */
    val description: String

    /** True for the built-in simulator. The UI must label all data from such a link as simulated. */
    val isSimulated: Boolean

    suspend fun write(data: ByteArray)

    /**
     * Reads whatever bytes are available, waiting up to [timeoutMs].
     * Returns an empty array on timeout. Throws [java.io.IOException] if the link is closed or broken.
     */
    suspend fun read(timeoutMs: Long): ByteArray

    /** Discards anything already buffered (stale bytes from a timed-out command). */
    suspend fun drain()
}
