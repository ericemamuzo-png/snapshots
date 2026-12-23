package way.christo.snapshots.poc

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class DebugCommandRouterTest {
    private class RecordingHandler : DebugCommandRouter.Handler {
        var calls = 0
        override fun execute(command: String, args: JSONObject): JSONObject {
            calls++
            return JSONObject().put("accepted", command)
        }
    }

    private fun request(
        command: String,
        args: JSONObject = JSONObject(),
        expiresAt: Long = 20_000L,
        id: String = "test-1"
    ) = JSONObject()
        .put("id", id)
        .put("command", command)
        .put("expires_at", expiresAt)
        .put("args", args)
        .toString()

    @Test fun validStatusCommandReachesHandler() {
        val handler = RecordingHandler()
        val router = DebugCommandRouter(handler) { 10_000L }

        val result = JSONObject(router.route(request("device.status")))

        assertTrue(result.getBoolean("ok"))
        assertEquals("test-1", result.getString("id"))
        assertEquals(1, handler.calls)
    }

    @Test fun unknownCommandIsRejectedBeforeExecution() {
        val handler = RecordingHandler()
        val router = DebugCommandRouter(handler) { 10_000L }

        val result = JSONObject(router.route(request("system.shell")))

        assertFalse(result.getBoolean("ok"))
        assertEquals("command_not_allowed", result.getJSONObject("error").getString("code"))
        assertEquals(0, handler.calls)
    }

    @Test fun expiredCommandIsRejected() {
        val handler = RecordingHandler()
        val router = DebugCommandRouter(handler) { 10_000L }

        val result = JSONObject(router.route(request("device.status", expiresAt = 9_999L)))

        assertEquals("expired", result.getJSONObject("error").getString("code"))
        assertEquals(0, handler.calls)
    }

    @Test fun commandLifetimeIsCappedAtThirtySeconds() {
        val handler = RecordingHandler()
        val router = DebugCommandRouter(handler) { 10_000L }

        val result = JSONObject(router.route(request("device.status", expiresAt = 40_001L)))

        assertEquals("expired", result.getJSONObject("error").getString("code"))
        assertEquals(0, handler.calls)
    }

    @Test fun nonHttpUrlIsRejected() {
        val handler = RecordingHandler()
        val router = DebugCommandRouter(handler) { 10_000L }
        val args = JSONObject().put("url", "file:///etc/passwd")

        val result = JSONObject(router.route(request("browser.open", args)))

        assertEquals("invalid_arguments", result.getJSONObject("error").getString("code"))
        assertEquals(0, handler.calls)
    }

    @Test fun invalidViewportIsRejected() {
        val handler = RecordingHandler()
        val router = DebugCommandRouter(handler) { 10_000L }
        val args = JSONObject().put("mode", "Kiosk")

        val result = JSONObject(router.route(request("browser.set_viewport", args)))

        assertEquals("invalid_arguments", result.getJSONObject("error").getString("code"))
        assertEquals(0, handler.calls)
    }

    @Test fun normalizedTapCoordinatesAreRequired() {
        val handler = RecordingHandler()
        val router = DebugCommandRouter(handler) { 10_000L }
        val args = JSONObject().put("x", 1.2).put("y", 0.5)

        val result = JSONObject(router.route(request("browser.tap", args)))

        assertEquals("invalid_arguments", result.getJSONObject("error").getString("code"))
        assertEquals(0, handler.calls)
    }

    @Test fun repeatedCommandIdIsRejected() {
        val handler = RecordingHandler()
        val router = DebugCommandRouter(handler) { 10_000L }

        val first = JSONObject(router.route(request("device.status", id = "same-id")))
        val second = JSONObject(router.route(request("device.status", id = "same-id")))

        assertTrue(first.getBoolean("ok"))
        assertEquals("replayed_command", second.getJSONObject("error").getString("code"))
        assertEquals(1, handler.calls)
    }

    @Test fun transportRejectsInsecureRelayScheme() {
        val handler = RecordingHandler()
        val router = DebugCommandRouter(handler) { 10_000L }
        val transport = DebugBridgeTransport(router, object : DebugBridgeTransport.Listener {
            override fun onStateChanged(state: DebugBridgeTransport.State, detail: String?) {}
        })

        assertFalse(transport.connect("ws://relay.example/socket", "short-lived-token"))
        assertEquals(DebugBridgeTransport.State.DISCONNECTED, transport.currentState())
    }

    @Test fun transportRejectsRelayUrlWithQueryParameters() {
        val handler = RecordingHandler()
        val router = DebugCommandRouter(handler) { 10_000L }
        val transport = DebugBridgeTransport(router, object : DebugBridgeTransport.Listener {
            override fun onStateChanged(state: DebugBridgeTransport.State, detail: String?) {}
        })

        assertFalse(transport.connect("wss://relay.example/socket?token=secret", "short-lived-token"))
        assertEquals(DebugBridgeTransport.State.DISCONNECTED, transport.currentState())
    }

    @Test fun malformedJsonIsRejected() {
        val handler = RecordingHandler()
        val router = DebugCommandRouter(handler) { 10_000L }

        val result = JSONObject(router.route("{not-json"))

        assertFalse(result.getBoolean("ok"))
        assertEquals(0, handler.calls)
    }
}
