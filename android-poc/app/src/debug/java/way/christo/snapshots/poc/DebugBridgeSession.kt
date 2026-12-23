package way.christo.snapshots.poc

import okhttp3.Call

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

    fun currentState(): DebugBridgeTransport.State = transport.currentState()

    fun pairedDeviceId(): String? = pairedDevice?.deviceId
}
