package way.christo.snapshots.poc

import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets

internal class FixtureServer : AutoCloseable {
    private val server = ServerSocket(0)
    @Volatile private var running = true
    private val worker = Thread {
        while (running) {
            try {
                val socket = server.accept()
                Thread { respond(socket) }.start()
            } catch (_: Exception) {
                if (running) throw RuntimeException("Fixture server accept failed")
            }
        }
    }.apply { isDaemon = true; name = "snapshots-fixture-server"; start() }

    fun url(path: String) = "http://127.0.0.1:${server.localPort}$path"

    private fun respond(socket: Socket) {
        socket.use { client ->
            client.soTimeout = 3_000
            val input = BufferedReader(InputStreamReader(client.getInputStream(), StandardCharsets.UTF_8))
            val request = input.readLine() ?: return
            while (true) {
                val line = input.readLine() ?: break
                if (line.isEmpty()) break
            }
            val path = request.split(" ").getOrNull(1)?.substringBefore("?") ?: "/"
            if (path == "/redirect") {
                val headers = "HTTP/1.1 302 Found\r\nLocation: /second\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                client.getOutputStream().write(headers.toByteArray(StandardCharsets.UTF_8))
                return
            }
            if (path == "/missing") {
                send(client.getOutputStream(), "404 Not Found", "text/plain", "FIXTURE_NOT_FOUND")
                return
            }
            val body = when (path) {
                "/slow" -> {
                    Thread.sleep(3_000)
                    """<!doctype html><html><head><meta name="viewport" content="width=device-width, initial-scale=1"></head><body><h1>SNAPSHOTS_FIXTURE_SLOW</h1></body></html>"""
                }
                "/second" -> """<!doctype html><html><head><meta name="viewport" content="width=device-width, initial-scale=1"></head><body><h1>SNAPSHOTS_FIXTURE_SECOND</h1><p>Second deterministic page.</p></body></html>"""
                "/interactive" -> """<!doctype html><html><head><meta name="viewport" content="width=device-width, initial-scale=1"><style>body{margin:0}#wide{width:1800px;height:160px;background:#eee}</style></head><body><h1>INTERACTIVE_FIXTURE</h1><form onsubmit="event.preventDefault();document.getElementById('form-result').textContent='FORM_OK:'+this.message.value"><input name="message"><button type="submit">Submit fixture</button></form><p id="form-result">FORM_WAITING</p><div id="wide">WIDE_CONTENT_END</div></body></html>"""
                "/responsive" -> """<!doctype html><html><head><meta name="viewport" content="width=device-width, initial-scale=1"><style>body{margin:0;font:20px sans-serif}body:after{content:'MOBILE_LAYOUT';display:block}@media(min-width:1000px){body:after{content:'DESKTOP_LAYOUT'}}</style></head><body><h1>RESPONSIVE_FIXTURE</h1><p>Viewport breakpoint fixture.</p></body></html>"""
                "/long" -> buildString {
                    append("""<!doctype html><html><head><meta name="viewport" content="width=device-width, initial-scale=1"><style>body{font:24px sans-serif;margin:0}section{height:600px;padding:24px;box-sizing:border-box;border-bottom:2px solid #333}</style></head><body><section>LONG_PAGE_TOP</section>""")
                    for (i in 1..5) append("<section>LONG_PAGE_SECTION_$i</section>")
                    append("<section>LONG_PAGE_BOTTOM</section></body></html>")
                }
                "/recording" -> """<!doctype html><html><head><meta name="viewport" content="width=device-width, initial-scale=1"><style>html,body{margin:0;width:100%;height:100%;background:#ff00ff!important}#recording-proof{position:fixed;inset:0;background:#ff00ff;display:flex;align-items:center;justify-content:center;color:#111;font:32px sans-serif}</style></head><body><div id="recording-proof">SNAPSHOTS_RECORDING_PROOF</div></body></html>"""
                "/capture-short" -> """<!doctype html><html><head><meta name="viewport" content="width=device-width, initial-scale=1"><style>html,body{margin:0}main{height:1350px;background:linear-gradient(to bottom,#ff0000 0%,#ff0000 33.33%,#00aa00 33.33%,#00aa00 66.66%,#0000ff 66.66%,#0000ff 100%);font:28px sans-serif}</style></head><body><main>CAPTURE_SHORT_TOP_MIDDLE_BOTTOM</main></body></html>"""
                "/capture-medium" -> """<!doctype html><html><head><meta name="viewport" content="width=device-width, initial-scale=1"><style>html,body{margin:0}main{height:5200px;background:repeating-linear-gradient(to bottom,#f00 0px,#f00 650px,#0a0 650px,#0a0 1300px,#00f 1300px,#00f 1950px);font:28px sans-serif}</style></head><body><main>CAPTURE_MEDIUM_TOP_MIDDLE_BOTTOM</main></body></html>"""
                "/capture-long" -> """<!doctype html><html><head><meta name="viewport" content="width=device-width, initial-scale=1"><style>html,body{margin:0}main{height:18000px;background:repeating-linear-gradient(to bottom,#f00 0px,#f00 600px,#0a0 600px,#0a0 1200px,#00f 1200px,#00f 1800px);font:28px sans-serif}</style></head><body><main>CAPTURE_LONG_TOP_MIDDLE_BOTTOM</main></body></html>"""
                "/capture-quality" -> """<!doctype html><html><head><meta name="viewport" content="width=device-width, initial-scale=1"><style>html,body{margin:0}main{height:1500px;background:linear-gradient(135deg,#f2c14e,#2e86ab);font:30px sans-serif;padding:30px;box-sizing:border-box}img{width:280px;height:180px;display:block}</style></head><body><main>QUALITY_CAPTURE_FIXTURE<img alt="embedded image" src="data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' width='280' height='180'%3E%3Crect width='280' height='180' fill='%23ff00ff'/%3E%3C/svg%3E"></main></body></html>"""
                else -> """<!doctype html><html><head><meta name="viewport" content="width=device-width, initial-scale=1"><title>Snapshots Fixture</title></head><body><h1>SNAPSHOTS_FIXTURE_HOME</h1><a href="/second">Open second fixture page</a><p>Known local test content.</p><button onclick="document.getElementById('result').textContent='INTERACTION_OK'">Test page interaction</button><p id="result">INTERACTION_WAITING</p></body></html>"""
            }
            send(client.getOutputStream(), "200 OK", "text/html; charset=utf-8", body)
        }
    }

    private fun send(output: OutputStream, status: String, type: String, body: String) {
        val bytes = body.toByteArray(StandardCharsets.UTF_8)
        val header = "HTTP/1.1 $status\r\nContent-Type: $type\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\nCache-Control: no-store\r\n\r\n"
        try {
            output.write(header.toByteArray(StandardCharsets.UTF_8))
            output.write(bytes)
            output.flush()
        } catch (_: java.net.SocketException) {
            // WebView is allowed to cancel an in-flight navigation. A client
            // closing the socket during that cancellation is expected fixture
            // behaviour, not a crash in the instrumentation process.
        }
    }

    override fun close() {
        running = false
        try { server.close() } catch (_: Exception) {}
    }
}
