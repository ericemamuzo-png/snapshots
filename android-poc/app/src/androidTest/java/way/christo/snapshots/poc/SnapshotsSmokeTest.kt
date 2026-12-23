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
    @Test
    fun appLaunchesAndDisplaysItsWindow() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val launchIntent = context.packageManager.getLaunchIntentForPackage(context.packageName)
        assertNotNull("Snapshots launcher activity must be available", launchIntent)

        launchIntent!!.addFlags(android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK or android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(launchIntent)

        val device = UiDevice.getInstance(instrumentation)
        val appWindow = By.pkg(context.packageName)
        assertTrue(
            "Snapshots should open and show its application window",
            device.wait(Until.hasObject(appWindow), 10_000)
        )

        val openBrowser = device.wait(Until.findObject(By.textContains("Open Browser")), 5_000)
        assertNotNull("Home should provide an Open Browser action", openBrowser)
        openBrowser!!.click()

        assertTrue("Browser should show Snap", device.wait(Until.hasObject(By.text("Snap")), 5_000))
        assertTrue("Browser should show Record", device.hasObject(By.text("Record")))
        assertTrue("Browser should show Captures", device.hasObject(By.text("Captures")))
        assertTrue("Browser should provide reload navigation", device.hasObject(By.text("Reload")))

        device.findObject(By.text("Captures")).click()
        assertTrue(
            "Captures should open its gallery screen",
            device.wait(Until.hasObject(By.text("Your captures")), 5_000)
        )
    }

    @Test
    fun browserCanSaveAWebpageOnlyMp4Recording() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val launchIntent = context.packageManager.getLaunchIntentForPackage(context.packageName)
        assertNotNull("Snapshots launcher activity must be available", launchIntent)
        launchIntent!!.addFlags(android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK or android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(launchIntent)

        val device = UiDevice.getInstance(instrumentation)
        assertTrue("Snapshots should open", device.wait(Until.hasObject(By.pkg(context.packageName)), 10_000))
        device.wait(Until.findObject(By.textContains("Open Browser")), 5_000)!!.click()

        val addressField = device.findObject(By.clazz("android.widget.EditText"))
        addressField.setText("https://example.com")
        device.findObject(By.text("Go")).click()
        assertTrue("Test webpage should load", device.wait(Until.hasObject(By.textContains("Ready")), 25_000))

        val movieFolder = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES)?.resolve("Snapshots")
        val previousFiles = movieFolder?.listFiles()?.map { it.name }?.toSet() ?: emptySet()
        Thread.sleep(1_100)

        device.findObject(By.text("Record")).click()
        assertTrue(
            "Recording quality choices should appear",
            device.wait(Until.hasObject(By.text("HD · 1280 × 720")), 5_000)
        )
        device.findObject(By.text("HD · 1280 × 720")).click()
        assertTrue(
            "The private webpage recording should start",
            device.wait(Until.hasObject(By.textContains("Recording webpage")), 10_000)
        )

        Thread.sleep(2_500)
        device.findObject(By.text("Stop")).click()
        assertTrue(
            "A new MP4 should be saved",
            device.wait(Until.findObject(By.textContains("Saved video")), 5_000) != null
        )
        Thread.sleep(1_000)
        val saved = movieFolder?.listFiles()?.any {
            it.extension.equals("mp4", true) && it.name !in previousFiles && it.length() > 1_024L
        } == true
        assertTrue("The recording output should be a non-empty MP4 file", saved)
    }
}
