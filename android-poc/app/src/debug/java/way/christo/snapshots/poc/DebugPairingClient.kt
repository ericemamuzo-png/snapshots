package way.christo.snapshots.poc

import android.os.Handler
import android.os.Looper
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONObject
import java.io.IOException
import java.net.URI
import java.util.concurrent.TimeUnit

/**
 * Exchanges a user-entered, one-time pairing code for a short-lived-in-memory
 * device credential. This class never writes the token to disk.
 */
internal class DebugPairingClient {
    data class PairedDevice(
        val deviceId: String,
        val deviceToken: String,
        val websocketUrl: String,
        val expiresAt: Long,
        val relayBaseUrl: String
    )

    fun exchange(
        relayBaseUrl: String,
        pairingCode: String,
        callback: (Result<PairedDevice>) -> Unit
    ): Call? {
        val base = try { URI(relayBaseUrl.trim().trimEnd('/')) } catch (_: Exception) { null }
        if (base == null || base.scheme != "https" || base.host.isNullOrBlank() ||
            base.userInfo != null || base.query != null || base.fragment != null ||
            (base.path.isNotEmpty() && base.path != "/") ||
            !pairingCode.matches(Regex("[0-9]{8}"))
        ) {
            mainHandler.post {
                callback(Result.failure(IllegalArgumentException("Enter a valid HTTPS relay address and eight-digit pairing code.")))
            }
            return null
        }

        val client = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()
        val body = JSONObject().put("code", pairingCode).toString()
            .toRequestBody(JSON_MEDIA_TYPE)
        val request = Request.Builder()
            .url(relayBaseUrl.trim().trimEnd('/') + "/v1/pairings/exchange")
            .post(body)
            .header("Accept", "application/json")
            .build()

        val call = client.newCall(request)
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, error: IOException) {
                client.dispatcher.executorService.shutdown()
                client.connectionPool.evictAll()
                mainHandler.post {
                    callback(Result.failure(IllegalStateException("Could not reach the pairing service.")))
                }
            }

            override fun onResponse(call: Call, response: Response) {
                val result = try {
                    response.use {
                        if ((it.body?.contentLength() ?: -1L) > MAX_RESPONSE_CHARS) {
                            throw IllegalStateException("The pairing response is too large.")
                        }
                        val text = it.body?.string().orEmpty()
                        if (!it.isSuccessful || text.length > MAX_RESPONSE_CHARS) {
                            throw IllegalStateException("Pairing was rejected or the response was invalid.")
                        }
                        val json = JSONObject(text)
                        val deviceId = json.optString("device_id")
                        val token = json.optString("device_token")
                        val socketUrl = json.optString("websocket_url")
                        val expiresAt = json.optLong("expires_at", 0L)
                        val socket = URI(socketUrl)
                        val basePort = if (base.port == -1) 443 else base.port
                        val socketPort = if (socket.port == -1) 443 else socket.port
                        if (!deviceId.matches(Regex("[0-9a-fA-F-]{36}")) ||
                            token.length !in 40..256 || token.any { it.isWhitespace() } ||
                            socket.scheme != "wss" || socket.host != base.host ||
                            socketPort != basePort || socket.userInfo != null ||
                            socket.query != null || socket.fragment != null ||
                            socket.path != "/v1/device/socket/$deviceId" ||
                            expiresAt <= System.currentTimeMillis() ||
                            expiresAt > System.currentTimeMillis() + 13 * 60 * 60 * 1000L
                        ) {
                            throw IllegalStateException("The pairing service returned invalid device details.")
                        }
                        Result.success(PairedDevice(deviceId, token, socketUrl, expiresAt, relayBaseUrl.trim().trimEnd('/')))
                    }
                } catch (error: Exception) {
                    Result.failure(error)
                }
                client.dispatcher.executorService.shutdown()
                client.connectionPool.evictAll()
                mainHandler.post { callback(result) }
            }
        })
        return call
    }

    companion object {
        private const val MAX_RESPONSE_CHARS = 8192
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val mainHandler = Handler(Looper.getMainLooper())
    }
}
