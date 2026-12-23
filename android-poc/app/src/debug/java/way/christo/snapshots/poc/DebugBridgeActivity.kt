package way.christo.snapshots.poc

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import org.json.JSONObject

/** On-device pairing controls. Available only in the debug APK. */
internal class DebugBridgeActivity : Activity(), DebugBridgeTransport.Listener {
    private lateinit var relayInput: EditText
    private lateinit var codeInput: EditText
    private lateinit var stateText: TextView
    private lateinit var deviceText: TextView
    private lateinit var pairButton: Button
    private lateinit var session: DebugBridgeSession

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as DebugBridgeApplication
        session = app.session
        app.setBridgeUiListener(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.TOP
            setPadding(22, 24, 22, 20)
            setBackgroundColor(0xFFFFFFFF.toInt())
        }
        root.addView(TextView(this).apply {
            text = "Remote testing"
            textSize = 25f
            setTextColor(0xFF171717.toInt())
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        })
        root.addView(TextView(this).apply {
            text = "Pair this debug build with an authorised test controller. The device token stays in memory and is cleared when you disconnect."
            textSize = 14f
            setTextColor(0xFF666666.toInt())
            setPadding(0, 8, 0, 18)
        })
        relayInput = EditText(this).apply {
            hint = "Relay HTTPS address"
            setSingleLine(true)
            textSize = 14f
        }
        root.addView(relayInput, LinearLayout.LayoutParams(-1, 52))
        codeInput = EditText(this).apply {
            hint = "8-digit pairing code"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            setSingleLine(true)
            textSize = 16f
        }
        root.addView(codeInput, LinearLayout.LayoutParams(-1, 52))
        pairButton = Button(this).apply {
            text = "Pair device"
            isAllCaps = false
            setOnClickListener { pairDevice() }
        }
        root.addView(pairButton, LinearLayout.LayoutParams(-1, 50))
        stateText = TextView(this).apply {
            text = "Not connected"
            textSize = 14f
            setTextColor(0xFF666666.toInt())
            setPadding(0, 16, 0, 6)
        }
        root.addView(stateText)
        deviceText = TextView(this).apply {
            textSize = 11f
            setTextColor(0xFF666666.toInt())
        }
        root.addView(deviceText)
        root.addView(Button(this).apply {
            text = "Disconnect"
            isAllCaps = false
            setOnClickListener {
                session.disconnect()
                deviceText.text = ""
                stateText.text = "Disconnected"
                pairButton.isEnabled = true
            }
        }, LinearLayout.LayoutParams(-1, 48).apply { topMargin = 12 })
        root.addView(View(this), LinearLayout.LayoutParams(1, 0, 1f))
        root.addView(TextView(this).apply {
            text = "Debug build only · Christo Way"
            textSize = 11f
            gravity = Gravity.CENTER
            setTextColor(0xFF888888.toInt())
        })
        setContentView(root)
        if (session.currentState() == DebugBridgeTransport.State.CONNECTED) {
            pairButton.isEnabled = false
            stateText.text = "Connected · remote testing enabled"
            deviceText.text = "Device ID: ${session.pairedDeviceId() ?: "paired"}"
        }
    }

    private fun pairDevice() {
        pairButton.isEnabled = false
        stateText.text = "Exchanging one-time code…"
        session.pair(relayInput.text.toString(), codeInput.text.toString()) { result ->
            result.fold(
                onSuccess = { deviceId ->
                    deviceText.text = "Device ID: $deviceId"
                    stateText.text = "Pairing accepted. Connecting securely…"
                    codeInput.text.clear()
                },
                onFailure = { error ->
                    stateText.text = error.message ?: "Pairing failed."
                    pairButton.isEnabled = true
                }
            )
        }
    }

    override fun onStateChanged(state: DebugBridgeTransport.State, detail: String?) {
        runOnUiThread {
            stateText.text = when (state) {
                DebugBridgeTransport.State.DISCONNECTED -> detail ?: "Disconnected"
                DebugBridgeTransport.State.CONNECTING -> "Connecting securely…"
                DebugBridgeTransport.State.CONNECTED -> "Connected · remote testing enabled"
            }
            if (state == DebugBridgeTransport.State.CONNECTED) {
                pairButton.isEnabled = false
                finish()
            }
            if (state == DebugBridgeTransport.State.DISCONNECTED) pairButton.isEnabled = true
        }
    }

    override fun onBackPressed() {
        if (session.currentState() != DebugBridgeTransport.State.CONNECTED) session.disconnect()
        super.onBackPressed()
    }

    override fun onDestroy() {
        (application as DebugBridgeApplication).setBridgeUiListener(null)
        super.onDestroy()
    }
}
