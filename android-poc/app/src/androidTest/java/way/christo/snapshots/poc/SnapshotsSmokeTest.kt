package way.christo.snapshots.poc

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
}
