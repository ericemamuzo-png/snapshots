package way.christo.snapshots.poc

import android.media.MediaMetadataRetriever
import android.os.Environment
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.io.File

@RunWith(AndroidJUnit4::class)
class SnapshotsSmokeTest {
    private fun launchSnapshots(): UiDevice {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val launchIntent = context.packageManager.getLaunchIntentForPackage(context.packageName)
        assertNotNull("Snapshots launcher activity must be available", launchIntent)
        val component = launchIntent!!.component
        assertNotNull("Snapshots launcher component must be available", component)
        val device = UiDevice.getInstance(instrumentation)
        device.pressHome()
        device.executeShellCommand("am start -W -n ${component!!.flattenToString()}")
        assertTrue(
            "Snapshots home screen should render; foreground package: ${device.currentPackageName}",
            device.wait(Until.hasObject(By.text("SNAPSHOTS")), 45_000)
        )
        return device
    }

    private fun openBrowser(device: UiDevice) {
        val action = device.wait(Until.findObject(By.textContains("Open Browser")), 10_000)
        assertNotNull("Home should provide Open Browser", action)
        action!!.click()
        assertTrue("Browser action bar should render", device.wait(Until.hasObject(By.text("Snap")), 10_000))
    }

    private fun visit(device: UiDevice, destination: String, expected: String) {
        val menu = device.wait(Until.findObject(By.text("☰")), 10_000)
        assertNotNull("Menu button should be available", menu)
        menu!!.click()
        val item = device.wait(Until.findObject(By.text(destination)), 5_000)
        assertNotNull("Drawer should contain $destination", item)
        item!!.click()
        assertTrue("$destination should display $expected", device.wait(Until.hasObject(By.text(expected)), 10_000))
    }

    private fun loadFixture(device: UiDevice, url: String) {
        val field = device.wait(Until.findObject(By.clazz("android.widget.EditText")), 10_000)
        assertNotNull("Browser address field should be available", field)
        field!!.setText(url)
        device.findObject(By.text("Go")).click()
        assertTrue("Fixture should reach Ready state: $url",
            device.wait(Until.hasObject(By.textContains("Ready")), 20_000))
    }

    @Test
    fun appLaunchesAndDisplaysItsWindow() {
        val device = launchSnapshots()
        openBrowser(device)
        assertTrue("Record action should be visible", device.hasObject(By.text("Record")))
        assertTrue("Captures action should be visible", device.hasObject(By.text("Captures")))
        assertTrue("Reload navigation should be visible", device.hasObject(By.text("Reload")))
        device.findObject(By.text("Captures")).click()
        assertTrue("Capture gallery should open",
            device.wait(Until.hasObject(By.text("Your captures")), 10_000))
    }

    @Test
    fun navigationAndAppearanceSettingsWorkAcrossSections() {
        val device = launchSnapshots()
        visit(device, "Browser", "Snap")
        assertNotNull("Browser address field should exist",
            device.wait(Until.findObject(By.clazz("android.widget.EditText")), 5_000))
        visit(device, "Captures", "Your captures")
        assertTrue("Gallery should show saved-item count", device.hasObject(By.textContains("saved items")))
        device.findObject(By.text("← Back")).click()
        assertTrue("Capture back action should return home", device.wait(Until.hasObject(By.text("SNAPSHOTS")), 5_000))

        visit(device, "Settings", "Appearance")
        val theme = device.wait(Until.findObject(By.textContains("Change theme")), 5_000)
        assertNotNull("Theme selector should exist", theme)
        theme!!.click()
        device.wait(Until.findObject(By.text("Light")), 5_000)!!.click()
        assertTrue("Light selection should persist in settings",
            device.wait(Until.hasObject(By.text("Change theme  ·  Light")), 5_000))
        device.findObject(By.textContains("Change theme")).click()
        device.wait(Until.findObject(By.text("Dark")), 5_000)!!.click()
        assertTrue("Dark selection should persist in settings",
            device.wait(Until.hasObject(By.text("Change theme  ·  Dark")), 5_000))
        device.findObject(By.textContains("Change theme")).click()
        device.wait(Until.findObject(By.text("System default")), 5_000)!!.click()
        assertTrue("System default selection should persist in settings",
            device.wait(Until.hasObject(By.text("Change theme  ·  System default")), 5_000))

        device.findObject(By.text("← Back")).click()
        visit(device, "FAQ", "FAQ")
        device.findObject(By.text("← Back")).click()
        visit(device, "About", "About")
        device.findObject(By.text("← Back")).click()
        visit(device, "Support", "Support")
        device.findObject(By.text("← Back")).click()
        assertTrue("Information pages should return to Home",
            device.wait(Until.hasObject(By.text("SNAPSHOTS")), 5_000))

        visit(device, "Settings", "Appearance")
        assertTrue("Theme preference should remain selected after leaving and reopening Settings",
            device.hasObject(By.text("Change theme  ·  System default")))
        device.findObject(By.text("← Back")).click()
        visit(device, "Browser", "Snap")
        device.pressBack()
        assertTrue("System Back from an empty browser should return Home",
            device.wait(Until.hasObject(By.text("SNAPSHOTS")), 5_000))
    }

    @Test
    fun browserLoadsLocalFixtureAndSupportsBackForwardAndReload() {
        FixtureServer().use { server ->
            val device = launchSnapshots()
            openBrowser(device)
            loadFixture(device, server.url("/"))
            assertTrue("Home fixture content should render",
                device.wait(Until.hasObject(By.textContains("SNAPSHOTS_FIXTURE_HOME")), 25_000))

            val secondLink = device.wait(Until.findObject(By.text("Open second fixture page")), 5_000)
            assertNotNull("Fixture link should be accessible", secondLink)
            secondLink!!.click()
            assertTrue("Second page should load",
                device.wait(Until.hasObject(By.textContains("SNAPSHOTS_FIXTURE_SECOND")), 10_000))
            assertTrue("Address should update after link navigation",
                device.findObject(By.clazz("android.widget.EditText")).text.contains("/second"))

            device.findObject(By.text("Back")).click()
            assertTrue("Browser Back should restore first fixture page",
                device.wait(Until.hasObject(By.textContains("SNAPSHOTS_FIXTURE_HOME")), 10_000))
            device.findObject(By.text("Forward")).click()
            assertTrue("Browser Forward should restore second fixture page",
                device.wait(Until.hasObject(By.textContains("SNAPSHOTS_FIXTURE_SECOND")), 10_000))
            device.findObject(By.text("Reload")).click()
            assertTrue("Reload should finish loading the second page",
                device.wait(Until.hasObject(By.textContains("Ready")), 10_000))
        }
    }

    @Test
    fun browserHandlesRedirectsMissingPagesAndUnreachableHosts() {
        FixtureServer().use { server ->
            val device = launchSnapshots()
            openBrowser(device)
            loadFixture(device, server.url("/redirect"))
            assertTrue("HTTP redirect should resolve to its destination",
                device.wait(Until.hasObject(By.textContains("SNAPSHOTS_FIXTURE_SECOND")), 10_000))
            assertTrue("Address should show redirect destination",
                device.findObject(By.clazz("android.widget.EditText")).text.contains("/second"))

            device.findObject(By.clazz("android.widget.EditText")).setText(server.url("/missing"))
            device.findObject(By.text("Go")).click()
            assertTrue("Missing page should show an error state",
                device.wait(Until.hasObject(By.text("Page could not be loaded")), 10_000))

            device.findObject(By.clazz("android.widget.EditText")).setText("http://127.0.0.1:1/offline")
            device.findObject(By.text("Go")).click()
            assertTrue("Unreachable host should show an error state",
                device.wait(Until.hasObject(By.text("Page could not be loaded")), 10_000))
        }
    }

    @Test
    fun browserSupportsMobileDesktopViewportAndLongPageInteraction() {
        FixtureServer().use { server ->
            val device = launchSnapshots()
            openBrowser(device)
            loadFixture(device, server.url("/long"))
            assertTrue("Long fixture should render its top marker",
                device.wait(Until.hasObject(By.textContains("LONG_PAGE_TOP")), 10_000))

            device.findObject(By.text("Desktop")).click()
            assertTrue("Desktop mode should report a 1366 CSS-pixel viewport",
                device.wait(Until.hasObject(By.text("Desktop view · 1366px viewport · Ready")), 20_000))
            device.findObject(By.text("Mobile")).click()
            assertTrue("Mobile mode should return to a mobile viewport",
                device.wait(Until.hasObject(By.textContains("Mobile view ·")), 20_000))

            val web = device.findObject(By.clazz("android.webkit.WebView"))
            assertNotNull("Webpage surface should be present", web)
            val bounds = web.visibleBounds
            repeat(14) { device.swipe(bounds.centerX(), bounds.bottom - 60, bounds.centerX(), bounds.top + 60, 20); Thread.sleep(180) }
            assertTrue("Page should remain responsive after repeated scrolling",
                device.wait(Until.hasObject(By.textContains("LONG_PAGE_BOTTOM")), 10_000))
        }
    }

    private class FixtureServer : AutoCloseable {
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
                    "/second" -> """<!doctype html><html><head><meta name="viewport" content="width=device-width, initial-scale=1"></head><body><h1>SNAPSHOTS_FIXTURE_SECOND</h1><p>Second deterministic page.</p></body></html>"""
                    "/long" -> buildString {
                        append("""<!doctype html><html><head><meta name="viewport" content="width=device-width, initial-scale=1"><style>body{font:24px sans-serif;margin:0}section{height:900px;padding:24px;box-sizing:border-box;border-bottom:2px solid #333}</style></head><body><section>LONG_PAGE_TOP</section>""")
                        for (i in 1..5) append("<section>LONG_PAGE_SECTION_$i</section>")
                        append("<section>LONG_PAGE_BOTTOM</section></body></html>")
                    }
                    else -> """<!doctype html><html><head><meta name="viewport" content="width=device-width, initial-scale=1"><title>Snapshots Fixture</title></head><body><h1>SNAPSHOTS_FIXTURE_HOME</h1><a href="/second">Open second fixture page</a><p>Known local test content.</p><button onclick="document.getElementById('result').textContent='INTERACTION_OK'">Test page interaction</button><p id="result">INTERACTION_WAITING</p></body></html>"""
                }
                send(client.getOutputStream(), "200 OK", "text/html; charset=utf-8", body)
            }
        }

        private fun send(output: OutputStream, status: String, type: String, body: String) {
            val bytes = body.toByteArray(StandardCharsets.UTF_8)
            val header = "HTTP/1.1 $status\r\nContent-Type: $type\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\nCache-Control: no-store\r\n\r\n"
            output.write(header.toByteArray(StandardCharsets.UTF_8))
            output.write(bytes)
            output.flush()
        }

        override fun close() {
            running = false
            try { server.close() } catch (_: Exception) {}
        }
    }
}
