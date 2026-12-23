package way.christo.snapshots.poc

import android.app.Activity
import android.app.Application
import android.os.Bundle
import java.lang.ref.WeakReference

/** Debug source-set only: owns the session and exposes the live MainActivity to its command handler. */
internal class DebugBridgeApplication : Application(), Application.ActivityLifecycleCallbacks,
    DebugBridgeTransport.Listener {

    @Volatile private var bridgeUiListener: DebugBridgeTransport.Listener? = null
    @Volatile private var bridgeState = DebugBridgeTransport.State.DISCONNECTED
    @Volatile private var bridgeDetail: String? = null
    lateinit var session: DebugBridgeSession
        private set

    override fun onCreate() {
        super.onCreate()
        registerActivityLifecycleCallbacks(this)
        session = DebugBridgeSession(
            DebugCommandRouter(DebugMainActivityHandler { currentMainActivity() }),
            this
        )
    }

    override fun onStateChanged(state: DebugBridgeTransport.State, detail: String?) {
        bridgeState = state
        bridgeDetail = detail
        bridgeUiListener?.onStateChanged(state, detail)
    }

    fun setBridgeUiListener(listener: DebugBridgeTransport.Listener?) {
        bridgeUiListener = listener
        listener?.onStateChanged(bridgeState, bridgeDetail)
    }

    fun currentBridgeState() = bridgeState
    fun currentBridgeDetail() = bridgeDetail

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
        if (activity is MainActivity) mainActivity = WeakReference(activity)
    }

    override fun onActivityDestroyed(activity: Activity) {
        if (activity === mainActivity?.get()) {
            mainActivity = null
            session.disconnect()
        }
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
