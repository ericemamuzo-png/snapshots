package way.christo.snapshots.poc

import android.app.Activity
import android.app.Presentation
import android.content.Context
import android.graphics.Color
import android.graphics.SurfaceTexture
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.os.Bundle
import android.view.Surface
import android.view.TextureView
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/**
 * Isolated milestone 1:
 * A private app-owned virtual display hosts a Presentation containing one WebView.
 * The virtual display renders into a TextureView SurfaceTexture for visual inspection.
 * This deliberately does not add input forwarding, OpenGL, or video encoding yet.
 */
class VirtualDisplayTestActivity : Activity(), TextureView.SurfaceTextureListener {
    private lateinit var preview: TextureView
    private lateinit var status: TextView
    private var virtualDisplay: VirtualDisplay? = null
    private var presentation: WebViewPresentation? = null
    private var outputSurface: Surface? = null
    private var started = false
    private var previewFrameSeen = false

    private val outputWidth = 1280
    private val outputHeight = 720

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.WHITE)
        }
        status = TextView(this).apply {
            text = "Preparing virtual display…"
            textSize = 14f
            setTextColor(Color.BLACK)
            setPadding(12, 12, 12, 12)
        }
        preview = TextureView(this).apply {
            surfaceTextureListener = this@VirtualDisplayTestActivity
            isOpaque = true
        }
        val close = Button(this).apply {
            text = "CLOSE TEST"
            setOnClickListener { finish() }
        }
        root.addView(status, LinearLayout.LayoutParams(-1, -2))
        root.addView(preview, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(close, LinearLayout.LayoutParams(-1, -2))
        setContentView(root)
    }

    override fun onSurfaceTextureAvailable(surfaceTexture: SurfaceTexture, width: Int, height: Int) {
        if (started) return
        started = true
        try {
            surfaceTexture.setDefaultBufferSize(outputWidth, outputHeight)
            outputSurface = Surface(surfaceTexture)

            val displayManager = getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
            // Omitting PUBLIC and AUTO_MIRROR keeps this display private to this app.
            virtualDisplay = displayManager.createVirtualDisplay(
                "Snapshots-WebView-Test",
                outputWidth,
                outputHeight,
                160,
                outputSurface,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION
            )

            val display = virtualDisplay?.display
            if (display == null) {
                status.text = "FAILED: Android did not create the virtual display."
                return
            }

            presentation = WebViewPresentation(this, display) { message ->
                runOnUiThread { status.text = message }
            }
            presentation?.show()
            status.text = "Virtual display created. Waiting for WebView rendering…"
        } catch (error: Exception) {
            status.text = "FAILED: ${error.javaClass.simpleName}: ${error.message}"
            Toast.makeText(this, status.text, Toast.LENGTH_LONG).show()
        }
    }

    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) = Unit

    override fun onSurfaceTextureDestroyed(surfaceTexture: SurfaceTexture): Boolean {
        releaseDisplay()
        return true
    }

    override fun onSurfaceTextureUpdated(surfaceTexture: SurfaceTexture) {
        if (!previewFrameSeen) {
            previewFrameSeen = true
            status.text = "Preview is receiving frames from the 1280 × 720 virtual display."
        }
    }

    private fun releaseDisplay() {
        try { presentation?.dismiss() } catch (_: Exception) {}
        presentation?.destroyWebView()
        presentation = null
        try { virtualDisplay?.release() } catch (_: Exception) {}
        virtualDisplay = null
        try { outputSurface?.release() } catch (_: Exception) {}
        outputSurface = null
        started = false
    }

    override fun onDestroy() {
        releaseDisplay()
        super.onDestroy()
    }

    private class WebViewPresentation(
        private val hostContext: Context,
        display: android.view.Display,
        private val report: (String) -> Unit
    ) : Presentation(hostContext, display) {
        private var browser: WebView? = null

        override fun onCreate(savedInstanceState: Bundle?) {
            super.onCreate(savedInstanceState)
            val web = WebView(hostContext).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.loadsImagesAutomatically = true
                webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView?, url: String?) {
                        report("PASS: Presentation WebView loaded on the 1280 × 720 virtual display. Preview below should show this page.")
                    }
                }
                setBackgroundColor(Color.WHITE)
            }
            browser = web
            setContentView(web)
            web.loadDataWithBaseURL(
                "https://snapshots.local/",
                """
                <!doctype html>
                <html>
                <head>
                  <meta name="viewport" content="width=device-width, initial-scale=1">
                  <style>
                    * { box-sizing: border-box; }
                    body { margin: 0; padding: 56px; background: #f2f4f7; color: #17202b;
                           font: 28px Arial, sans-serif; }
                    main { min-height: 560px; padding: 48px; background: white;
                           border: 3px solid #1677d2; border-radius: 20px; }
                    h1 { margin: 0 0 24px; font-size: 54px; }
                    p { line-height: 1.5; }
                    .dimensions { margin-top: 34px; padding: 22px; background: #e7f2ff;
                                  font-weight: bold; }
                  </style>
                </head>
                <body>
                  <main>
                    <h1>Snapshots virtual browser</h1>
                    <p>This webpage is rendered inside a WebView hosted by an app-owned Android Presentation.</p>
                    <p>The phone preview is displaying the virtual display output, not a screenshot of the phone screen.</p>
                    <div class="dimensions">Target render size: 1280 × 720 pixels</div>
                  </main>
                </body>
                </html>
                """.trimIndent(),
                "text/html",
                "UTF-8",
                null
            )
        }

        fun destroyWebView() {
            browser?.stopLoading()
            browser?.destroy()
            browser = null
        }
    }
}
