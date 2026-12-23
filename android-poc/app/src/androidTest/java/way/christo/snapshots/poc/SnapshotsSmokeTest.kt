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

        launchIntent!!.addFlags(
            android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK or
                android.content.Intent.FLAG_ACTIVITY_NEW_TASK
        )
        context.startActivity(launchIntent)

        val device = UiDevice.getInstance(instrumentation)
        assertTrue(
            "Snapshots should open and show its application window",
            device.wait(Until.hasObject(By.pkg(context.packageName)), 10_000)
        )
    }
}
