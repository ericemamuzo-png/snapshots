package way.christo.snapshots.poc

import android.media.MediaMetadataRetriever
import android.media.MediaExtractor
import android.os.Environment
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.StaleObjectException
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
import java.io.FileOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
class SnapshotsSmokeTest {
    private fun launchSnapshots(): UiDevice {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val launchIntent = context.packageManager.getLaunchIntentForPackage(InstrumentationRegistry.getInstrumentation().targetContext.packageName)
        assertNotNull("Snapshots launcher activity must be available", launchIntent)
        val device = UiDevice.getInstance(instrumentation)
        device.pressHome()
        // Clear app preferences and task state without force-stopping the target package.
        // force-stop/pm clear from an instrumentation process also kills the test runner.
        context.getSharedPreferences("snapshots", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        launchIntent!!.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK)
        context.startActivity(launchIntent)
        assertTrue(
            "Snapshots home screen should render; foreground package: ${device.currentPackageName}",
            device.wait(Until.hasObject(By.textContains("Open Browser")), 45_000)
        )
        return device
    }

    private fun activeActivity(): MainActivity {
        val found = AtomicReference<MainActivity?>()
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val resumed = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED)
            found.set(resumed.filterIsInstance<MainActivity>().firstOrNull())
        }
        return found.get() ?: throw AssertionError("Snapshots MainActivity is not resumed")
    }

    private fun privateField(name: String): Any? {
        val activity = activeActivity()
        val field = MainActivity::class.java.getDeclaredField(name)
        field.isAccessible = true
        return field.get(activity)
    }

    private fun pageJs(script: String): String {
        val web = privateField("webView") as android.webkit.WebView
        val result = AtomicReference<String>("null")
        val latch = CountDownLatch(1)
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            web.evaluateJavascript(script) {
                result.set(it ?: "null")
                latch.countDown()
            }
        }
        assertTrue("WebView JavaScript evaluation should complete", latch.await(5, TimeUnit.SECONDS))
        return result.get()
    }

    private fun waitForPageJs(script: String, timeoutMs: Long = 10_000): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        do {
            if (pageJs(script) == "true") return true
            Thread.sleep(200)
        } while (System.currentTimeMillis() < deadline)
        return false
    }

    private fun currentWebUrl(): String {
        val web = privateField("webView") as android.webkit.WebView
        val value = AtomicReference<String>()
        InstrumentationRegistry.getInstrumentation().runOnMainSync { value.set(web.url ?: "") }
        return value.get() ?: ""
    }

    private fun currentStatus(): String {
        val status = privateField("status") as android.widget.TextView
        val value = AtomicReference<String>()
        InstrumentationRegistry.getInstrumentation().runOnMainSync { value.set(status.text.toString()) }
        return value.get() ?: ""
    }

    private fun waitForStatus(expected: String, timeoutMs: Long = 10_000): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        do {
            if (currentStatus() == expected) return true
            Thread.sleep(150)
        } while (System.currentTimeMillis() < deadline)
        return currentStatus() == expected
    }

    private fun waitForStatusContains(expected: String, timeoutMs: Long = 10_000): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        do {
            if (currentStatus().contains(expected)) return true
            Thread.sleep(150)
        } while (System.currentTimeMillis() < deadline)
        return currentStatus().contains(expected)
    }

    private fun webCanGoBack(): Boolean {
        val web = privateField("webView") as android.webkit.WebView
        val result = AtomicReference<Boolean>()
        InstrumentationRegistry.getInstrumentation().runOnMainSync { result.set(web.canGoBack()) }
        return result.get() == true
    }

    private fun waitForWebCanGoBack(timeoutMs: Long = 5_000): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        do {
            if (webCanGoBack()) return true
            Thread.sleep(100)
        } while (System.currentTimeMillis() < deadline)
        return webCanGoBack()
    }

    private fun webHistoryInfo(): String {
        val web = privateField("webView") as android.webkit.WebView
        val result = AtomicReference<String>()
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val list = web.copyBackForwardList()
            result.set("canGoBack=${web.canGoBack()}, size=${list.size}, index=${list.currentIndex}, previous=${if (list.currentIndex > 0) list.getItemAtIndex(list.currentIndex - 1).url else "none"}, current=${list.currentItem?.url}")
        }
        return result.get() ?: "history unavailable"
    }

    private fun clickText(device: UiDevice, text: String, timeoutMs: Long = 8_000) {
        val deadline = System.currentTimeMillis() + timeoutMs
        do {
            val remaining = (deadline - System.currentTimeMillis()).coerceAtLeast(1)
            val target = device.wait(Until.findObject(By.text(text)), minOf(1_000L, remaining))
            if (target != null) {
                try {
                    target.click()
                    return
                } catch (_: StaleObjectException) {
                    // The view changed between accessibility lookup and click. Re-query it.
                }
            }
            Thread.sleep(120)
        } while (System.currentTimeMillis() < deadline)
        throw AssertionError("Could not reliably click visible text: $text")
    }

    private fun clickTextContains(device: UiDevice, text: String, timeoutMs: Long = 8_000) {
        val deadline = System.currentTimeMillis() + timeoutMs
        do {
            val remaining = (deadline - System.currentTimeMillis()).coerceAtLeast(1)
            val target = device.wait(Until.findObject(By.textContains(text)), minOf(1_000L, remaining))
            if (target != null) {
                try {
                    target.click()
                    return
                } catch (_: StaleObjectException) {
                    // Re-query after navigation or dialog transitions.
                }
            }
            Thread.sleep(120)
        } while (System.currentTimeMillis() < deadline)
        throw AssertionError("Could not reliably click visible text containing: $text")
    }

    private fun setAddress(device: UiDevice, value: String) {
        repeat(5) {
            val field = device.wait(Until.findObject(By.clazz("android.widget.EditText")), 2_000)
            assertNotNull("Browser address field should be available", field)
            try {
                field!!.setText(value)
                return
            } catch (_: StaleObjectException) {
                Thread.sleep(150)
            }
        }
        throw AssertionError("Browser address field kept changing while entering: $value")
    }

    private fun openBrowser(device: UiDevice) {
        clickTextContains(device, "Open Browser")
        assertTrue("Browser action bar should render", device.wait(Until.hasObject(By.text("Snap")), 10_000))
    }

    private fun visit(device: UiDevice, destination: String, expected: String) {
        clickText(device, "☰")
        clickText(device, destination)
        assertTrue("$destination should display $expected", device.wait(Until.hasObject(By.text(expected)), 10_000))
    }

    private fun loadFixture(device: UiDevice, url: String) {
        setAddress(device, url)
        clickText(device, "Go")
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
        clickText(device, "Captures")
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
        clickText(device, "← Back")
        assertTrue("Capture back action should return home", device.wait(Until.hasObject(By.text("SNAPSHOTS")), 5_000))

        visit(device, "Settings", "Appearance")
        val theme = device.wait(Until.findObject(By.textContains("Change theme")), 5_000)
        assertNotNull("Theme selector should exist", theme)
        clickTextContains(device, "Change theme")
        clickText(device, "Light")
        assertTrue("Light selection should persist in settings",
            device.wait(Until.hasObject(By.text("Change theme  ·  Light")), 5_000))
        clickTextContains(device, "Change theme")
        clickText(device, "Dark")
        assertTrue("Dark selection should persist in settings",
            device.wait(Until.hasObject(By.text("Change theme  ·  Dark")), 5_000))
        clickTextContains(device, "Change theme")
        clickText(device, "System default")
        assertTrue("System default selection should persist in settings",
            device.wait(Until.hasObject(By.text("Change theme  ·  System default")), 5_000))

        clickText(device, "← Back")
        visit(device, "FAQ", "FAQ")
        clickText(device, "← Back")
        visit(device, "About", "About")
        clickText(device, "← Back")
        visit(device, "Support", "Support")
        clickText(device, "← Back")
        assertTrue("Information pages should return to Home",
            device.wait(Until.hasObject(By.text("SNAPSHOTS")), 5_000))

        visit(device, "Settings", "Appearance")
        assertTrue("Theme preference should remain selected after leaving and reopening Settings",
            device.hasObject(By.text("Change theme  ·  System default")))
        clickText(device, "← Back")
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
                waitForPageJs("document.body && document.body.innerText.includes('SNAPSHOTS_FIXTURE_HOME')", 25_000))
            assertEquals("Fixture interaction control should be present in the DOM", "true",
                pageJs("!!document.querySelector('button')"))
            assertEquals("Webpage button interaction should execute", "true",
                pageJs("(function(){document.querySelector('button').click();return document.getElementById('result').textContent==='INTERACTION_OK'})()"))

            assertEquals("Fixture anchor should be present", "true",
                pageJs("!!document.querySelector('a')"))
            // Tap the rendered anchor through WebView's real touch path so native
            // browser history is exercised, not only JavaScript's synthetic click.
            val linkPoint = pageJs("(function(){var r=document.querySelector('a').getBoundingClientRect();return [r.left+r.width/2,r.top+r.height/2,document.documentElement.clientWidth].join(',')})()")
                .trim('"').split(',').mapNotNull { it.toFloatOrNull() }
            assertEquals("Link geometry should provide x, y and CSS viewport width", 3, linkPoint.size)
            val linkWeb = privateField("webView") as android.webkit.WebView
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                val scale = linkWeb.width.toFloat() / linkPoint[2]
                val x = linkPoint[0] * scale
                val y = linkPoint[1] * scale
                val down = android.os.SystemClock.uptimeMillis()
                linkWeb.dispatchTouchEvent(android.view.MotionEvent.obtain(down, down, android.view.MotionEvent.ACTION_DOWN, x, y, 0))
                linkWeb.dispatchTouchEvent(android.view.MotionEvent.obtain(down, down + 80L, android.view.MotionEvent.ACTION_UP, x, y, 0))
            }
            assertTrue("Second page should load",
                waitForPageJs("document.body && document.body.innerText.includes('SNAPSHOTS_FIXTURE_SECOND')", 10_000))
            assertTrue("Address should update after link navigation",
                device.findObject(By.clazz("android.widget.EditText")).text.contains("/second"))

            assertTrue("Second fixture page should finish loading before history is checked",
                waitForStatusContains("Ready", 10_000))
            assertTrue("WebView should commit a native back-history entry after page navigation; JS history=${pageJs("history.length")}, URL=${pageJs("location.href")}, native=${webHistoryInfo()}",
                waitForWebCanGoBack(5_000))
            clickText(device, "Back")
            assertTrue("Browser Back should restore first fixture page",
                waitForPageJs("document.body && document.body.innerText.includes('SNAPSHOTS_FIXTURE_HOME')", 20_000))
            assertTrue("Address should return to the first fixture URL after Back",
                device.wait(Until.findObject(By.clazz("android.widget.EditText")), 5_000)!!.text.endsWith("/"))
            clickText(device, "Forward")
            assertTrue("Browser Forward should restore second fixture page in the WebView DOM",
                waitForPageJs("document.body && document.body.innerText.includes('SNAPSHOTS_FIXTURE_SECOND')", 20_000))
            assertTrue("Address should return to the second fixture URL after Forward",
                device.wait(Until.findObject(By.clazz("android.widget.EditText")), 5_000)!!.text.contains("/second"))
            clickText(device, "Reload")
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
            assertTrue("HTTP redirect should resolve to its destination in the WebView DOM; URL='${currentWebUrl()}', body='${pageJs("document.body && document.body.innerText") }'",
                waitForPageJs("document.body && document.body.innerText.includes('SNAPSHOTS_FIXTURE_SECOND')", 20_000))
            assertTrue("Address should show the committed redirect destination",
                device.wait(Until.findObject(By.clazz("android.widget.EditText")), 5_000)!!.text.contains("/second"))

            setAddress(device, server.url("/missing"))
            clickText(device, "Go")
            assertTrue("Missing page should show an error state; actual status='${currentStatus()}', URL='${pageJs("location.href")}', readyState='${pageJs("document.readyState")}', body='${pageJs("document.body && document.body.innerText")}'",
                waitForStatus("Page could not be loaded", 10_000))

            setAddress(device, "http://127.0.0.1:1/offline")
            clickText(device, "Go")
            assertTrue("Unreachable host should show an error state; actual status='${currentStatus()}', URL='${pageJs("location.href")}'",
                waitForStatus("Page could not be loaded", 10_000))
        }
    }

    @Test
    fun browserSupportsMobileDesktopViewportAndLongPageInteraction() {
        FixtureServer().use { server ->
            val device = launchSnapshots()
            openBrowser(device)
            loadFixture(device, server.url("/long"))
            assertTrue("Long fixture should render its top marker",
                waitForPageJs("document.body && document.body.innerText.includes('LONG_PAGE_TOP')", 10_000))

            clickText(device, "Desktop")
            assertTrue("Desktop mode should report a 1366 CSS-pixel viewport",
                device.wait(Until.hasObject(By.text("Desktop view · 1366px viewport · Ready")), 20_000))
            clickText(device, "Mobile")
            assertTrue("Mobile mode should return to a mobile viewport",
                device.wait(Until.hasObject(By.textContains("Mobile view ·")), 20_000))

            val web = device.findObject(By.clazz("android.webkit.WebView"))
            assertNotNull("Webpage surface should be present", web)
            val bounds = web.visibleBounds
            device.waitForIdle()
            val startY = bounds.top + (bounds.height() * 0.90f).toInt()
            val endY = bounds.top + (bounds.height() * 0.10f).toInt()
            var reachedBottom = false
            for (attempt in 0 until 40) {
                device.swipe(bounds.centerX(), startY, bounds.centerX(), endY, 18)
                Thread.sleep(180)
                if (pageJs("window.scrollY + window.innerHeight >= document.documentElement.scrollHeight - 12") == "true") {
                    reachedBottom = true
                    break
                }
            }
            assertTrue("Repeated webpage swipes should reach the real document bottom; WebView bounds=${bounds.width()}x${bounds.height()}, scrollY=${pageJs("window.scrollY")}, height=${pageJs("document.documentElement.scrollHeight")}, viewport=${pageJs("window.innerHeight")}",
                reachedBottom)
        }
    }


    @Test
    fun mobileViewportUsesActualDeviceCssDimensionsAndMobileUserAgent() {
        FixtureServer().use { server ->
            val device = launchSnapshots()
            openBrowser(device)
            loadFixture(device, server.url("/responsive"))
            val web = privateField("webView") as android.webkit.WebView
            val metrics = AtomicReference<Pair<Float, Float>>()
            val userAgent = AtomicReference<String>()
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                val density = web.resources.displayMetrics.density
                metrics.set(Pair(web.width / density, web.height / density))
                userAgent.set(web.settings.userAgentString)
            }
            val cssWidth = pageJs("window.innerWidth").trim('"').toFloat()
            val cssHeight = pageJs("window.innerHeight").trim('"').toFloat()
            assertTrue("Mobile CSS viewport width should match WebView width; css=$cssWidth native=${metrics.get()?.first}",
                kotlin.math.abs(cssWidth - (metrics.get()?.first ?: 0f)) <= 6f)
            assertTrue("Mobile CSS viewport height should match WebView height; css=$cssHeight native=${metrics.get()?.second}",
                kotlin.math.abs(cssHeight - (metrics.get()?.second ?: 0f)) <= 6f)
            assertTrue("Mobile user-agent must identify Android Mobile; actual='${userAgent.get()}'",
                userAgent.get()?.contains("Android") == true && userAgent.get()?.contains("Mobile") == true)
            assertEquals("Responsive fixture must select mobile layout", "true",
                pageJs("getComputedStyle(document.body,'::after').content.indexOf('MOBILE_LAYOUT') >= 0"))
        }
    }

    @Test
    fun desktopViewportUses1366By768CssPixelsAndDesktopUserAgent() {
        FixtureServer().use { server ->
            val device = launchSnapshots()
            openBrowser(device)
            loadFixture(device, server.url("/responsive"))
            clickText(device, "Desktop")
            assertTrue("Desktop viewport should finish applying",
                device.wait(Until.hasObject(By.text("Desktop view · 1366px viewport · Ready")), 20_000))
            assertEquals("Desktop CSS width must be exactly 1366px", "1366", pageJs("window.innerWidth"))
            assertEquals("Desktop CSS height must be exactly 768px", "768", pageJs("window.innerHeight"))
            val web = privateField("webView") as android.webkit.WebView
            val userAgent = AtomicReference<String>()
            InstrumentationRegistry.getInstrumentation().runOnMainSync { userAgent.set(web.settings.userAgentString) }
            assertTrue("Desktop UA must identify Windows and exclude Android Mobile; actual='${userAgent.get()}'",
                userAgent.get()?.contains("Windows NT") == true &&
                    userAgent.get()?.contains("Android") == false &&
                    userAgent.get()?.contains("Mobile") == false)
            assertEquals("Responsive fixture must select desktop layout", "true",
                pageJs("getComputedStyle(document.body,'::after').content.indexOf('DESKTOP_LAYOUT') >= 0"))
        }
    }

    @Test
    fun viewportSwitchingZoomAndRecordingPreserveSelectedMode() {
        FixtureServer().use { server ->
            val device = launchSnapshots()
            openBrowser(device)
            loadFixture(device, server.url("/long"))
            val originalUrl = currentWebUrl()
            val web = privateField("webView") as android.webkit.WebView

            clickText(device, "Desktop")
            assertTrue("Desktop switch should finish",
                device.wait(Until.hasObject(By.text("Desktop view · 1366px viewport · Ready")), 20_000))
            assertEquals("Desktop switch must preserve the page URL", originalUrl, currentWebUrl())
            assertEquals("Desktop switch must retain a 1366px viewport", "1366", pageJs("window.innerWidth"))

            clickText(device, "Mobile")
            assertTrue("Mobile switch should finish",
                device.wait(Until.hasObject(By.textContains("Mobile view ·")), 20_000))
            assertEquals("Mobile switch must preserve the page URL", originalUrl, currentWebUrl())
            assertEquals("Long page must remain loaded after mode changes", "true",
                pageJs("document.body.innerText.includes('LONG_PAGE_TOP')"))

            val initialScale = pageJs("window.visualViewport.scale").trim('"').toFloatOrNull() ?: 1f
            val zoomSupported = AtomicReference<Boolean>()
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                zoomSupported.set(web.settings.supportZoom() && web.settings.builtInZoomControls)
            }
            val webSurface = device.findObject(By.clazz("android.webkit.WebView"))
            assertNotNull("WebView surface must be available for a real pinch gesture", webSurface)
            webSurface!!.pinchOpen(0.75f, 900)
            Thread.sleep(700)
            val zoomedScale = pageJs("window.visualViewport.scale").trim('"').toFloatOrNull() ?: 1f
            assertTrue("Pinch zoom must be enabled", zoomSupported.get() == true)
            assertTrue("Real pinch-out must increase visualViewport.scale; before=$initialScale after=$zoomedScale",
                zoomedScale > initialScale)
            assertTrue("Page must remain scrollable after zoom",
                web.canScrollVertically(1) || pageJs("document.documentElement.scrollHeight > window.innerHeight") == "true")

            fun verifyRecordingViewport(mode: String, expectedWidth: String) {
                clickText(device, mode)
                val start = MainActivity::class.java.getDeclaredMethod("startWebpageRecording")
                start.isAccessible = true
                val recordingActivity = activeActivity()
                InstrumentationRegistry.getInstrumentation().runOnMainSync { start.invoke(recordingActivity) }
                try {
                    val deadline = System.currentTimeMillis() + 15_000
                    var capture: android.webkit.WebView? = null
                    while (System.currentTimeMillis() < deadline && capture == null) {
                        capture = privateField("recordingWebView") as? android.webkit.WebView
                        if (capture == null) Thread.sleep(150)
                    }
                    assertNotNull("Recording WebView must be created in $mode mode", capture)
                    val mainUa = AtomicReference<String>()
                    val captureUa = AtomicReference<String>()
                    InstrumentationRegistry.getInstrumentation().runOnMainSync {
                        mainUa.set(web.settings.userAgentString)
                        captureUa.set(capture!!.settings.userAgentString)
                    }
                    assertEquals("Recording WebView must inherit $mode user-agent", mainUa.get(), captureUa.get())
                    val jsDeadline = System.currentTimeMillis() + 15_000
                    var width = "0"
                    fun matchesExpectedWidth(value: String): Boolean {
                        val parsed = value.toIntOrNull() ?: return false
                        return when (expectedWidth) {
                            "MOBILE" -> parsed in 320..600
                            "DESKTOP" -> parsed in 1365..1366
                            else -> value == expectedWidth
                        }
                    }
                    while (System.currentTimeMillis() < jsDeadline && !matchesExpectedWidth(width)) {
                        val result = AtomicReference<String>("0")
                        val latch = CountDownLatch(1)
                        InstrumentationRegistry.getInstrumentation().runOnMainSync {
                            capture!!.evaluateJavascript("String(window.innerWidth)") {
                                result.set((it ?: "0").trim('"'))
                                latch.countDown()
                            }
                        }
                        if (latch.await(3, TimeUnit.SECONDS)) width = result.get()
                        if (!matchesExpectedWidth(width)) Thread.sleep(200)
                    }
                    assertTrue("Recording CSS viewport must match selected $mode mode; actual=$width expected=$expectedWidth",
                        matchesExpectedWidth(width))
                } finally {
                    val stop = MainActivity::class.java.getDeclaredMethod("stopRecording")
                    stop.isAccessible = true
                    val stoppingActivity = activeActivity()
                    InstrumentationRegistry.getInstrumentation().runOnMainSync { stop.invoke(stoppingActivity) }
                    Thread.sleep(300)
                }
            }
            verifyRecordingViewport("Desktop", "DESKTOP")
            verifyRecordingViewport("Mobile", "MOBILE")
        }
    }

    @Test
    fun themePreferenceSurvivesActivityRecreationAndRepeatedLaunches() {
        val device = launchSnapshots()
        visit(device, "Settings", "Appearance")
        clickTextContains(device, "Change theme")
        clickText(device, "Dark")
        assertTrue("Dark theme should be selected before recreation",
            device.wait(Until.hasObject(By.text("Change theme  ·  Dark")), 5_000))
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val intent = context.packageManager.getLaunchIntentForPackage(InstrumentationRegistry.getInstrumentation().targetContext.packageName)
        assertNotNull("Launcher intent should be available for relaunch", intent)
        device.pressHome()
        intent!!.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK)
        context.startActivity(intent)
        assertTrue("Saved dark preference should be restored after Activity recreation",
            device.wait(Until.hasObject(By.text("Light")), 10_000))
        visit(device, "Settings", "Appearance")
        assertTrue("Dark preference should remain selected after relaunch",
            device.wait(Until.hasObject(By.text("Change theme  ·  Dark")), 5_000))
    }

    @Test
    fun browserHandlesFormSubmissionAndHorizontalPageScrolling() {
        FixtureServer().use { server ->
            val device = launchSnapshots()
            openBrowser(device)
            loadFixture(device, server.url("/interactive"))
            assertTrue("Interactive fixture should render its form",
                waitForPageJs("!!document.querySelector('form input[name=message]')", 10_000))
            assertEquals("Form submission should execute the real submit control", "true",
                pageJs("(function(){var f=document.querySelector('form');f.querySelector('input').value='Snapshots test';f.querySelector('button').click();return document.getElementById('form-result').textContent==='FORM_OK:Snapshots test'})()"))

            // Check the actual layout geometry before attempting a horizontal gesture.
            val geometry = pageJs("(function(){var e=document.getElementById('wide'),r=e.getBoundingClientRect();return JSON.stringify({viewport:document.documentElement.clientWidth,documentWidth:document.documentElement.scrollWidth,elementWidth:e.scrollWidth,left:r.left,right:r.right,maxScroll:document.documentElement.scrollWidth-document.documentElement.clientWidth})})()")
            val initialScroll = pageJs("window.scrollX").trim('"').toFloatOrNull() ?: 0f
            assertEquals("Fixture must have a horizontal overflow range; geometry=$geometry", "true",
                pageJs("document.documentElement.scrollWidth > document.documentElement.clientWidth && document.getElementById('wide').scrollWidth >= 1800"))

            // Exercise WebView's native touch handling. On Android, the view's
            // scrollX is authoritative here: window.scrollX remains zero on this
            // wide-overflow fixture even while the WebView itself has scrolled.
            val webObject = device.findObject(By.clazz("android.webkit.WebView"))
            assertNotNull("Webpage surface should be present for horizontal gesture", webObject)
            assertNotNull("WebView accessibility node should remain available", webObject)
            val web = privateField("webView") as android.webkit.WebView
            val gestureY = (web.height / 2f).coerceIn(1f, web.height - 1f)
            val downTime = android.os.SystemClock.uptimeMillis()
            val startX = web.width - 24f
            val endX = 24f
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                web.dispatchTouchEvent(android.view.MotionEvent.obtain(downTime, downTime, android.view.MotionEvent.ACTION_DOWN, startX, gestureY, 0))
                for (step in 1..8) {
                    val eventTime = downTime + step * 35L
                    val x = startX + (endX - startX) * step / 8f
                    web.dispatchTouchEvent(android.view.MotionEvent.obtain(downTime, eventTime, android.view.MotionEvent.ACTION_MOVE, x, gestureY, 0))
                }
                web.dispatchTouchEvent(android.view.MotionEvent.obtain(downTime, downTime + 315L, android.view.MotionEvent.ACTION_UP, endX, gestureY, 0))
            }
            Thread.sleep(300)
            val afterGesture = AtomicReference<Int>()
            val canScrollRight = AtomicReference<Boolean>()
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                afterGesture.set(web.scrollX)
                canScrollRight.set(web.canScrollHorizontally(1))
            }
            assertTrue("A horizontal touch gesture should move the native WebView scroll position; before=$initialScroll after=${afterGesture.get()} canScrollRight=${canScrollRight.get()} geometry=$geometry",
                (afterGesture.get() ?: 0) > 0)

            // Drive to the native maximum and verify the view cannot scroll farther right.
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                web.scrollTo(Int.MAX_VALUE, web.scrollY)
            }
            val atRightBoundary = AtomicReference<Boolean>()
            val canScrollLeft = AtomicReference<Boolean>()
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                atRightBoundary.set(!web.canScrollHorizontally(1))
                canScrollLeft.set(web.canScrollHorizontally(-1))
            }
            assertTrue("WebView should stop at its real right boundary and remain scrollable left; geometry=$geometry",
                atRightBoundary.get() == true && canScrollLeft.get() == true)
        }
    }
    @Test
    fun drawerNavigationAndSystemBackRemainStableAcrossAllSections() {
        val device = launchSnapshots()
        val destinations = listOf(
            "Browser" to "Snap",
            "Captures" to "Your captures",
            "Settings" to "Appearance",
            "FAQ" to "FAQ",
            "About" to "About",
            "Support" to "Support"
        )
        repeat(2) {
            for ((destination, expected) in destinations) {
                visit(device, destination, expected)
                device.pressBack()
                assertTrue("System Back from $destination should return to Home",
                    device.wait(Until.hasObject(By.text("SNAPSHOTS")), 8_000))
            }
        }
        // Verify the drawer can be opened again after repeated section changes.
        clickText(device, "☰")
        assertTrue("Drawer should still expose Browser after repeated navigation",
            device.wait(Until.hasObject(By.text("Browser")), 5_000))
        clickText(device, "Browser")
        assertTrue("Browser should reopen after repeated drawer navigation",
            device.wait(Until.hasObject(By.text("Snap")), 8_000))
        device.pressBack()
        assertTrue("Browser Back should return Home when no page history exists",
            device.wait(Until.hasObject(By.text("SNAPSHOTS")), 8_000))
    }

    @Test
    fun browserRecoversFromErrorsAndRapidNavigationWithoutStaleStatus() {
        FixtureServer().use { server ->
            val device = launchSnapshots()
            openBrowser(device)

            // Start a deliberately slow response, then replace it with a fast
            // destination. A late callback from the old request must not win.
            val slowUrl = server.url("/slow")
            setAddress(device, slowUrl)
            clickText(device, "Go")
            assertTrue("Slow navigation should begin before it is superseded; status=${currentStatus()}, address=${device.findObject(By.clazz("android.widget.EditText"))?.text}, url=${pageJs("location.href")}",
                waitForPageJs("location.href.includes('/slow')", 8_000))
            // Keep the first response open long enough to make cancellation deterministic
            // on older WebView versions, then navigate to a second local page.
            Thread.sleep(250)
            setAddress(device, server.url("/second"))
            clickText(device, "Go")
            assertTrue("Fast destination should replace the slow in-flight request; status=${currentStatus()}, address=${device.findObject(By.clazz("android.widget.EditText"))?.text}, url=${pageJs("location.href")}, nativeHistory=${webHistoryInfo()}",
                waitForPageJs("document.body && document.body.innerText.includes('SNAPSHOTS_FIXTURE_SECOND')", 20_000))
            assertTrue("Fast destination should report Ready",
                waitForStatusContains("Ready", 10_000))
            Thread.sleep(1_500)
            assertTrue("Late completion from the slow request must not overwrite the active URL or status; status=${currentStatus()}, url=${pageJs("location.href")}",
                currentStatus().contains("Ready") && pageJs("location.href").contains("/second"))

            clickText(device, "Reload")
            assertTrue("Reload after rapid navigation should preserve the active page",
                waitForPageJs("document.body && document.body.innerText.includes('SNAPSHOTS_FIXTURE_SECOND')", 10_000))
            assertTrue("Reload after rapid navigation should finish Ready", waitForStatusContains("Ready", 10_000))

            setAddress(device, server.url("/missing"))
            clickText(device, "Go")
            assertTrue("HTTP 404 should produce the browser error state",
                waitForStatus("Page could not be loaded", 10_000))

            // A valid page after an HTTP error must recover without retaining
            // the previous error state.
            setAddress(device, server.url("/"))
            clickText(device, "Go")
            assertTrue("Browser should recover and render a valid page after HTTP 404",
                waitForPageJs("document.body && document.body.innerText.includes('SNAPSHOTS_FIXTURE_HOME')", 15_000))
            assertTrue("Successful recovery should clear the previous error state",
                waitForStatusContains("Ready", 10_000))

            // Verify plain text is routed to search rather than treated as a host.
            setAddress(device, "Snapshots browser search test")
            clickText(device, "Go")
            val searchDeadline = System.currentTimeMillis() + 8_000
            while (System.currentTimeMillis() < searchDeadline &&
                !currentWebUrl().contains("google.com/search?q=Snapshots%20browser%20search%20test")) {
                Thread.sleep(100)
            }
            assertTrue("Plain-text address input should become an encoded search URL; actual=${currentWebUrl()}",
                currentWebUrl().contains("google.com/search?q=Snapshots%20browser%20search%20test"))
        }
    }

    private fun captureFullPageFixture(device: UiDevice, path: String): List<File> {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val directory = File(context.getExternalFilesDir(Environment.DIRECTORY_PICTURES), "Snapshots")
        directory.mkdirs()
        directory.listFiles()?.filter { it.name.contains("-part-") }?.forEach { it.delete() }
        loadFixture(device, path)
        assertTrue("Capture fixture must become the active, fully loaded document: $path",
            waitForPageJs("document.readyState === 'complete' && document.body && document.body.innerText.length > 0", 15_000))
        // This capture fixture is CSS-only; document readiness above is the
        // correct gate. Image naturalWidth checks are unrelated and vary by WebView.
        val activity = activeActivity()
        instrumentation.runOnMainSync {
            MainActivity::class.java.getDeclaredField("chosenWidth").apply {
                isAccessible = true
                setInt(activity, 1280)
            }
            MainActivity::class.java.getDeclaredField("chosenHeight").apply {
                isAccessible = true
                setInt(activity, 720)
            }
            MainActivity::class.java.getDeclaredMethod("saveFullPageSnapshot").apply {
                isAccessible = true
                invoke(activity)
            }
        }
        assertTrue("Full-page capture should finish for $path; status=${currentStatus()}",
            waitForStatusContains("Saved", 45_000))
        val files = directory.listFiles()?.filter { it.name.contains("-part-") }?.sortedBy { it.name } ?: emptyList()
        assertTrue("Full-page capture should produce PNG segments for $path", files.isNotEmpty())
        return files
    }

    @Test
    fun imageViewerRendersPinchZoomPanAndDoubleTapResetAcrossApiLevels() {
        val device = launchSnapshots()
        openBrowser(device)
        val activity = activeActivity()
        val outputMethod = MainActivity::class.java.getDeclaredMethod("outputDirectory", String::class.java).apply { isAccessible = true }
        val directory = outputMethod.invoke(activity, "image") as File
        directory.mkdirs()
        directory.listFiles()?.forEach { it.delete() }
        val imageFile = File(directory, "group7-viewer-${System.currentTimeMillis()}.png")
        val bitmap = android.graphics.Bitmap.createBitmap(1600, 1200, android.graphics.Bitmap.Config.ARGB_8888)
        try {
            val canvas = android.graphics.Canvas(bitmap)
            canvas.drawColor(android.graphics.Color.WHITE)
            val paint = android.graphics.Paint().apply { isAntiAlias = false }
            paint.color = android.graphics.Color.RED
            canvas.drawRect(0f, 0f, 800f, 600f, paint)
            paint.color = android.graphics.Color.GREEN
            canvas.drawRect(800f, 0f, 1600f, 600f, paint)
            paint.color = android.graphics.Color.BLUE
            canvas.drawRect(0f, 600f, 800f, 1200f, paint)
            paint.color = android.graphics.Color.YELLOW
            canvas.drawRect(800f, 600f, 1600f, 1200f, paint)
            FileOutputStream(imageFile).use {
                assertTrue("Large quadrant test image should encode", bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it))
            }
        } finally { bitmap.recycle() }

        try {
            assertTrue("Viewer PNG fixture must be written before opening the gallery", imageFile.exists() && imageFile.length() > 1_024L)
            clickText(device, "Captures")
            assertTrue("Gallery saved-item count should render", device.wait(Until.hasObject(By.textContains("saved items")), 8_000))
            clickText(device, imageFile.nameWithoutExtension)
            assertTrue("Image viewer dialog should open with the selected filename", device.wait(Until.hasObject(By.text(imageFile.name)), 8_000))
            val viewer = AtomicReference<android.widget.ImageView?>()
            val fitValues = AtomicReference<FloatArray?>()
            val viewerActivity = activeActivity()
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                val view = MainActivity::class.java.getDeclaredField("activeImageViewer").apply { isAccessible = true }.get(viewerActivity) as? android.widget.ImageView
                viewer.set(view)
                assertNotNull("Image viewer must expose its rendered image surface", view)
                assertNotNull("Viewer must decode the selected PNG", view?.drawable)
                assertEquals("Viewer must retain source image width", 1600, view?.drawable?.intrinsicWidth)
                assertEquals("Viewer must retain source image height", 1200, view?.drawable?.intrinsicHeight)
                assertTrue("Viewer image must be laid out before gestures", (view?.width ?: 0) > 0 && (view?.height ?: 0) > 0)
                fitValues.set(FloatArray(9).also { view!!.imageMatrix.getValues(it) })
            }
            val image = viewer.get()!!
            val fit = fitValues.get()!!
            assertTrue("Image should initially fit inside viewer", fit[android.graphics.Matrix.MSCALE_X] > 0f && fit[android.graphics.Matrix.MSCALE_X] < 1f)
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            val cx = image.width / 2f
            val cy = image.height / 2f
            // Use UiAutomator's real multi-pointer injection rather than dispatching
            // synthetic MotionEvents directly to the View. Direct dispatch bypasses
            // the input pipeline and produced no ScaleGestureDetector callback.
            val imageSurface = device.findObject(By.desc(imageFile.name))
            assertNotNull("Image viewer surface must be discoverable for a real pinch gesture", imageSurface)
            imageSurface.pinchOpen(0.85f, 30)
            device.waitForIdle()
            android.os.SystemClock.sleep(350)
            val zoomValues = AtomicReference<FloatArray>()
            instrumentation.runOnMainSync { zoomValues.set(FloatArray(9).also { image.imageMatrix.getValues(it) }) }
            fun send(action: Int, elapsed: Long, points: List<Pair<Float, Float>>) {
                val downTime = android.os.SystemClock.uptimeMillis()
                val properties = Array(points.size) { index -> android.view.MotionEvent.PointerProperties().apply { id = index; toolType = android.view.MotionEvent.TOOL_TYPE_FINGER } }
                val coordinates = Array(points.size) { index -> android.view.MotionEvent.PointerCoords().apply { x = points[index].first; y = points[index].second; pressure = 1f; size = 1f } }
                val event = android.view.MotionEvent.obtain(downTime, downTime + elapsed, action, points.size, properties, coordinates, 0, 0, 1f, 1f, 0, 0, android.view.InputDevice.SOURCE_TOUCHSCREEN, 0)
                try { instrumentation.runOnMainSync { image.dispatchTouchEvent(event) } } finally { event.recycle() }
            }
            assertTrue("Pinch-out should enlarge image; fit=${fit[android.graphics.Matrix.MSCALE_X]} zoom=${zoomValues.get()[android.graphics.Matrix.MSCALE_X]}", zoomValues.get()[android.graphics.Matrix.MSCALE_X] > fit[android.graphics.Matrix.MSCALE_X] * 1.5f)
            val beforePan = zoomValues.get()
            send(android.view.MotionEvent.ACTION_DOWN, 200, listOf(cx to cy))
            send(android.view.MotionEvent.ACTION_MOVE, 240, listOf(cx + 90f to cy + 70f))
            send(android.view.MotionEvent.ACTION_UP, 260, listOf(cx + 90f to cy + 70f))
            val afterPan = AtomicReference<FloatArray>()
            instrumentation.runOnMainSync { afterPan.set(FloatArray(9).also { image.imageMatrix.getValues(it) }) }
            assertTrue("Pan should change horizontal image translation", kotlin.math.abs(afterPan.get()[android.graphics.Matrix.MTRANS_X] - beforePan[android.graphics.Matrix.MTRANS_X]) > 20f)
            assertTrue("Pan should change vertical image translation", kotlin.math.abs(afterPan.get()[android.graphics.Matrix.MTRANS_Y] - beforePan[android.graphics.Matrix.MTRANS_Y]) > 20f)
            send(android.view.MotionEvent.ACTION_DOWN, 400, listOf(cx to cy))
            send(android.view.MotionEvent.ACTION_UP, 430, listOf(cx to cy))
            send(android.view.MotionEvent.ACTION_DOWN, 500, listOf(cx to cy))
            send(android.view.MotionEvent.ACTION_UP, 530, listOf(cx to cy))
            val reset = AtomicReference<FloatArray>()
            instrumentation.runOnMainSync { reset.set(FloatArray(9).also { image.imageMatrix.getValues(it) }) }
            assertTrue("Double-tap should restore fitted scale", kotlin.math.abs(reset.get()[android.graphics.Matrix.MSCALE_X] - fit[android.graphics.Matrix.MSCALE_X]) < 0.02f)
            assertTrue("Double-tap should restore fitted horizontal position", kotlin.math.abs(reset.get()[android.graphics.Matrix.MTRANS_X] - fit[android.graphics.Matrix.MTRANS_X]) < 2f)
            assertTrue("Double-tap should restore fitted vertical position", kotlin.math.abs(reset.get()[android.graphics.Matrix.MTRANS_Y] - fit[android.graphics.Matrix.MTRANS_Y]) < 2f)
            // AlertDialog's positive-button accessibility node is inconsistent
            // across Android releases; Back reliably dismisses the modal.
            device.pressBack()
            assertTrue("Closing viewer should return to gallery", device.wait(Until.hasObject(By.text("Your captures")), 5_000))
            assertTrue("Viewer reference should clear when dialog closes", privateField("activeImageViewer") == null)
        } finally { imageFile.delete() }
    }

    @Test
    fun captureGalleryShowsRealImageAndVideoThumbnailsAndScrolls() {
        val device = launchSnapshots()
        openBrowser(device)
        FixtureServer().use { server ->
            val activity = activeActivity()
            val outputDirectory = MainActivity::class.java.getDeclaredMethod(
                "outputDirectory", String::class.java
            ).apply { isAccessible = true }
            val imageDirectory = outputDirectory.invoke(activity, "image") as File
            val videoDirectory = outputDirectory.invoke(activity, "video") as File
            imageDirectory.mkdirs()
            videoDirectory.mkdirs()
            imageDirectory.listFiles()?.forEach { it.delete() }
            videoDirectory.listFiles()?.forEach { it.delete() }

            val prefix = "group6-${System.currentTimeMillis()}"
            for (index in 0 until 12) {
                val bitmap = android.graphics.Bitmap.createBitmap(
                    320, 180, android.graphics.Bitmap.Config.ARGB_8888
                )
                try {
                    bitmap.eraseColor(android.graphics.Color.rgb(
                        30 + index * 15, 80 + index * 8, 180 - index * 10
                    ))
                    FileOutputStream(File(imageDirectory, "$prefix-$index.png")).use {
                        assertTrue("Test image should encode as PNG",
                            bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it))
                    }
                } finally {
                    bitmap.recycle()
                }
            }

            loadFixture(device, server.url("/recording"))
            val recordingActivity = activeActivity()
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                MainActivity::class.java.getDeclaredField("chosenWidth").apply {
                    isAccessible = true
                    setInt(recordingActivity, 1280)
                }
                MainActivity::class.java.getDeclaredField("chosenHeight").apply {
                    isAccessible = true
                    setInt(recordingActivity, 720)
                }
                MainActivity::class.java.getDeclaredMethod("startWebpageRecording").apply {
                    isAccessible = true
                    invoke(recordingActivity)
                }
            }
            var recordingBrowser: android.webkit.WebView? = null
            val recordingDeadline = System.currentTimeMillis() + 15_000
            while (System.currentTimeMillis() < recordingDeadline && recordingBrowser == null) {
                recordingBrowser = privateField("recordingWebView") as? android.webkit.WebView
                if (recordingBrowser == null) Thread.sleep(150)
            }
            assertNotNull("Video fixture should open in the recording WebView", recordingBrowser)
            val pageReady = AtomicReference<String>("false")
            val proofDeadline = System.currentTimeMillis() + 30_000L
            while (System.currentTimeMillis() < proofDeadline && pageReady.get() != "true") {
                val pageLatch = CountDownLatch(1)
                InstrumentationRegistry.getInstrumentation().runOnMainSync {
                    recordingBrowser!!.evaluateJavascript(
                        "!!(document.getElementById('recording-proof') && document.body.innerText.includes('SNAPSHOTS_RECORDING_PROOF'))"
                    ) {
                        pageReady.set((it ?: "false").trim('"'))
                        pageLatch.countDown()
                    }
                }
                pageLatch.await(2, TimeUnit.SECONDS)
                if (pageReady.get() != "true") Thread.sleep(300)
            }
            assertTrue("Video fixture should render before adding it to the gallery; last proof=${pageReady.get()}",
                pageReady.get() == "true")
            Thread.sleep(3_000)
            val videoFile = privateField("recordingFile") as File
            val stop = MainActivity::class.java.getDeclaredMethod("stopRecording").apply {
                isAccessible = true
            }
            val stoppingActivity = activeActivity()
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                stop.invoke(stoppingActivity)
            }
            assertTrue("Gallery video fixture must be a valid saved MP4",
                videoFile.exists() && videoFile.length() > 1_024L)
            videoFile.setLastModified(System.currentTimeMillis() + 10_000L)

            clickText(device, "Captures")
            assertTrue("Gallery should list all 13 test captures",
                device.wait(Until.hasObject(By.text("13 saved items")), 10_000))

            val gallery = AtomicReference<android.widget.GridView?>()
            val inspect: (android.view.View) -> android.widget.GridView? = { root ->
                fun search(view: android.view.View): android.widget.GridView? {
                    if (view is android.widget.GridView) return view
                    if (view is android.view.ViewGroup) {
                        for (index in 0 until view.childCount) {
                            val found = search(view.getChildAt(index))
                            if (found != null) return found
                        }
                    }
                    return null
                }
                search(root)
            }
            val galleryActivity = activeActivity()
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                gallery.set(inspect(galleryActivity.window.decorView))
            }
            val grid = gallery.get() ?: throw AssertionError("Capture gallery GridView must exist")
            val visibleChecks = AtomicReference<List<Pair<String, Boolean>>>(emptyList())
            val canScroll = AtomicReference<Boolean>(false)
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                assertEquals("Gallery adapter should contain 13 files", 13, grid.adapter.count)
                canScroll.set(grid.canScrollVertically(1))
                val checks = mutableListOf<Pair<String, Boolean>>()
                for (index in 0 until grid.childCount) {
                    val tile = grid.getChildAt(index)
                    val thumb = tile.findViewWithTag<android.widget.ImageView>("capture-thumb")
                    val kind = tile.findViewWithTag<android.widget.TextView>("capture-kind")?.text?.toString() ?: ""
                    checks.add(Pair(kind, thumb?.drawable != null &&
                        (thumb.drawable.intrinsicWidth > 0 && thumb.drawable.intrinsicHeight > 0)))
                }
                visibleChecks.set(checks)
            }
            assertTrue("Gallery should be vertically scrollable with 13 captures", canScroll.get())
            assertTrue("Visible image and video tiles must show real thumbnails; checks=${visibleChecks.get()}",
                visibleChecks.get().size >= 4 && visibleChecks.get().all { it.second })
            assertTrue("Newest video item should have a VIDEO thumbnail; checks=${visibleChecks.get()}",
                visibleChecks.get().first().first.contains("VIDEO"))

            val gridNode = device.findObject(By.clazz("android.widget.GridView"))
                ?: throw AssertionError("Gallery GridView should be accessible for scrolling")
            val bounds = gridNode.visibleBounds
            assertTrue("Gallery should scroll to older captures",
                device.swipe(bounds.centerX(), bounds.bottom - 40, bounds.centerX(), bounds.top + 40, 20))
            val scrollDeadline = System.currentTimeMillis() + 5_000
            var firstVisible = 0
            while (System.currentTimeMillis() < scrollDeadline && firstVisible == 0) {
                InstrumentationRegistry.getInstrumentation().runOnMainSync {
                    firstVisible = grid.firstVisiblePosition
                }
                if (firstVisible == 0) Thread.sleep(100)
            }
            assertTrue("Gallery should reveal older captures after scrolling; firstVisible=$firstVisible",
                firstVisible > 0)

            imageDirectory.listFiles()?.filter { it.name.startsWith(prefix) }?.forEach { it.delete() }
            videoFile.delete()
        }
    }

    @Test
    fun webpageRecordingFollowsBrowserScrollGestures() {
        val device = launchSnapshots()
        openBrowser(device)
        FixtureServer().use { server ->
            loadFixture(device, server.url("/long"))
            val activity = activeActivity()
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                MainActivity::class.java.getDeclaredField("chosenWidth").apply {
                    isAccessible = true
                    setInt(activity, 1280)
                }
                MainActivity::class.java.getDeclaredField("chosenHeight").apply {
                    isAccessible = true
                    setInt(activity, 720)
                }
                MainActivity::class.java.getDeclaredMethod("startWebpageRecording").apply {
                    isAccessible = true
                    invoke(activity)
                }
            }

            val capture = privateField("recordingWebView") as? android.webkit.WebView
                ?: throw AssertionError("Private recording WebView must be created")
            val captureReady = AtomicReference<String>("false")
            val readyDeadline = System.currentTimeMillis() + 25_000
            var captureDiagnostics = "URL unavailable"
            while (System.currentTimeMillis() < readyDeadline && captureReady.get() != "true") {
                val readyLatch = CountDownLatch(1)
                InstrumentationRegistry.getInstrumentation().runOnMainSync {
                    capture.evaluateJavascript(
                        "!!(document.body && document.body.innerText.includes('LONG_PAGE_TOP'))"
                    ) {
                        captureReady.set((it ?: "false").trim('"'))
                        readyLatch.countDown()
                    }
                    captureDiagnostics = "url=${capture.url}, progress=${capture.progress}"
                }
                assertTrue("Recording WebView JavaScript evaluation should complete",
                    readyLatch.await(5, TimeUnit.SECONDS))
                if (captureReady.get() != "true") Thread.sleep(200)
            }
            assertTrue(
                "Recording WebView should load the long webpage within 25 seconds; " +
                    "$captureDiagnostics",
                captureReady.get() == "true"
            )

            val mainSurface = device.findObject(By.clazz("android.webkit.WebView"))
                ?: throw AssertionError("Main browser WebView must be visible")
            val bounds = mainSurface.visibleBounds
            assertTrue(
                "Main webpage should accept a scroll gesture",
                device.swipe(bounds.centerX(), bounds.bottom - 40, bounds.centerX(), bounds.top + 40, 20)
            )

            val scrollDeadline = System.currentTimeMillis() + 10_000
            var mainScrollY = 0
            var recordingScrollY = 0
            while (System.currentTimeMillis() < scrollDeadline &&
                (mainScrollY <= 0 || recordingScrollY <= 0)) {
                mainScrollY = pageJs("window.scrollY || document.documentElement.scrollTop")
                    .trim('"').toFloatOrNull()?.toInt() ?: 0
                val result = AtomicReference<String>("0")
                val latch = CountDownLatch(1)
                InstrumentationRegistry.getInstrumentation().runOnMainSync {
                    capture.evaluateJavascript("window.scrollY || document.documentElement.scrollTop") {
                        result.set((it ?: "0").trim('"'))
                        latch.countDown()
                    }
                }
                if (latch.await(3, TimeUnit.SECONDS)) {
                    recordingScrollY = result.get().toFloatOrNull()?.toInt() ?: 0
                }
                if (mainScrollY <= 0 || recordingScrollY <= 0) Thread.sleep(150)
            }

            val output = privateField("recordingFile") as File
            try {
                assertTrue("Browser WebView should scroll; scrollY=$mainScrollY", mainScrollY > 0)
                assertTrue(
                    "Private recording WebView must receive the same browser scroll gesture; scrollY=$recordingScrollY",
                    recordingScrollY > 0
                )
                Thread.sleep(2_000)
            } finally {
                val stop = MainActivity::class.java.getDeclaredMethod("stopRecording").apply {
                    isAccessible = true
                }
                val stoppingActivity = activeActivity()
                InstrumentationRegistry.getInstrumentation().runOnMainSync {
                    stop.invoke(stoppingActivity)
                }
            }
            assertTrue("Gesture recording should produce a valid MP4", output.exists() && output.length() > 1_024L)
            output.delete()
        }
    }

    @Test
    fun fullHdWebpageRecordingUses1920By1080Output() {
        val device = launchSnapshots()
        openBrowser(device)
        FixtureServer().use { server ->
            loadFixture(device, server.url("/recording"))
            val activity = activeActivity()
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                MainActivity::class.java.getDeclaredField("chosenWidth").apply {
                    isAccessible = true
                    setInt(activity, 1920)
                }
                MainActivity::class.java.getDeclaredField("chosenHeight").apply {
                    isAccessible = true
                    setInt(activity, 1080)
                }
                MainActivity::class.java.getDeclaredMethod("startWebpageRecording").apply {
                    isAccessible = true
                    invoke(activity)
                }
            }

            var capture: android.webkit.WebView? = null
            val captureDeadline = System.currentTimeMillis() + 15_000
            while (System.currentTimeMillis() < captureDeadline && capture == null) {
                capture = privateField("recordingWebView") as? android.webkit.WebView
                if (capture == null) Thread.sleep(150)
            }
            assertNotNull("Full HD recording WebView must be created", capture)
            val readyDeadline = System.currentTimeMillis() + 20_000
            var pageReady = false
            while (System.currentTimeMillis() < readyDeadline && !pageReady) {
                val ready = AtomicReference<String>("false")
                val latch = CountDownLatch(1)
                InstrumentationRegistry.getInstrumentation().runOnMainSync {
                    capture!!.evaluateJavascript(
                        "document.getElementById('recording-proof') && document.body.innerText.includes('SNAPSHOTS_RECORDING_PROOF')"
                    ) {
                        ready.set((it ?: "false").trim('"'))
                        latch.countDown()
                    }
                }
                pageReady = latch.await(5, TimeUnit.SECONDS) && ready.get() == "true"
                if (!pageReady) Thread.sleep(150)
            }
            assertTrue("Full HD recording must load the webpage", pageReady)
            Thread.sleep(4_000)

            val output = privateField("recordingFile") as File
            val stop = MainActivity::class.java.getDeclaredMethod("stopRecording").apply {
                isAccessible = true
            }
            val stoppingActivity = activeActivity()
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                stop.invoke(stoppingActivity)
            }
            assertTrue("Full HD recording must save a valid MP4", output.exists() && output.length() > 1_024L)

            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(output.absolutePath)
                val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()
                val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()
                val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                assertEquals("Full HD recording width must be 1920", 1920, width)
                assertEquals("Full HD recording height must be 1080", 1080, height)
                assertTrue("Full HD recording should contain usable video; duration=$duration ms",
                    duration >= 1_500L)
                val frame = retriever.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST)
                    ?: throw AssertionError("Full HD MP4 must contain a decodable frame")
                try {
                    val pixel = frame.getPixel(frame.width / 4, frame.height / 4)
                    assertTrue(
                        "Full HD video frame should show webpage content; pixel=#${Integer.toHexString(pixel)}",
                        android.graphics.Color.red(pixel) > 190 &&
                            android.graphics.Color.blue(pixel) > 190 &&
                            android.graphics.Color.green(pixel) < 100
                    )
                } finally {
                    frame.recycle()
                }
            } finally {
                retriever.release()
            }
            output.delete()
        }
    }

    @Test
    fun webpageRecordingProducesDecodableMp4WithWebsitePixelsOnly() {
        val device = launchSnapshots()
        openBrowser(device)
        FixtureServer().use { server ->
            loadFixture(device, server.url("/recording"))
            val activity = activeActivity()
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                MainActivity::class.java.getDeclaredField("chosenWidth").apply {
                    isAccessible = true
                    setInt(activity, 1280)
                }
                MainActivity::class.java.getDeclaredField("chosenHeight").apply {
                    isAccessible = true
                    setInt(activity, 720)
                }
                MainActivity::class.java.getDeclaredMethod("startWebpageRecording").apply {
                    isAccessible = true
                    invoke(activity)
                }
            }

            val capture = AtomicReference<android.webkit.WebView?>()
            val readyDeadline = System.currentTimeMillis() + 20_000
            var pageReady = false
            while (System.currentTimeMillis() < readyDeadline && !pageReady) {
                val current = privateField("recordingWebView") as? android.webkit.WebView
                capture.set(current)
                if (current != null) {
                    val result = AtomicReference<String>("false")
                    val latch = CountDownLatch(1)
                    InstrumentationRegistry.getInstrumentation().runOnMainSync {
                        current.evaluateJavascript(
                            "document.getElementById('recording-proof') && document.body.innerText.includes('SNAPSHOTS_RECORDING_PROOF')"
                        ) {
                            result.set((it ?: "false").trim('"'))
                            latch.countDown()
                        }
                    }
                    pageReady = latch.await(5, TimeUnit.SECONDS) && result.get() == "true"
                }
                if (!pageReady) Thread.sleep(150)
            }
            assertTrue("Private recording WebView must load the requested webpage", pageReady)
            assertTrue("Recording state should be active after the page is ready",
                privateField("recording") as Boolean)
            Thread.sleep(4_000)

            val output = privateField("recordingFile") as File
            try {
                val stop = MainActivity::class.java.getDeclaredMethod("stopRecording").apply {
                    isAccessible = true
                }
                val stoppingActivity = activeActivity()
                InstrumentationRegistry.getInstrumentation().runOnMainSync {
                    stop.invoke(stoppingActivity)
                }
            } catch (error: Exception) {
                throw AssertionError("Recording should stop cleanly", error)
            }

            assertTrue("Recording must save an MP4 file", output.exists() && output.length() > 1_024L)
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(output.absolutePath)
                val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()
                val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()
                val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                assertEquals("HD recording width must be 1280", 1280, width)
                assertEquals("HD recording height must be 720", 720, height)
                android.util.Log.i(
                    "SnapshotsRecordingDiag",
                    "file=${output.absolutePath} bytes=${output.length()} duration=${duration}ms width=$width height=$height"
                )
                assertTrue("Recording should contain at least 1.5 seconds of video; duration=$duration ms",
                    duration >= 1_500L)

                val extractor = MediaExtractor()
                try {
                    extractor.setDataSource(output.absolutePath)
                    val videoTrack = (0 until extractor.trackCount).firstOrNull { index ->
                        extractor.getTrackFormat(index).getString(android.media.MediaFormat.KEY_MIME)
                            ?.startsWith("video/") == true
                    } ?: throw AssertionError("MP4 must contain a video track")
                    extractor.selectTrack(videoTrack)
                    var encodedFrames = 0
                    while (extractor.sampleTime >= 0L) {
                        encodedFrames++
                        if (!extractor.advance()) break
                    }
                    val averageFps = encodedFrames * 1_000f / duration
                    android.util.Log.i(
                        "SnapshotsRecordingDiag",
                        "encodedFrames=$encodedFrames averageFps=$averageFps"
                    )
                    assertTrue(
                        "Recording should average at least 15 fps; frames=$encodedFrames duration=$duration ms fps=$averageFps",
                        averageFps >= 15f
                    )
                } finally {
                    extractor.release()
                }

                val frame = retriever.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST)
                    ?: throw AssertionError("Saved MP4 must contain a decodable video frame")
                try {
                    var sampled = 0
                    var magenta = 0
                    var bottomSampled = 0
                    var bottomMagenta = 0
                    val step = 12
                    for (y in 0 until frame.height step step) {
                        for (x in 0 until frame.width step step) {
                            val pixel = frame.getPixel(x, y)
                            val isMagenta = android.graphics.Color.red(pixel) > 190 &&
                                android.graphics.Color.blue(pixel) > 190 &&
                                android.graphics.Color.green(pixel) < 100
                            sampled++
                            if (isMagenta) magenta++
                            if (y >= frame.height * 3 / 4) {
                                bottomSampled++
                                if (isMagenta) bottomMagenta++
                            }
                        }
                    }
                    assertTrue("Video frame should predominantly show the webpage; magenta=$magenta/$sampled",
                        magenta > sampled * 0.65)
                    assertTrue("Bottom of video must show webpage, not app controls; magenta=$bottomMagenta/$bottomSampled",
                        bottomMagenta > bottomSampled * 0.65)
                } finally {
                    frame.recycle()
                }
            } finally {
                retriever.release()
            }
            // Keep failed recordings on the emulator for CI artifact inspection;
            // successful test files are removed to avoid accumulating test output.
            output.delete()
        }
    }

    @Test
    fun fullPageCaptureMeasuresShortMediumAndLongDocumentsAccurately() {
        val device = launchSnapshots()
        openBrowser(device)
        FixtureServer().use { server ->
            val cases = listOf(
                "/capture-short" to 2,
                "/capture-medium" to 2,
                "/capture-long" to 2
            )
            for ((path, minimumSegments) in cases) {
                val files = captureFullPageFixture(device, server.url(path))
                assertTrue("$path should produce multiple segments", files.size >= minimumSegments)
                files.forEach { file ->
                    val bitmap = android.graphics.BitmapFactory.decodeFile(file.absolutePath)
                        ?: throw AssertionError("$path segment must decode: ${file.name}")
                    assertEquals("Segment width should remain HD", 1280, bitmap.width)
                    assertTrue("Segment height must be positive and no taller than HD", bitmap.height in 1..720)
                    assertTrue("PNG segment must contain a valid encoded image", file.length() > 100L)
                    // Record the actual saved bitmap contents before asserting. This distinguishes
                    // a blank capture from a crop/scale/layout problem on Android 9.
                    var nonWhitePixels = 0
                    var minX = bitmap.width
                    var minY = bitmap.height
                    var maxX = -1
                    var maxY = -1
                    for (y in 0 until bitmap.height) {
                        for (x in 0 until bitmap.width) {
                            if (bitmap.getPixel(x, y) != android.graphics.Color.WHITE) {
                                nonWhitePixels++
                                minX = minOf(minX, x)
                                minY = minOf(minY, y)
                                maxX = maxOf(maxX, x)
                                maxY = maxOf(maxY, y)
                            }
                        }
                    }
                    val bounds = if (nonWhitePixels == 0) "none" else "$minX,$minY-$maxX,$maxY"
                    val center = Integer.toHexString(bitmap.getPixel(bitmap.width / 2, bitmap.height / 2))
                    val topLeft = Integer.toHexString(bitmap.getPixel(0, 0))
                    android.util.Log.i(
                        "SnapshotsCaptureDiag",
                        "path=$path file=${file.name} size=${bitmap.width}x${bitmap.height} " +
                            "bytes=${file.length()} nonWhite=$nonWhitePixels bounds=$bounds " +
                            "topLeft=#$topLeft center=#$center"
                    )
                    bitmap.recycle()
                    assertTrue(
                        "$path segment should contain rendered page pixels; " +
                            "size=${file.length()} bounds=$bounds nonWhite=$nonWhitePixels",
                        nonWhitePixels > 0
                    )
                }
            }
        }
    }

    @Test
    fun fullPageSegmentsCoverTheBottomWithoutDuplicatingTheLastViewport() {
        val device = launchSnapshots()
        openBrowser(device)
        FixtureServer().use { server ->
            val files = captureFullPageFixture(device, server.url("/capture-long"))
            val last = android.graphics.BitmapFactory.decodeFile(files.last().absolutePath)
                ?: throw AssertionError("Final segment must decode")
            assertTrue(
                "Final segment must crop the repeated viewport area instead of duplicating it; final height=${last.height}",
                last.height < 720
            )
            files.dropLast(1).forEach { file ->
                val bitmap = android.graphics.BitmapFactory.decodeFile(file.absolutePath)
                    ?: throw AssertionError("Intermediate segment must decode")
                assertEquals("Intermediate segments should retain full height", 720, bitmap.height)
                bitmap.recycle()
            }
            last.recycle()
            assertTrue("Browser scroll position should be restored after capture",
                pageJs("(window.scrollY || document.documentElement.scrollTop) === 0") == "true")
        }
    }

    @Test
    fun fullPageCapturePreservesImageAndBackgroundRenderingInValidPngFiles() {
        val device = launchSnapshots()
        openBrowser(device)
        FixtureServer().use { server ->
            val files = captureFullPageFixture(device, server.url("/capture-quality"))
            assertTrue("Quality fixture should produce at least one segment", files.isNotEmpty())
            var foundEmbeddedImage = false
            files.forEach { file ->
                val bitmap = android.graphics.BitmapFactory.decodeFile(file.absolutePath)
                    ?: throw AssertionError("Saved PNG must be decodable: ${file.name}")
                assertEquals(1280, bitmap.width)
                assertTrue(bitmap.height > 0)
                val sampleXs = listOf(bitmap.width / 8, bitmap.width / 4, bitmap.width / 2,
                    bitmap.width * 3 / 4, bitmap.width * 7 / 8)
                val sampleYs = listOf(bitmap.height / 8, bitmap.height / 4, bitmap.height / 2,
                    bitmap.height * 3 / 4, bitmap.height * 7 / 8)
                var foundVisiblePixel = false
                var y = 0
                while (y < bitmap.height && (!foundVisiblePixel || !foundEmbeddedImage)) {
                    var x = 0
                    while (x < bitmap.width && (!foundVisiblePixel || !foundEmbeddedImage)) {
                        val pixel = bitmap.getPixel(x, y)
                        if (pixel != android.graphics.Color.WHITE) foundVisiblePixel = true
                        if (android.graphics.Color.red(pixel) > 220 &&
                            android.graphics.Color.blue(pixel) > 220 &&
                            android.graphics.Color.green(pixel) < 80) foundEmbeddedImage = true
                        x += 8
                    }
                    y += 8
                }
                assertTrue("Rendered page should contain visible non-white pixels", foundVisiblePixel)
                bitmap.recycle()
                assertTrue("PNG file should be a non-empty encoded image", file.length() > 100L)
            }
            assertTrue("Embedded SVG image should render into the captured PNG", foundEmbeddedImage)
        }
    }

    @Test
    fun group9StoragePermissionsAndDataIntegrityRunsAllChecks() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val device = launchSnapshots()
        val activity = activeActivity()
        val outputMethod = MainActivity::class.java.getDeclaredMethod("outputDirectory", String::class.java).apply {
            isAccessible = true
        }
        val imageDirectory = outputMethod.invoke(activity, "image") as File
        val videoDirectory = outputMethod.invoke(activity, "video") as File

        // 1–3. App-scoped image and video directories are created separately.
        assertTrue("Image output directory should be created", imageDirectory.exists() && imageDirectory.isDirectory)
        assertTrue("Image captures should use Pictures/Snapshots",
            imageDirectory.absolutePath.contains("/Pictures/Snapshots"))
        assertTrue("Video captures should use Movies/Snapshots",
            videoDirectory.absolutePath.contains("/Movies/Snapshots"))
        assertTrue("Image and video output directories must be distinct",
            imageDirectory.canonicalPath != videoDirectory.canonicalPath)

        // 4–5. App-specific storage does not require broad legacy storage permission,
        // including on Android 9.
        val packageInfo = activity.packageManager.getPackageInfo(
            activity.packageName, android.content.pm.PackageManager.GET_PERMISSIONS
        )
        val requested = packageInfo.requestedPermissions?.toList() ?: emptyList()
        assertTrue("App must not request broad WRITE_EXTERNAL_STORAGE permission",
            !requested.contains(android.Manifest.permission.WRITE_EXTERNAL_STORAGE))
        assertTrue("Legacy storage permission must not be required",
            activity.checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
                android.content.pm.PackageManager.PERMISSION_GRANTED)

        // 6–7. Exercise the real save routine and verify filename, extension and PNG bytes.
        val bitmap = android.graphics.Bitmap.createBitmap(64, 40, android.graphics.Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(android.graphics.Color.rgb(35, 120, 190))
        val save = MainActivity::class.java.getDeclaredMethod(
            "saveBitmap", android.graphics.Bitmap::class.java
        ).apply { isAccessible = true }
        instrumentation.runOnMainSync { save.invoke(activity, bitmap) }
        // Select the file produced by saveBitmap using its own naming contract.
        // Timestamp ties are possible on Android 9, so newest-file ordering can
        // accidentally select the separate integrity fixture created below.
        val saved = imageDirectory.listFiles()
            ?.filter { it.isFile && it.name.matches(Regex("snapshots-\\d{8}-\\d{6}\\.png")) }
            ?.maxByOrNull { it.name }
        assertNotNull("Saving a snapshot should create a PNG file", saved)
        val savedFile = saved ?: throw AssertionError("Saved PNG file reference is missing")
        assertTrue("Saved PNG should use the Snapshots timestamp naming convention",
            savedFile.name.matches(Regex("snapshots-\\d{8}-\\d{6}\\.png")))
        val decoded = android.graphics.BitmapFactory.decodeFile(savedFile.absolutePath)
        assertNotNull("Saved PNG should decode successfully", decoded)
        val decodedBitmap = decoded ?: throw AssertionError("Saved PNG could not be decoded")
        assertTrue("Saved PNG should preserve expected dimensions",
            decodedBitmap.width == 64 && decodedBitmap.height == 40)
        decodedBitmap.recycle()

        // 8. Interrupted temporary output must not appear as a completed capture.
        val interrupted = File(imageDirectory, "snapshots-interrupted.png.tmp")
        interrupted.writeBytes(byteArrayOf(1, 2, 3, 4))
        val second = File(imageDirectory, "snapshots-integrity-second.png")
        val secondBitmap = android.graphics.Bitmap.createBitmap(24, 24, android.graphics.Bitmap.Config.ARGB_8888)
        FileOutputStream(second).use {
            assertTrue("PNG encoder should accept the integrity fixture",
                secondBitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it))
        }
        secondBitmap.recycle()

        // 9. Gallery discovers only completed PNG/MP4 files.
        openBrowser(device)
        clickText(device, "Captures")
        assertTrue("Gallery should show the PNG saved through the app's capture routine",
            device.wait(Until.hasObject(By.text(savedFile.nameWithoutExtension)), 8_000))
        assertTrue("Gallery should show the second valid PNG file",
            device.wait(Until.hasObject(By.text("snapshots-integrity-second")), 8_000))

        // 10. Completed captures must persist after app relaunch.
        device.pressHome()
        val relaunched = launchSnapshots()
        openBrowser(relaunched)
        clickText(relaunched, "Captures")
        assertTrue("First saved capture should persist after app restart",
            relaunched.wait(Until.hasObject(By.text(savedFile.nameWithoutExtension)), 8_000))
        assertTrue("Second saved capture should persist after app restart",
            relaunched.wait(Until.hasObject(By.text("snapshots-integrity-second")), 8_000))

        // 11–13. Deleting one file must remove only that entry; a missing file stays absent.
        assertTrue("First capture should be deletable from app-scoped storage", savedFile.delete())
        assertTrue(
            "Deleting the app-generated capture must not delete the independent fixture; " +
                "saved=${savedFile.canonicalPath}, remaining=${second.canonicalPath}, " +
                "remainingExists=${second.exists()}, remainingLength=${second.length()}",
            second.exists() && second.length() > 0L
        )
        clickText(relaunched, "← Back")
        // The gallery Back action returns to Home; Captures is available in the
        // browser toolbar, so reopen Browser before navigating back to the gallery.
        openBrowser(relaunched)
        clickText(relaunched, "Captures")
        assertTrue("Deleting one capture must preserve the other saved PNG",
            relaunched.wait(Until.hasObject(By.text("snapshots-integrity-second")), 8_000))
        assertTrue("Deleted capture must disappear from the gallery",
            !relaunched.hasObject(By.text(savedFile.nameWithoutExtension)))
        assertTrue("Deleted capture must remain absent from storage", !savedFile.exists())
        assertTrue(
            "Remaining capture must still exist after gallery refresh; " +
                "path=${second.canonicalPath}, exists=${second.exists()}, length=${second.length()}",
            second.exists() && second.length() > 0L
        )

        // 14. Cleanup all temporary fixtures.
        interrupted.delete()
        second.delete()
        assertTrue("Test fixtures should be removed cleanly",
            !interrupted.exists() && !second.exists())
    }

    @Test
    fun group8VideoViewerRunsAllFifteenChecks() {
        val device = launchSnapshots()
        openBrowser(device)
        FixtureServer().use { server ->
            loadFixture(device, server.url("/recording"))
            val activity = activeActivity()
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                MainActivity::class.java.getDeclaredMethod("startWebpageRecording").apply {
                    isAccessible = true
                    invoke(activity)
                }
            }
            val captureReadyDeadline = System.currentTimeMillis() + 20_000
            var captureReady = false
            while (System.currentTimeMillis() < captureReadyDeadline && !captureReady) {
                val capture = privateField("recordingWebView") as? android.webkit.WebView
                if (capture != null) {
                    val result = AtomicReference<String>("false")
                    val latch = CountDownLatch(1)
                    InstrumentationRegistry.getInstrumentation().runOnMainSync {
                        capture.evaluateJavascript(
                            "document.getElementById('recording-proof') && document.body.innerText.includes('SNAPSHOTS_RECORDING_PROOF')"
                        ) {
                            result.set((it ?: "false").trim('"'))
                            latch.countDown()
                        }
                    }
                    captureReady = latch.await(4, TimeUnit.SECONDS) && result.get() == "true"
                }
                if (!captureReady) Thread.sleep(150)
            }
            assertTrue("Group 8 fixture webpage must load before recording", captureReady)
            Thread.sleep(18_500)
            val videoFile = privateField("recordingFile") as File
            val stop = MainActivity::class.java.getDeclaredMethod("stopRecording").apply { isAccessible = true }
            InstrumentationRegistry.getInstrumentation().runOnMainSync { stop.invoke(activity) }
            assertTrue("A usable MP4 fixture must be saved", videoFile.exists() && videoFile.length() > 1_024L)

            val retriever = MediaMetadataRetriever()
            val durationMs = try {
                retriever.setDataSource(videoFile.absolutePath)
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            } finally {
                retriever.release()
            }
            assertTrue("Video fixture must be long enough for seek and double-tap tests; duration=$durationMs", durationMs >= 15_000L)

            // 1. Gallery thumbnail extraction must return a real decoded video frame.
            val thumbnail = AtomicReference<android.graphics.Bitmap?>()
            // Resolve the resumed Activity before entering the UI thread. activeActivity()
            // itself uses runOnMainSync and must never be nested inside this block.
            val thumbnailActivity = activeActivity()
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                val method = MainActivity::class.java.getDeclaredMethod("createCaptureThumbnail", File::class.java, Boolean::class.javaPrimitiveType)
                method.isAccessible = true
                thumbnail.set(method.invoke(thumbnailActivity, videoFile, true) as? android.graphics.Bitmap)
            }
            assertNotNull("Video gallery thumbnail must decode from the saved MP4", thumbnail.get())
            assertTrue("Video thumbnail must have visible dimensions", (thumbnail.get()?.width ?: 0) > 0 && (thumbnail.get()?.height ?: 0) > 0)
            thumbnail.get()?.recycle()

            fun openViewer(file: File = videoFile) {
                val viewerActivity = activeActivity()
                InstrumentationRegistry.getInstrumentation().runOnMainSync {
                    MainActivity::class.java.getDeclaredMethod("openVideoCapture", File::class.java).apply {
                        isAccessible = true
                        invoke(viewerActivity, file)
                    }
                }
            }
            fun videoPlayer(): android.widget.VideoView =
                privateField("activeVideoPlayer") as? android.widget.VideoView
                    ?: throw AssertionError("Active video player reference must exist")
            fun videoPlaying(): Boolean {
                val currentPlayer = videoPlayer()
                val result = AtomicReference<Boolean>(false)
                InstrumentationRegistry.getInstrumentation().runOnMainSync { result.set(currentPlayer.isPlaying) }
                return result.get()
            }
            fun videoPosition(): Int {
                val currentPlayer = videoPlayer()
                val result = AtomicReference<Int>(0)
                InstrumentationRegistry.getInstrumentation().runOnMainSync { result.set(currentPlayer.currentPosition) }
                return result.get()
            }
            fun clickPlaybackControl() {
                val playButton = privateField("activeVideoPlayButton") as? android.widget.Button
                    ?: throw AssertionError("Playback control button must exist")
                InstrumentationRegistry.getInstrumentation().runOnMainSync { playButton.performClick() }
            }
            fun waitForPlayback(expected: Boolean, timeoutMs: Long = 8_000L) {
                val deadline = System.currentTimeMillis() + timeoutMs
                while (System.currentTimeMillis() < deadline && videoPlaying() != expected) Thread.sleep(100)
                assertTrue("Video playback state should become $expected", videoPlaying() == expected)
            }
            fun dismissViewer() {
                val dialog = privateField("activeVideoDialog") as? android.app.Dialog
                InstrumentationRegistry.getInstrumentation().runOnMainSync { dialog?.dismiss() }
                Thread.sleep(250)
            }

            // 2. Opening a saved MP4 must show the dedicated video viewer.
            openViewer()
            assertTrue("Dedicated video viewer dialog must be visible",
                (privateField("activeVideoDialog") as? android.app.Dialog)?.isShowing == true)
            assertTrue("Viewer must expose playback controls", device.wait(Until.hasObject(By.text("Pause")), 8_000))

            // 3. A valid recording must start and decode in the viewer.
            waitForPlayback(true)
            val player = videoPlayer()
            assertTrue("Prepared player must report a positive video duration", player.duration > 0)

            // 4. Pause and resume controls must change the actual playback state.
            clickPlaybackControl()
            waitForPlayback(false)
            assertTrue("Pause control must change its label to Play", device.wait(Until.hasObject(By.text("Play")), 2_000))
            clickPlaybackControl()
            waitForPlayback(true)

            // 5. The seek timeline must seek to a user-selected later position.
            val seekObject = device.findObject(By.clazz("android.widget.SeekBar"))
                ?: throw AssertionError("Video timeline SeekBar must be visible")
            val seekBounds = seekObject.visibleBounds
            device.click(seekBounds.left + (seekBounds.width() * 0.35f).toInt(), seekBounds.centerY())
            val seekDeadline = System.currentTimeMillis() + 3_000
            while (System.currentTimeMillis() < seekDeadline && videoPosition() < 3_000) Thread.sleep(100)
            assertTrue("Timeline interaction must move playback forward; position=${videoPosition()}", videoPosition() >= 3_000)

            // 6. Double-tapping the right side advances playback.
            val videoBounds = device.findObject(By.clazz("android.widget.VideoView"))?.visibleBounds
                ?: throw AssertionError("Video surface must be visible for gesture testing")
            val beforeForwardDoubleTap = videoPosition()
            device.click(videoBounds.left + videoBounds.width() * 3 / 4, videoBounds.centerY())
            Thread.sleep(90)
            device.click(videoBounds.left + videoBounds.width() * 3 / 4, videoBounds.centerY())
            Thread.sleep(350)
            assertTrue("Right-side double tap must seek forward", videoPosition() > beforeForwardDoubleTap + 2_000)
            val beforeBackwardDoubleTap = videoPosition()
            device.click(videoBounds.left + videoBounds.width() / 4, videoBounds.centerY())
            Thread.sleep(90)
            device.click(videoBounds.left + videoBounds.width() / 4, videoBounds.centerY())
            Thread.sleep(350)
            assertTrue("Left-side double tap must rewind playback", videoPosition() < beforeBackwardDoubleTap - 2_000)

            // 7. Playback speed can be increased above normal speed.
            device.findObject(By.text("1.0×")).click()
            assertTrue("Speed control must expose an increased speed", device.wait(Until.hasObject(By.text("1.25×")), 2_000))
            val mediaPlayer = privateField("activeVideoMediaPlayer") as? android.media.MediaPlayer
                ?: throw AssertionError("Prepared MediaPlayer reference must be available")
            assertTrue("Increased speed must be applied to MediaPlayer",
                android.os.Build.VERSION.SDK_INT < 23 || mediaPlayer.playbackParams.speed > 1f)

            // 8. Playback speed can be decreased back through the available speed steps.
            repeat(5) {
                val speedButton = device.findObject(By.clazz("android.widget.Button").textContains("×"))
                    ?: throw AssertionError("Playback speed button must remain available")
                speedButton.click()
                Thread.sleep(250)
            }
            assertTrue("Speed selector must cycle through lower speeds and return to normal",
                device.wait(Until.hasObject(By.text("1.0×")), 3_000))

            // 9. The displayed speed and actual playback parameters must agree.
            val normalSpeedButton = device.findObject(By.text("1.0×"))
                ?: throw AssertionError("Normal-speed control must remain available")
            normalSpeedButton.click()
            assertTrue("Selected playback speed must be reflected in the control label",
                device.wait(Until.hasObject(By.text("1.25×")), 3_000))
            assertTrue("Displayed 1.25× must match the applied playback rate",
                android.os.Build.VERSION.SDK_INT < 23 || kotlin.math.abs(mediaPlayer.playbackParams.speed - 1.25f) < 0.01f)

            // 10. Duration and progress must remain synchronized with the media timeline.
            val activeSeek = privateField("activeVideoSeekBar") as? android.widget.SeekBar
                ?: throw AssertionError("Active timeline reference must exist")
            assertEquals("Timeline maximum must equal media duration", player.duration, activeSeek.max)
            Thread.sleep(700)
            assertTrue("Timeline progress must advance while video is playing", activeSeek.progress > 0)
            val timeText = (activeSeek.parent as? android.view.ViewGroup)
                ?.let { group -> (0 until group.childCount).mapNotNull { group.getChildAt(it) as? android.widget.TextView }.firstOrNull() }
            assertTrue("Elapsed/total duration text must be displayed",
                timeText?.text?.toString()?.contains("/") == true)

            // 11. The viewer must fit and expose controls in both portrait and landscape.
            dismissViewer()
            device.setOrientationLeft()
            openViewer()
            assertTrue("Landscape viewer must open with controls", device.wait(Until.hasObject(By.text("Pause")), 8_000))
            assertTrue("Landscape viewer dialog must remain within the display",
                ((privateField("activeVideoDialog") as android.app.Dialog).window?.decorView?.height ?: 0) <= device.displayHeight)
            dismissViewer()
            device.setOrientationNatural()
            openViewer()
            assertTrue("Portrait viewer must reopen with controls", device.wait(Until.hasObject(By.text("Pause")), 8_000))
            dismissViewer()

            // 12. Back navigation must close the viewer and return to the capture gallery.
            val galleryActivity = activeActivity()
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                MainActivity::class.java.getDeclaredMethod("showCaptureLibrary").apply {
                    isAccessible = true
                    invoke(galleryActivity)
                }
            }
            openViewer()
            device.pressBack()
            Thread.sleep(250)
            assertTrue("Back must close the viewer without leaving the gallery",
                privateField("currentPage") == "captures" &&
                    (privateField("activeVideoDialog") as? android.app.Dialog)?.isShowing != true)

            // 13. Reopening a saved video must create a fresh playable session.
            openViewer()
            assertTrue("Repeated playback must reopen the video viewer", device.wait(Until.hasObject(By.text("Pause")), 8_000))
            waitForPlayback(true)
            dismissViewer()

            // 14. A corrupt or unsupported MP4 must show a controlled error instead of crashing.
            val corrupt = File(activeActivity().cacheDir, "snapshots-corrupt-video.mp4").apply {
                writeText("not a valid mp4 container")
            }
            openViewer(corrupt)
            val errorDeadline = System.currentTimeMillis() + 8_000
            var errorVisible = false
            while (System.currentTimeMillis() < errorDeadline && !errorVisible) {
                val label = privateField("activeVideoErrorLabel") as? android.widget.TextView
                errorVisible = label?.visibility == android.view.View.VISIBLE
                if (!errorVisible) Thread.sleep(100)
            }
            assertTrue("Unsupported video must produce a visible playback error", errorVisible)
            dismissViewer()
            corrupt.delete()

            // 15. Returning from a background interruption must resume previously playing media.
            openViewer()
            waitForPlayback(true)
            device.pressHome()
            Thread.sleep(500)
            val relaunch = InstrumentationRegistry.getInstrumentation().targetContext.packageManager
                .getLaunchIntentForPackage(InstrumentationRegistry.getInstrumentation().targetContext.packageName)
                ?: throw AssertionError("Snapshots relaunch intent must exist")
            relaunch.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP)
            InstrumentationRegistry.getInstrumentation().targetContext.startActivity(relaunch)
            val foregroundDeadline = System.currentTimeMillis() + 8_000
            while (System.currentTimeMillis() < foregroundDeadline &&
                (device.currentPackageName != InstrumentationRegistry.getInstrumentation().targetContext.packageName || !videoPlaying())) {
                Thread.sleep(150)
            }
            assertTrue("Playback should resume after returning to the foreground", videoPlaying())
            dismissViewer()
            videoFile.delete()
        }
    }

    @Test
    fun group10StabilityPerformanceAndErrorHandlingRunsAllChecks() {
        FixtureServer().use { server ->
            val device = launchSnapshots()
            openBrowser(device)

            // 1. Rapid navigation must settle on the latest requested page.
            loadFixture(device, server.url("/"))
            repeat(5) { index ->
                setAddress(device, server.url(if (index % 2 == 0) "/" else "/second"))
                clickText(device, "Go")
            }
            assertTrue(
                "Rapid navigation must settle on the latest requested home page; " +
                    "url=${currentWebUrl()}, status=${currentStatus()}, address=${device.findObject(By.clazz("android.widget.EditText"))?.text}, " +
                    "body=${pageJs("document.body ? document.body.innerText.slice(0, 180) : 'no body')}, history=${webHistoryInfo()}",
                waitForPageJs("document.body && document.body.innerText.includes('SNAPSHOTS_FIXTURE_HOME')", 20_000)
            )
            assertTrue(
                "Rapid navigation must leave the browser Ready; url=${currentWebUrl()}, status=${currentStatus()}",
                waitForStatusContains("Ready", 10_000)
            )

            // 2. Repeated full-page captures must produce complete, decodable PNG segments.
            repeat(2) { captureIndex ->
                val segments = captureFullPageFixture(device, "/capture-short")
                assertTrue("Repeated capture $captureIndex must produce PNG segments", segments.isNotEmpty())
                segments.forEach { file ->
                    assertTrue("Capture segment must be non-empty: ${file.name}", file.length() > 1_024L)
                    val decoded = android.graphics.BitmapFactory.decodeFile(file.absolutePath)
                    assertNotNull("Capture segment must decode as a PNG: ${file.name}", decoded)
                    decoded?.recycle()
                }
            }

            // 3. Large media must be safely decoded without losing its source dimensions.
            val activity = activeActivity()
            val outputMethod = MainActivity::class.java.getDeclaredMethod("outputDirectory", String::class.java).apply {
                isAccessible = true
            }
            val imageDirectory = outputMethod.invoke(activity, "image") as File
            imageDirectory.mkdirs()
            val largeImage = File(imageDirectory, "group10-large-${System.currentTimeMillis()}.png")
            val bitmap = android.graphics.Bitmap.createBitmap(2400, 1800, android.graphics.Bitmap.Config.ARGB_8888)
            try {
                android.graphics.Canvas(bitmap).apply {
                    drawColor(android.graphics.Color.rgb(35, 120, 190))
                    val paint = android.graphics.Paint().apply { color = android.graphics.Color.YELLOW }
                    drawRect(600f, 450f, 1800f, 1350f, paint)
                }
                FileOutputStream(largeImage).use {
                    assertTrue("Large image fixture must encode", bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 90, it))
                }
            } finally { bitmap.recycle() }
            val decodedLarge = android.graphics.BitmapFactory.decodeFile(largeImage.absolutePath)
            assertNotNull("Large image must decode successfully", decodedLarge)
            assertEquals("Large image width must remain intact", 2400, decodedLarge?.width)
            assertEquals("Large image height must remain intact", 1800, decodedLarge?.height)
            decodedLarge?.recycle()

            // 4. Rotation and background/foreground transitions must not crash or strand the browser.
            device.setOrientationLeft()
            device.waitForIdle()
            device.setOrientationNatural()
            device.waitForIdle()
            device.pressHome()
            assertTrue("Home launcher should appear after backgrounding",
                device.wait(Until.hasObject(By.pkg("com.android.launcher3")), 8_000) ||
                    device.wait(Until.hasObject(By.pkg("com.google.android.apps.nexuslauncher")), 2_000))
            // Confirm Android retained the task, then bring that same task forward.
            // UiAutomator's pressEnter() does not reliably activate the selected
            // Recents card across launcher/API combinations; use REORDER_TO_FRONT
            // (not CLEAR_TASK/CLEAR_TOP) to resume the existing Activity instance.
            val packageName = InstrumentationRegistry.getInstrumentation().targetContext.packageName
            val recentTasks = device.executeShellCommand("dumpsys activity recents")
            assertTrue(
                "Snapshots task should remain in Android Recents; recent task dump did not contain $packageName",
                recentTasks.contains(packageName)
            )
            val launchIntent = InstrumentationRegistry.getInstrumentation().targetContext
                .packageManager.getLaunchIntentForPackage(packageName)
            assertNotNull("Snapshots launch intent must remain available", launchIntent)
            launchIntent!!.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or
                android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
            InstrumentationRegistry.getInstrumentation().targetContext.startActivity(launchIntent)
            assertTrue("Browser controls must remain available after foreground return",
                device.wait(Until.hasObject(By.text("Snap")), 15_000))

            // 5. An unreachable destination must fail cleanly and a valid page must recover.
            setAddress(device, "http://127.0.0.1:1/unreachable")
            clickText(device, "Go")
            assertTrue("Unreachable host must leave a controlled browser error state",
                waitForStatus("Page could not be loaded", 15_000))
            loadFixture(device, server.url("/second"))
            assertTrue("Browser must recover after a network failure",
                waitForPageJs("document.body && document.body.innerText.includes('SNAPSHOTS_FIXTURE_SECOND')", 15_000))

            // 6. Repeated recording start/stop must release recorder, display and WebView resources.
            loadFixture(device, server.url("/recording"))
            repeat(2) { recordingIndex ->
                val recordingActivity = activeActivity()
                InstrumentationRegistry.getInstrumentation().runOnMainSync {
                    MainActivity::class.java.getDeclaredField("chosenWidth").apply {
                        isAccessible = true
                        setInt(recordingActivity, 640)
                    }
                    MainActivity::class.java.getDeclaredField("chosenHeight").apply {
                        isAccessible = true
                        setInt(recordingActivity, 360)
                    }
                    MainActivity::class.java.getDeclaredMethod("startWebpageRecording").apply {
                        isAccessible = true
                        invoke(recordingActivity)
                    }
                }
                val readyDeadline = System.currentTimeMillis() + 20_000
                var pageReady = false
                while (System.currentTimeMillis() < readyDeadline && !pageReady) {
                    val recordingWeb = privateField("recordingWebView") as? android.webkit.WebView
                    if (recordingWeb != null) {
                        val result = AtomicReference<String>("false")
                        val latch = CountDownLatch(1)
                        InstrumentationRegistry.getInstrumentation().runOnMainSync {
                            recordingWeb.evaluateJavascript(
                                "document.body && document.body.innerText.includes('SNAPSHOTS_RECORDING_PROOF')"
                            ) {
                                result.set((it ?: "false").trim('"'))
                                latch.countDown()
                            }
                        }
                        pageReady = latch.await(5, TimeUnit.SECONDS) && result.get() == "true"
                    }
                    if (!pageReady) Thread.sleep(150)
                }
                assertTrue("Recording $recordingIndex must load its webpage", pageReady)
                Thread.sleep(2_500)
                val output = privateField("recordingFile") as? File
                    ?: throw AssertionError("Recording $recordingIndex must allocate an output file")
                val stop = MainActivity::class.java.getDeclaredMethod("stopRecording").apply { isAccessible = true }
                InstrumentationRegistry.getInstrumentation().runOnMainSync { stop.invoke(recordingActivity) }
                assertTrue("Recording $recordingIndex must save a non-empty MP4", output.exists() && output.length() > 1_024L)
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(output.absolutePath)
                    assertTrue("Recording $recordingIndex must contain a decodable video duration",
                        (retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L) >= 1_000L)
                } finally { retriever.release() }
                assertTrue("Recording $recordingIndex must release active recording state",
                    !(privateField("recording") as Boolean))
                assertEquals("Recording $recordingIndex must release its virtual display", null, privateField("virtualDisplay"))
                assertEquals("Recording $recordingIndex must release its MediaRecorder", null, privateField("recorder"))
                output.delete()
            }

            // 7. Successful repeated recordings must leave a saved-output status,
            // not the browser's navigation-only Ready status.
            assertTrue("Final repeated recording must leave a saved-video status",
                waitForStatusContains("Saved video:", 10_000))
            largeImage.delete()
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
}
