package way.christo.snapshots.poc

import org.json.JSONObject

/**
 * Strict command gate for the Snapshots debug test bridge.
 *
 * This class deliberately has no networking, shell, JavaScript-evaluation, or
 * filesystem APIs. A future authenticated transport must pass every command
 * through this router before it reaches the Activity.
 */
internal class DebugCommandRouter(
    private val handler: Handler,
    private val nowMillis: () -> Long = { System.currentTimeMillis() }
) {
    @Synchronized
    fun route(raw: String): String {
        val request = try {
            JSONObject(raw)
        } catch (_: Exception) {
            return failure("", "invalid_json", "Command must be a JSON object.")
        }

        val id = request.optString("id", "")
        if (id.isBlank() || id.length > 80) {
            return failure("", "invalid_id", "A command ID of 1–80 characters is required.")
        }

        val command = request.optString("command", "")
        if (command !in ALLOWED_COMMANDS) {
            return failure(id, "command_not_allowed", "This command is not enabled in the debug bridge.")
        }

        val expiresAt = request.optLong("expires_at", 0L)
        val now = nowMillis()
        if (expiresAt <= now || expiresAt > now + MAX_COMMAND_LIFETIME_MS) {
            return failure(id, "expired", "Command is expired or has an invalid lifetime.")
        }

        if (request.has("args") && !request.isNull("args") && request.optJSONObject("args") == null) {
            return failure(id, "invalid_arguments", "Command arguments must be a JSON object.")
        }

        val args = request.optJSONObject("args") ?: JSONObject()
        val validationError = validateArguments(command, args)
        if (validationError != null) {
            return failure(id, "invalid_arguments", validationError)
        }

        pruneSeenIds(now)
        if (seenCommandIds.containsKey(id)) {
            return failure(id, "replayed_command", "This command ID has already been processed.")
        }
        seenCommandIds[id] = expiresAt
        while (seenCommandIds.size > MAX_TRACKED_COMMAND_IDS) {
            val oldest = seenCommandIds.keys.firstOrNull() ?: break
            seenCommandIds.remove(oldest)
        }

        return try {
            val result = handler.execute(command, args)
            JSONObject()
                .put("id", id)
                .put("ok", true)
                .put("result", result)
                .toString()
        } catch (error: Exception) {
            failure(id, "execution_failed", error.message ?: "Command failed.")
        }
    }

    private fun validateArguments(command: String, args: JSONObject): String? {
        return when (command) {
            "browser.open", "browser.navigate" -> {
                val url = args.optString("url", "")
                val uri = try { android.net.Uri.parse(url) } catch (_: Exception) { null }
                if (url.length > 2048 || uri == null ||
                    (uri.scheme != "https" && uri.scheme != "http") ||
                    uri.host.isNullOrBlank()
                ) "Only valid HTTP or HTTPS website URLs are accepted." else null
            }
            "app.navigate" -> {
                val page = args.optString("page", "")
                if (page !in ALLOWED_APP_PAGES) "Requested app page is not available." else null
            }
            "browser.set_viewport" -> {
                val mode = args.optString("mode", "")
                if (mode !in setOf("Mobile", "Tablet", "Desktop")) "Viewport mode must be Mobile, Tablet, or Desktop." else null
            }
            "browser.tap" -> {
                val x = args.optDouble("x", Double.NaN)
                val y = args.optDouble("y", Double.NaN)
                if (!x.isFinite() || !y.isFinite() || x !in 0.0..1.0 || y !in 0.0..1.0)
                    "Tap coordinates must be normalized values between 0 and 1." else null
            }
            "browser.type_text" -> {
                val value = args.optString("text", "")
                if (value.length > 500) "Text input is limited to 500 characters." else null
            }
            "browser.scroll" -> {
                val amount = args.optInt("dy", 0)
                if (amount !in -2000..2000) "Scroll distance must be between -2000 and 2000." else null
            }
            "video.seek" -> {
                val seconds = args.optDouble("seconds", Double.NaN)
                if (!seconds.isFinite() || seconds !in 0.0..86400.0) "Seek position is outside the allowed range." else null
            }
            "video.set_speed" -> {
                val speed = args.optDouble("speed", Double.NaN)
                if (speed !in setOf(0.5, 0.75, 1.0, 1.25, 1.5, 1.75, 2.0))
                    "Playback speed must be one of the supported values from 0.5× to 2×." else null
            }
            "image.zoom" -> {
                val scale = args.optDouble("scale", Double.NaN)
                if (!scale.isFinite() || scale !in 1.0..5.0) "Image zoom must be between 1× and 5×." else null
            }
            "diagnostics.logs" -> {
                val limit = args.optInt("limit", 100)
                if (limit !in 1..200) "Diagnostic log limit must be between 1 and 200." else null
            }
            else -> null
        }
    }

    private fun pruneSeenIds(now: Long) {
        val expired = seenCommandIds.filterValues { it <= now }.keys
        expired.forEach { seenCommandIds.remove(it) }
    }

    private fun failure(id: String, code: String, message: String): String =
        JSONObject()
            .put("id", id)
            .put("ok", false)
            .put("error", JSONObject().put("code", code).put("message", message))
            .toString()

    private val seenCommandIds = LinkedHashMap<String, Long>()

    internal interface Handler {
        fun execute(command: String, args: JSONObject): JSONObject
    }

    companion object {
        private const val MAX_COMMAND_LIFETIME_MS = 30_000L
        private const val MAX_TRACKED_COMMAND_IDS = 500

        private val ALLOWED_COMMANDS = setOf(
            "device.status", "device.disconnect",
            "diagnostics.logs", "diagnostics.screenshot",
            "app.navigate",
            "browser.open", "browser.navigate", "browser.reload",
            "browser.back", "browser.forward", "browser.set_viewport",
            "browser.get_state", "browser.tap", "browser.scroll",
            "browser.type_text",
            "capture.viewport", "capture.full_page", "capture.list",
            "capture.inspect", "capture.delete_test_item",
            "recording.start", "recording.stop", "recording.status",
            "video.play", "video.pause", "video.seek",
            "video.set_speed", "video.get_state",
            "gallery.open", "gallery.open_item",
            "image.zoom", "image.pan", "image.reset"
        )

        private val ALLOWED_APP_PAGES = setOf(
            "Home", "Browser", "Captures", "Settings",
            "FAQ", "About", "Support"
        )
    }
}
