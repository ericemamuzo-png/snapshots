package way.christo.snapshots.poc

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.util.concurrent.TimeUnit

/**
 * Debug-build-only outbound relay transport.
 *
 * The caller supplies a short-lived device token after a separate pairing
 * exchange. The token is used only to create the Authorization header and is
 * not persisted by this class. Incoming messages are always passed through
 * DebugCommandRouter before a response is sent.
 */
internal class DebugBridgeTransport(
    private val router: DebugCommandRouter,
    private val listener: Listener
) {
    interface Listener {
        fun onStateChanged(state: State, detail: String? = null)
    }

    enum class State { DISCONNECTED, CONNECTING, CONNECTED }

    @Volatile private var socket: WebSocket? = null
    @Volatile private var client: OkHttpClient? = null
    @Volatile private var state: State = State.DISCONNECTED

    @Synchronized
    fun connect(relayUrl: String, deviceToken: String): Boolean {
        if (state != State.DISCONNECTED) return false
        val endpoint = try { java.net.URI(relayUrl) } catch (_: Exception) { null }
        if (endpoint == null || endpoint.scheme != "wss" ||
            endpoint.host.isNullOrBlank() || endpoint.userInfo != null ||
            endpoint.query != null || endpoint.fragment != null ||
            relayUrl.length > MAX_URL_LENGTH ||
            deviceToken.isBlank() || deviceToken.length > MAX_TOKEN_LENGTH ||
            deviceToken.any { it.isWhitespace() }
        ) {
            listener.onStateChanged(State.DISCONNECTED, "A valid secure relay URL and device token are required.")
            return false
        }

        val client = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .pingInterval(25, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()

        val request = Request.Builder()
            .url(relayUrl)
            .header("Authorization", "Bearer $deviceToken")
            .header("X-Snapshots-Bridge", "debug-v1")
            .build()

        state = State.CONNECTING
        listener.onStateChanged(State.CONNECTING)
        this.client = client
        socket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (socket !== webSocket) {
                    webSocket.close(1000, "Superseded")
                    return
                }
                state = State.CONNECTED
                listener.onStateChanged(State.CONNECTED)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (text.length > MAX_MESSAGE_CHARS) {
                    webSocket.close(1009, "Message too large")
                    return
                }
                val responseText = router.route(text)
                if (!webSocket.send(responseText)) {
                    listener.onStateChanged(state, "Could not send command response.")
                }
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                webSocket.close(1003, "Text messages only")
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(code, reason)
                clearIfCurrent(webSocket)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                clearIfCurrent(webSocket)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                clearIfCurrent(webSocket)
                listener.onStateChanged(State.DISCONNECTED, "Relay connection failed.")
            }
        })
        return true
    }

    @Synchronized
    fun disconnect() {
        val active = socket
        socket = null
        state = State.DISCONNECTED
        active?.close(1000, "Disconnected by user")
        client?.dispatcher?.executorService?.shutdown()
        client?.connectionPool?.evictAll()
        client = null
        listener.onStateChanged(State.DISCONNECTED)
    }

    fun currentState(): State = state

    @Synchronized
    private fun clearIfCurrent(candidate: WebSocket) {
        if (socket === candidate) {
            socket = null
            state = State.DISCONNECTED
            client?.dispatcher?.executorService?.shutdown()
            client?.connectionPool?.evictAll()
            client = null
            listener.onStateChanged(State.DISCONNECTED)
        }
    }

    companion object {
        private const val MAX_URL_LENGTH = 2048
        private const val MAX_TOKEN_LENGTH = 2048
        private const val MAX_MESSAGE_CHARS = 16_384
    }
}
