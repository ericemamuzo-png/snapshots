package way.christo.snapshots.poc

import android.os.Environment
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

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

        // Do not force-stop the app under test: Android instrumentation runs
        // against that app process, so force-stopping it also kills the test
        // runner. Return to the launcher, then bring the app to the foreground.
        device.pressHome()
        device.executeShellCommand("am start -W -n ${component!!.flattenToString()}")

        // UIAutomator's package filter can miss the app window on some emulator
        // images even when the launcher activity is running. Verify the visible
        // app content instead, which also proves that the home screen rendered.
        val homeVisible = device.wait(Until.hasObject(By.text("SNAPSHOTS")), 45_000)
        assertTrue(
            "Snapshots home screen should render after launch; foreground package was: ${device.currentPackageName}",
            homeVisible
        )
        return device
    }

    @Test
    fun appLaunchesAndDisplaysItsWindow() {
        val device = launchSnapshots()

        val openBrowser = device.wait(Until.findObject(By.textContains("Open Browser")), 10_000)
        assertNotNull("Home should provide an Open Browser action", openBrowser)
        openBrowser!!.click()

        assertTrue("Browser should show Snap", device.wait(Until.hasObject(By.text("Snap")), 10_000))
        assertTrue("Browser should show Record", device.hasObject(By.text("Record")))
        assertTrue("Browser should show Captures", device.hasObject(By.text("Captures")))
        assertTrue("Browser should provide reload navigation", device.hasObject(By.text("Reload")))

        device.findObject(By.text("Captures")).click()
        assertTrue(
            "Captures should open its gallery screen",
            device.wait(Until.hasObject(By.text("Your captures")), 10_000)
        )
    }

    @Test
    fun browserCanSaveAWebpageOnlyMp4Recording() {
        val device = launchSnapshots()
        val context = InstrumentationRegistry.getInstrumentation().targetContext

        // The address field exists only after the home screen's Open Browser
        // action switches the activity to its browser interface.
        val openBrowser = device.wait(Until.findObject(By.textContains("Open Browser")), 10_000)
        assertNotNull("Home should provide an Open Browser action before recording", openBrowser)
        openBrowser!!.click()

        val addressField = device.wait(
            Until.findObject(By.clazz("android.widget.EditText")),
            10_000
        )
        assertNotNull("Browser address field should appear after opening the browser", addressField)
        addressField!!.setText("https://example.com")
        device.findObject(By.text("Go")).click()
        assertTrue("Test webpage should load and reach Ready state", device.wait(Until.hasObject(By.textContains("Ready")), 60_000))

        val movieFolder = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES)?.resolve("Snapshots")
        val previousFiles = movieFolder?.listFiles()?.map { it.name }?.toSet() ?: emptySet()
        Thread.sleep(1_100)

        device.findObject(By.text("Record")).click()
        assertTrue(
            "Recording quality choices should appear",
            device.wait(Until.hasObject(By.text("HD · 1280 × 720")), 10_000)
        )
        device.findObject(By.text("HD · 1280 × 720")).click()
        assertTrue(
            "The private webpage recording should start",
            device.wait(Until.hasObject(By.textContains("Recording webpage")), 15_000)
        )

        Thread.sleep(2_500)
        device.findObject(By.text("Stop")).click()
        assertTrue(
            "A new MP4 should be saved",
            device.wait(Until.findObject(By.textContains("Saved video")), 10_000) != null
        )
        Thread.sleep(1_000)
        val saved = movieFolder?.listFiles()?.any {
            it.extension.equals("mp4", true) && it.name !in previousFiles && it.length() > 1_024L
        } == true
        assertTrue("The recording output should be a non-empty MP4 file", saved)
    }

    @Test
    fun navigationAndAppearanceSettingsWorkAcrossSections() {
        val device = launchSnapshots()

        fun openDrawer() {
            val menu = device.wait(Until.findObject(By.text("☰")), 10_000)
            assertNotNull("The navigation menu button should be available", menu)
            menu!!.click()
            assertTrue("Navigation drawer should show its destinations",
                device.wait(Until.hasObject(By.text("Settings")), 5_000))
        }

        fun visit(destination: String, expectedHeading: String) {
            openDrawer()
            val item = device.wait(Until.findObject(By.text(destination)), 5_000)
            assertNotNull("Navigation should include $destination", item)
            item!!.click()
            assertTrue("$destination should open and display $expectedHeading",
                device.wait(Until.hasObject(By.text(expectedHeading)), 10_000))
        }

        visit("Browser", "Snap")
        assertNotNull("Browser should expose its address field",
            device.wait(Until.findObject(By.clazz("android.widget.EditText")), 5_000))

        visit("Captures", "Your captures")
        assertTrue("Capture library should show its saved-item count",
            device.hasObject(By.textContains("saved items")))

        // Return to Home using the capture screen's own back action.
        device.findObject(By.text("← Back")).click()
        assertTrue("Back from captures should return to the home screen",
            device.wait(Until.hasObject(By.text("SNAPSHOTS")), 5_000))

        visit("Settings", "Appearance")
        val changeTheme = device.wait(Until.findObject(By.textContains("Change theme")), 5_000)
        assertNotNull("Settings should provide a theme selector", changeTheme)
        changeTheme!!.click()
        val darkOption = device.wait(Until.findObject(By.text("Dark")), 5_000)
        assertNotNull("Theme selector should offer Dark", darkOption)
        darkOption!!.click()
        assertTrue("Dark theme preference should be saved and shown",
            device.wait(Until.hasObject(By.text("Change theme  ·  Dark")), 5_000))

        device.findObject(By.textContains("Change theme")).click()
        val systemOption = device.wait(Until.findObject(By.text("System default")), 5_000)
        assertNotNull("Theme selector should offer System default", systemOption)
        systemOption!!.click()
        assertTrue("System theme preference should be saved and shown",
            device.wait(Until.hasObject(By.text("Change theme  ·  System default")), 5_000))

        // The remaining information destinations must all be reachable and return safely.
        device.findObject(By.text("← Back")).click()
        assertTrue("Settings back action should return home",
            device.wait(Until.hasObject(By.text("SNAPSHOTS")), 5_000))
        visit("FAQ", "FAQ")
        device.findObject(By.text("← Back")).click()
        visit("About", "About")
        device.findObject(By.text("← Back")).click()
        visit("Support", "Support")
        device.findObject(By.text("← Back")).click()
        assertTrue("Back navigation should finish at Home",
            device.wait(Until.hasObject(By.text("SNAPSHOTS")), 5_000))

        // Android back from the browser should return to Home when no webpage history exists.
        visit("Browser", "Snap")
        device.pressBack()
        assertTrue("System back from an empty browser should return Home",
            device.wait(Until.hasObject(By.text("SNAPSHOTS")), 5_000))
    }

}
