package way.christo.snapshots.poc

import android.app.Activity
import android.app.Application
import android.os.Bundle
import java.lang.ref.WeakReference

/** Debug source-set only: exposes the live MainActivity to the local test handler. */
internal class DebugBridgeApplication : Application(), Application.ActivityLifecycleCallbacks {
    override fun onCreate() {
        super.onCreate()
        registerActivityLifecycleCallbacks(this)
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
        if (activity is MainActivity) mainActivity = WeakReference(activity)
    }
    override fun onActivityDestroyed(activity: Activity) {
        if (activity === mainActivity?.get()) mainActivity = null
    }
    override fun onActivityStarted(activity: Activity) = Unit
    override fun onActivityResumed(activity: Activity) = Unit
    override fun onActivityPaused(activity: Activity) = Unit
    override fun onActivityStopped(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

    companion object {
        @Volatile private var mainActivity: WeakReference<MainActivity>? = null
        fun currentMainActivity(): MainActivity? = mainActivity?.get()
    }
}
