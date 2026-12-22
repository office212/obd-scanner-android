package app.obdscanner.obd.link

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import javax.net.SocketFactory

/**
 * TCP link to a WiFi ELM327 adapter such as the Vgate iCar2 WiFi (default 192.168.0.10:35000).
 *
 * On Android the [socketFactory] must come from the adapter's `Network` (`network.socketFactory`),
 * otherwise Android may route the socket over mobile data because the adapter WiFi has no internet.
 */
class TcpElmLink private constructor(
    private val socket: Socket,
    override val description: String,
) : ElmLink {

    override val isSimulated: Boolean = false
    private val input: InputStream = socket.getInputStream()
    private val output: OutputStream = socket.getOutputStream()
    private val buffer = ByteArray(1024)

    override suspend fun write(data: ByteArray) = withContext(Dispatchers.IO) {
        output.write(data)
        output.flush()
    }

    override suspend fun read(timeoutMs: Long): ByteArray = withContext(Dispatchers.IO) {
        socket.soTimeout = timeoutMs.coerceIn(1, Int.MAX_VALUE.toLong()).toInt()
        try {
            val n = input.read(buffer)
            if (n < 0) throw IOException("Adapter closed the connection")
            buffer.copyOf(n)
        } catch (_: SocketTimeoutException) {
            ByteArray(0)
        }
    }

    override suspend fun drain() = withContext(Dispatchers.IO) {
        while (input.available() > 0) {
            val n = input.read(buffer, 0, minOf(buffer.size, input.available()))
            if (n <= 0) break
        }
    }

    override fun close() {
        runCatching { socket.close() }
    }

    companion object {
        const val DEFAULT_HOST = "192.168.0.10"
        const val DEFAULT_PORT = 35000

        /**
         * Endpoints used by common ELM327 WiFi clones. Tried only after the configured one fails.
         */
        val KNOWN_ENDPOINTS: List<Pair<String, Int>> = listOf(
            "192.168.0.10" to 35000, // Vgate iCar2 WiFi, most clones
            "192.168.0.10" to 23,
            "192.168.0.123" to 35000,
            "192.168.1.10" to 35000,
            "192.168.4.1" to 35000, // ESP-based adapters
        )

        suspend fun connect(
            host: String,
            port: Int,
            socketFactory: SocketFactory = SocketFactory.getDefault(),
            connectTimeoutMs: Int = 4000,
        ): TcpElmLink = withContext(Dispatchers.IO) {
            val socket = socketFactory.createSocket()
            try {
                socket.tcpNoDelay = true
                socket.keepAlive = true
                socket.connect(InetSocketAddress(host, port), connectTimeoutMs)
            } catch (e: Exception) {
                runCatching { socket.close() }
                throw e
            }
            TcpElmLink(socket, "$host:$port")
        }
    }
}
