package way.christo.snapshots.poc

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import java.lang.ref.WeakReference

/** Debug source-set only: owns the session and exposes the live MainActivity to its command handler. */
internal class DebugBridgeApplication : Application(), Application.ActivityLifecycleCallbacks,
    DebugBridgeTransport.Listener {

    @Volatile private var bridgeUiListener: DebugBridgeTransport.Listener? = null
    @Volatile private var bridgeState = DebugBridgeTransport.State.DISCONNECTED
    @Volatile private var bridgeDetail: String? = null
    @Volatile private var connectionBadge: TextView? = null
    lateinit var session: DebugBridgeSession
        private set

    override fun onCreate() {
        super.onCreate()
        registerActivityLifecycleCallbacks(this)
        session = DebugBridgeSession(
            DebugCommandRouter(DebugMainActivityHandler(activityProvider = { currentMainActivity() }, artifactUploader = { file -> session.uploadArtifact(file) })),
            this
        )
    }

    override fun onStateChanged(state: DebugBridgeTransport.State, detail: String?) {
        bridgeState = state
        bridgeDetail = detail
        bridgeUiListener?.onStateChanged(state, detail)
        refreshConnectionBadge()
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
            removeConnectionBadge(activity)
            mainActivity = null
            session.disconnect()
        }
    }

    override fun onActivityStarted(activity: Activity) = Unit
    override fun onActivityResumed(activity: Activity) {
        if (activity is MainActivity) refreshConnectionBadge()
    }
    private fun refreshConnectionBadge() {
        val activity = currentMainActivity() ?: return
        activity.runOnUiThread {
            val root = activity.window.decorView as? ViewGroup ?: return@runOnUiThread
            if (bridgeState != DebugBridgeTransport.State.CONNECTED) {
                removeConnectionBadge(activity)
                return@runOnUiThread
            }
            if (connectionBadge?.parent === root) return@runOnUiThread
            removeConnectionBadge(activity)
            val badge = TextView(activity).apply {
                text = "REMOTE TESTING ACTIVE · TAP TO DISCONNECT"
                textSize = 10f
                setTextColor(0xFFFFFFFF.toInt())
                setBackgroundColor(0xFF8B2525.toInt())
                setPadding(12, 9, 12, 9)
                elevation = 12f
                setOnClickListener { session.disconnect() }
                contentDescription = "Remote testing is active. Tap to disconnect."
            }
            val density = activity.resources.displayMetrics.density
            val params = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.END
            ).apply {
                topMargin = (6 * density).toInt()
                marginEnd = (6 * density).toInt()
            }
            root.addView(badge, params)
            connectionBadge = badge
        }
    }

    private fun removeConnectionBadge(activity: Activity) {
        val badge = connectionBadge ?: return
        (badge.parent as? ViewGroup)?.removeView(badge)
        connectionBadge = null
    }

    override fun onActivityPaused(activity: Activity) = Unit
    override fun onActivityStopped(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

    companion object {
        @Volatile private var mainActivity: WeakReference<MainActivity>? = null
        fun currentMainActivity(): MainActivity? = mainActivity?.get()
    }
}
