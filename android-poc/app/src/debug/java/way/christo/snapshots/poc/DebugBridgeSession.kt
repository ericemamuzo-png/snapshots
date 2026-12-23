package way.christo.snapshots.poc

import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Owns the in-memory pairing credential and the debug WebSocket connection.
 * Disconnecting drops the credential; no token is persisted to preferences.
 */
internal class DebugBridgeSession(
    private val router: DebugCommandRouter,
    private val listener: DebugBridgeTransport.Listener
) {
    private val pairingClient = DebugPairingClient()
    private val transport = DebugBridgeTransport(router, listener)
    @Volatile private var pairingCall: Call? = null
    @Volatile private var pairedDevice: DebugPairingClient.PairedDevice? = null

    @Synchronized
    fun pair(
        relayBaseUrl: String,
        pairingCode: String,
        callback: (Result<String>) -> Unit
    ) {
        if (pairedDevice != null || transport.currentState() != DebugBridgeTransport.State.DISCONNECTED) {
            callback(Result.failure(IllegalStateException("Disconnect the current bridge session before pairing another device.")))
            return
        }
        pairingCall?.cancel()
        pairingCall = pairingClient.exchange(relayBaseUrl, pairingCode) { result ->
            result.fold(
                onSuccess = { device ->
                    val connected = transport.connect(device.websocketUrl, device.deviceToken)
                    if (connected) {
                        pairedDevice = device
                        callback(Result.success(device.deviceId))
                    } else {
                        callback(Result.failure(IllegalStateException("The secure relay connection could not be started.")))
                    }
                },
                onFailure = { error -> callback(Result.failure(error)) }
            )
            pairingCall = null
        }
    }

    @Synchronized
    fun disconnect() {
        pairingCall?.cancel()
        pairingCall = null
        transport.disconnect()
        pairedDevice = null
    }

    fun uploadArtifact(file: File): JSONObject {
        val device = pairedDevice ?: throw IllegalStateException("No paired device is available.")
        if (!file.isFile || !file.canRead()) throw IllegalStateException("The captured image is not available.")
        val source = BitmapFactory.decodeFile(file.absolutePath)
            ?: throw IllegalStateException("The captured image could not be decoded.")
        val preview = try {
            val maxWidth = 1280
            val bitmap = if (source.width > maxWidth) {
                val height = (source.height * (maxWidth.toFloat() / source.width)).toInt().coerceAtLeast(1)
                Bitmap.createScaledBitmap(source, maxWidth, height, true)
            } else source
            ByteArrayOutputStream().use { output ->
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 82, output)) {
                    throw IllegalStateException("The image preview could not be compressed.")
                }
                if (bitmap !== source) bitmap.recycle()
                output.toByteArray()
            }
        } finally {
            source.recycle()
        }
        if (preview.isEmpty() || preview.size > MAX_ARTIFACT_BYTES) {
            throw IllegalStateException("The image preview exceeds the upload limit.")
        }
        val client = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()
        val request = Request.Builder()
            .url("${device.relayBaseUrl}/v1/device/artifacts/${device.deviceId}")
            .header("Authorization", "Bearer ${device.deviceToken}")
            .header("Content-Type", "image/jpeg")
            .post(preview.toRequestBody("image/jpeg".toMediaType()))
            .build()
        return try {
            client.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful || body.length > 8192) {
                    throw IllegalStateException("The screenshot preview could not be transferred.")
                }
                JSONObject(body)
            }
        } finally {
            client.dispatcher.executorService.shutdown()
            client.connectionPool.evictAll()
        }
    }

    fun currentState(): DebugBridgeTransport.State = transport.currentState()

    fun pairedDeviceId(): String? = pairedDevice?.deviceId

    companion object {
        private const val MAX_ARTIFACT_BYTES = 4 * 1024 * 1024
    }
}
