package way.christo.snapshots.poc

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.media.MediaRecorder
import android.os.Bundle
import android.os.Environment
import android.view.GestureDetector
import android.view.Choreographer
import android.view.MotionEvent
import android.widget.BaseAdapter
import android.widget.GridView
import android.widget.SeekBar
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.media.MediaMetadataRetriever
import android.graphics.Matrix
import android.view.ScaleGestureDetector
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.VideoView
import android.widget.MediaController
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.graphics.Color
import android.graphics.BitmapFactory
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {
    private lateinit var webView: WebView
    private lateinit var browserRoot: LinearLayout
    private lateinit var bottomRecordButton: Button
    private var darkTheme = false
    private var currentPage = "home"
    private lateinit var address: EditText
    private lateinit var toolbar: LinearLayout
    private lateinit var status: TextView
    private lateinit var recordButton: Button
    private var virtualDisplay: VirtualDisplay? = null
    private var recorder: MediaRecorder? = null
    private var recordingPresentation: android.app.Presentation? = null
    private var recordingWebView: WebView? = null
    private var recordingFile: File? = null
    private var recording = false
    private var recordingFrameCallback: Choreographer.FrameCallback? = null
    private var chosenWidth = 1280
    private var chosenHeight = 720
    private var displayMode = "Mobile"
    private var pageFrame: FrameLayout? = null
    private var targetViewportWidth = 0
    private var targetViewportHeight = 0
    private var mobileUserAgent = ""
    private var mainFrameLoadFailed = false
    private var failedMainFrameUrl: String? = null
    // Retain the active viewer surface for lifecycle cleanup and gesture verification.
    private var activeImageViewer: ZoomableCaptureImage? = null
    private var activeVideoDialog: AlertDialog? = null
    private var activeVideoPlayer: VideoView? = null
    private var activeVideoMediaPlayer: MediaPlayer? = null
    private var activeVideoSeekBar: SeekBar? = null
    private var activeVideoPlayButton: Button? = null
    private var activeVideoErrorLabel: TextView? = null
    private var resumeVideoOnForeground = false
    private var activeVideoPlaybackRequested = false
    private var requestedMainFrameUrl: String? = null

    @Suppress("DEPRECATION") // Legacy system-bar APIs remain required on Android 9–14.
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.statusBarColor = Color.WHITE
        window.navigationBarColor = Color.WHITE
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        val savedTheme = getSharedPreferences("snapshots", MODE_PRIVATE).getString("theme", "system") ?: "system"
        val systemIsDark = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
        darkTheme = when (savedTheme) { "dark" -> true; "light" -> false; else -> systemIsDark }
        // Required before creating WebViews so Android can draw content beyond the visible viewport.
        WebView.enableSlowWholeDocumentDraw()
        buildInterface()
        val restoredPage = savedInstanceState?.getString("snapshots.currentPage")
        if (restoredPage == "browser") {
            savedInstanceState.getBundle("snapshots.webViewState")?.let { webView.restoreState(it) }
            currentPage = "browser"
            setContentView(browserRoot)
            address.setText(webView.url.orEmpty())
            if (webView.url.isNullOrBlank()) {
                status.text = "Enter a website address to begin"
            } else {
                status.text = "$displayMode view · Ready"
            }
        } else {
            showHome()
        }
    }

    override fun onSaveInstanceState(outState: android.os.Bundle) {
        outState.putString("snapshots.currentPage", currentPage)
        if (::webView.isInitialized) {
            val webViewState = android.os.Bundle()
            webView.saveState(webViewState)
            outState.putBundle("snapshots.webViewState", webViewState)
        }
        super.onSaveInstanceState(outState)
    }

    private fun buildInterface() {
        browserRoot = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(pageBackground())
        }
        toolbar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(14, 10, 14, 12)
            setBackgroundColor(pageBackground())
        }

        // Compact brand/navigation row. The navigation drawer is anchored to the top-left.
        val brandRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val menuButton = Button(this).apply {
            text = "☰"
            textSize = 23f
            isAllCaps = false
            setTextColor(primaryText())
            setBackgroundColor(Color.TRANSPARENT)
            setPadding(0, 0, 0, 0)
            setOnClickListener { showNavigation() }
        }
        brandRow.addView(menuButton, LinearLayout.LayoutParams(48, 46))
        brandRow.addView(TextView(this).apply {
            text = "SNAPSHOTS"
            textSize = 17f
            letterSpacing = 0.12f
            setTextColor(primaryText())
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }, LinearLayout.LayoutParams(0, -2, 1f))
        brandRow.addView(TextView(this).apply {
            text = "CHRISTO WAY"
            textSize = 9f
            letterSpacing = 0.12f
            setTextColor(goldColor())
        })
        toolbar.addView(brandRow)

        // Address/search field is its own full-width row to prevent controls being squeezed.
        val addressRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 8, 0, 8)
        }
        address = EditText(this).apply {
            hint = "Search or enter a website"
            setSingleLine(true)
            textSize = 14f
            setTextColor(primaryText())
            setHintTextColor(secondaryText())
            setPadding(14, 0, 12, 0)
            background = roundedSurface(surfaceColor(), 14, if (darkTheme) 0xFF444444.toInt() else 0xFFE7E0D2.toInt())
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_GO
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
            setOnEditorActionListener { _, action, _ ->
                if (action == android.view.inputmethod.EditorInfo.IME_ACTION_GO) {
                    navigate(address.text.toString())
                    val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
                    imm.hideSoftInputFromWindow(windowToken, 0)
                    true
                } else false
            }
        }
        addressRow.addView(address, LinearLayout.LayoutParams(0, 50, 1f))
        val go = appButton("Go", true) { navigate(address.text.toString()) }
        addressRow.addView(go, LinearLayout.LayoutParams(62, 50).apply { leftMargin = 8 })
        toolbar.addView(addressRow)

        val navigationRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, 6)
        }
        navigationRow.addView(appButton("Back") { if (webView.canGoBack()) { webView.goBack(); recordingWebView?.goBack() } else toast("No previous webpage.") },
            LinearLayout.LayoutParams(0, 42, 1f).apply { rightMargin = 4 })
        navigationRow.addView(appButton("Forward") { if (webView.canGoForward()) { webView.goForward(); recordingWebView?.goForward() } else toast("No next webpage.") },
            LinearLayout.LayoutParams(0, 42, 1f).apply { leftMargin = 4; rightMargin = 4 })
        navigationRow.addView(appButton("Reload") { webView.reload(); recordingWebView?.reload() },
            LinearLayout.LayoutParams(0, 42, 1f).apply { leftMargin = 4 })
        toolbar.addView(navigationRow)

        // Display selector: equal-width, touch-friendly options with a clear selected state.
        toolbar.addView(TextView(this).apply {
            text = "WEBSITE VIEW"
            textSize = 10f
            letterSpacing = 0.14f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(secondaryText())
            setPadding(2, 4, 0, 7)
        })
        val modeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(3, 3, 3, 3)
            background = roundedSurface(surfaceColor(), 16, if (darkTheme) 0xFF3B3B3B.toInt() else 0xFFE9E2D4.toInt())
        }
        val modeButtons = mutableListOf<Button>()
        fun modeButton(label: String, mode: String): Button {
            val b = Button(this).apply {
                text = label
                textSize = 12f
                isAllCaps = false
                setPadding(2, 0, 2, 0)
                minHeight = 42
                setOnClickListener {
                    displayMode = mode
                    applyDisplayMode(true)
                    modeButtons.forEach { button ->
                        val selected = button.tag == displayMode
                        button.background = roundedSurface(if (selected) goldColor() else surfaceColor(), 12, if (selected) goldColor() else surfaceColor())
                        button.setTextColor(if (selected) Color.BLACK else primaryText())
                    }
                }
                tag = mode
            }
            modeButtons.add(b)
            modeRow.addView(b, LinearLayout.LayoutParams(0, 44, 1f).apply {
                leftMargin = 2; rightMargin = 2
            })
            return b
        }
        modeButton("Mobile", "Mobile")
        modeButton("Desktop", "Desktop")
        toolbar.addView(modeRow)
        modeButtons.forEach { button ->
            val selected = button.tag == displayMode
            button.background = roundedSurface(if (selected) goldColor() else surfaceColor(), 12, if (selected) goldColor() else surfaceColor())
            button.setTextColor(if (selected) Color.BLACK else primaryText())
        }

        status = TextView(this).apply {
            text = "Enter a website address to begin"
            textSize = 11f
            setTextColor(secondaryText())
            setPadding(3, 7, 3, 1)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        toolbar.addView(status)
        browserRoot.addView(toolbar, LinearLayout.LayoutParams(-1, -2))

        // The webpage owns the largest possible area. Keep the WebView attached and
        // avoid rebuilding it when navigating between app sections.
        webView = WebView(this).apply {
            if (android.os.Build.VERSION.SDK_INT <= android.os.Build.VERSION_CODES.P) {
                setLayerType(View.LAYER_TYPE_SOFTWARE, null)
            }
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.loadsImagesAutomatically = true
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = false
            settings.setSupportZoom(true)
            settings.builtInZoomControls = true
            settings.displayZoomControls = false
            settings.javaScriptCanOpenWindowsAutomatically = true
            settings.setSupportMultipleWindows(false)
            settings.cacheMode = android.webkit.WebSettings.LOAD_DEFAULT
            isVerticalScrollBarEnabled = true
            isHorizontalScrollBarEnabled = true
            overScrollMode = View.OVER_SCROLL_NEVER
            webViewClient = object : WebViewClient() {
                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                    // WebView may deliver callbacks for a navigation that was superseded.
                    // Accept a start only when it still describes the WebView's current URL.
                    val callbackUrl = url?.takeIf {
                        it.startsWith("http://") || it.startsWith("https://")
                    }
                    val visibleUrl = view?.url
                    val activeRequest = requestedMainFrameUrl
                    // A navigation callback can arrive just before WebView.url is updated.
                    // Accept the explicitly requested URL, the committed visible URL, or a
                    // redirect/link callback while the WebView still displays its source URL.
                    // This keeps Android 9 callbacks working without accepting unrelated
                    // callbacks after a newer address has already become active.
                    val belongsToActiveNavigation = callbackUrl != null && (
                        callbackUrl == activeRequest ||
                        callbackUrl == visibleUrl ||
                        visibleUrl == activeRequest
                    )
                    if (belongsToActiveNavigation) {
                        requestedMainFrameUrl = callbackUrl!!
                        if (callbackUrl != failedMainFrameUrl) {
                            mainFrameLoadFailed = false
                            failedMainFrameUrl = null
                        }
                        address.setText(callbackUrl)
                        status.text = "Loading website…"
                    }
                }
                override fun onPageFinished(view: WebView?, url: String?) {
                    val finishedUrl = url?.takeIf {
                        it.startsWith("http://") || it.startsWith("https://")
                    }
                    // A late finish must not change the address, viewport, or status of
                    // the newer page currently held by this WebView.
                    if (finishedUrl == null || view?.url != finishedUrl ||
                        finishedUrl != requestedMainFrameUrl) return
                    address.setText(finishedUrl)
                    if (mainFrameLoadFailed && failedMainFrameUrl == finishedUrl) {
                        status.text = "Page could not be loaded"
                        return
                    }
                    applyViewportLayout()
                    enforceViewportForMode(webView) {
                        webView.postDelayed({
                            // Viewport work is asynchronous too; re-check the navigation
                            // after the delay and again when JavaScript returns.
                            if (webView.url != finishedUrl ||
                                requestedMainFrameUrl != finishedUrl ||
                                (mainFrameLoadFailed && failedMainFrameUrl == finishedUrl)) return@postDelayed
                            webView.evaluateJavascript("window.innerWidth") { rawWidth ->
                                if (webView.url != finishedUrl ||
                                    requestedMainFrameUrl != finishedUrl ||
                                    (mainFrameLoadFailed && failedMainFrameUrl == finishedUrl)) return@evaluateJavascript
                                val cssWidth = rawWidth?.trim('"')?.toIntOrNull() ?: 0
                                status.text = if (cssWidth > 0) "$displayMode view · ${cssWidth}px viewport · Ready"
                                    else "$displayMode view · Ready"
                            }
                        }, 120)
                    }
                }
                override fun onReceivedError(view: WebView?, request: android.webkit.WebResourceRequest?, error: android.webkit.WebResourceError?) {
                    val requestUrl = request?.url?.toString()
                    // For network failures Chromium replaces WebView.url with
                    // chrome-error://chromewebdata/. Match the original main-frame request
                    // against our active navigation instead of the internal error URL.
                    val isCurrentMainFrame = request?.isForMainFrame == true &&
                        !requestUrl.isNullOrBlank() &&
                        requestUrl == requestedMainFrameUrl
                    if (isCurrentMainFrame) {
                        mainFrameLoadFailed = true
                        failedMainFrameUrl = requestUrl
                        status.text = "Page could not be loaded"
                    }
                }
                override fun onReceivedHttpError(view: WebView?, request: android.webkit.WebResourceRequest?, response: android.webkit.WebResourceResponse?) {
                    val requestUrl = request?.url?.toString()
                    // For network failures Chromium replaces WebView.url with
                    // chrome-error://chromewebdata/. Match the original main-frame request
                    // against our active navigation instead of the internal error URL.
                    val isCurrentMainFrame = request?.isForMainFrame == true &&
                        !requestUrl.isNullOrBlank() &&
                        requestUrl == requestedMainFrameUrl
                    if (isCurrentMainFrame && response != null && response.statusCode >= 400) {
                        mainFrameLoadFailed = true
                        failedMainFrameUrl = requestUrl
                        status.text = "Page could not be loaded"
                    }
                }
            }
            webChromeClient = WebChromeClient()
            setBackgroundColor(Color.WHITE)
        }
        mobileUserAgent = webView.settings.userAgentString
        webView.setOnTouchListener { _, event ->
            val captureBrowser = recordingWebView
            if (recording && captureBrowser != null && webView.width > 0 && webView.height > 0) {
                val forwarded = MotionEvent.obtain(event)
                forwarded.setLocation(
                    event.x * captureBrowser.width / webView.width,
                    event.y * captureBrowser.height / webView.height
                )
                captureBrowser.dispatchTouchEvent(forwarded)
                forwarded.recycle()
            }
            false
        }
        pageFrame = FrameLayout(this).apply {
            clipChildren = true
            clipToPadding = true
            setBackgroundColor(Color.WHITE)
            setPadding(0, 0, 0, 0)
        }
        pageFrame?.addView(webView, FrameLayout.LayoutParams(-1, -1, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
        browserRoot.addView(pageFrame, LinearLayout.LayoutParams(-1, 0, 1f))
        pageFrame?.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> applyViewportLayout() }

        // One bottom action bar, with large controls and no duplicated buttons above.
        val actionBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(10, 8, 10, 8)
            setBackgroundColor(pageBackground())
        }
        fun actionButton(label: String, primary: Boolean, action: () -> Unit): Button {
            return appButton(label, primary, action).apply {
                textSize = 13f
                minHeight = 50
                setPadding(4, 0, 4, 0)
            }
        }
        actionBar.addView(actionButton("Snap", false) { showSnapOptions() },
            LinearLayout.LayoutParams(0, 52, 1f).apply { rightMargin = 5 })
        bottomRecordButton = actionButton("Record", true) {
            if (recording) stopRecording() else chooseResolutionAndStart()
        }
        recordButton = bottomRecordButton
        actionBar.addView(bottomRecordButton, LinearLayout.LayoutParams(0, 52, 1f).apply {
            leftMargin = 5; rightMargin = 5
        })
        actionBar.addView(actionButton("Captures", false) { showCaptureLibrary() },
            LinearLayout.LayoutParams(0, 52, 1f).apply { leftMargin = 5 })
        browserRoot.addView(actionBar, LinearLayout.LayoutParams(-1, -2))
        applyThemeToBrowser()
    }

    private fun chooseDisplayMode() {
        val modes = arrayOf("Mobile (390 × 844)", "Desktop (1920 × 1080)")
        AlertDialog.Builder(this)
            .setTitle("Website display mode")
            .setItems(modes) { _, which ->
                displayMode = if (which == 1) "Desktop" else "Mobile"
                applyDisplayMode(reload = true)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun applyDisplayMode(reload: Boolean) {
        val currentUrl = webView.url
        val density = resources.displayMetrics.density
        val params = webView.layoutParams as? FrameLayout.LayoutParams
        when (displayMode) {
            "Desktop" -> {
                // A conventional laptop viewport reliably crosses desktop responsive breakpoints.
                targetViewportWidth = 1366
                targetViewportHeight = 768
                webView.settings.userAgentString = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
                webView.settings.useWideViewPort = true
                webView.settings.loadWithOverviewMode = false
                params?.width = (targetViewportWidth * density).toInt()
                params?.height = (targetViewportHeight * density).toInt()
                params?.gravity = Gravity.TOP or Gravity.LEFT
            }
            else -> {
                targetViewportWidth = 0
                targetViewportHeight = 0
                webView.settings.userAgentString = mobileUserAgent
                webView.settings.useWideViewPort = true
                webView.settings.loadWithOverviewMode = false
                params?.width = -1
                params?.height = -1
            }
        }
        if (params != null) webView.layoutParams = params
        applyViewportLayout()
        status.text = "$displayMode website mode"
        if (reload && !currentUrl.isNullOrBlank()) { webView.reload(); recordingWebView?.reload() }
    }

    /**
     * Apply a real CSS viewport before captures are measured. Many sites omit a viewport
     * declaration; with useWideViewPort enabled Android then defaults to a 980px layout
     * viewport, making a phone appear to be a miniature desktop page.
     */
    private fun enforceViewportForMode(target: WebView, after: () -> Unit) {
        val script = if (displayMode == "Desktop") {
            """
                (function() {
                    var head = document.head || document.getElementsByTagName('head')[0];
                    if (head) {
                        var meta = document.querySelector('meta[name="viewport"]');
                        if (!meta) {
                            meta = document.createElement('meta');
                            meta.name = 'viewport';
                            head.appendChild(meta);
                        }
                        meta.setAttribute('content',
                            'width=1366,height=768,initial-scale=1.0,minimum-scale=0.25,maximum-scale=5.0,user-scalable=yes');
                    }
                    window.dispatchEvent(new Event('resize'));
                    return true;
                })();
            """.trimIndent()
        } else {
            """
                (function() {
                    var head = document.head || document.getElementsByTagName('head')[0];
                    var meta = document.querySelector('meta[name="viewport"]');
                    if (head && !meta) {
                        meta = document.createElement('meta');
                        meta.name = 'viewport';
                        meta.content = 'width=device-width,initial-scale=1.0,minimum-scale=0.25,maximum-scale=5.0,user-scalable=yes';
                        head.appendChild(meta);
                    }
                    window.dispatchEvent(new Event('resize'));
                    return true;
                })();
            """.trimIndent()
        }
        target.evaluateJavascript(script) {
            target.postDelayed({ after() }, 80)
        }
    }

    private fun applyViewportLayout() {
        val frame = pageFrame ?: return
        if (displayMode == "Mobile" || targetViewportWidth == 0) {
            webView.pivotX = 0f
            webView.pivotY = 0f
            webView.scaleX = 1f
            webView.scaleY = 1f
            return
        }
        val density = resources.displayMetrics.density
        val contentWidth = targetViewportWidth * density
        val contentHeight = targetViewportHeight * density
        if (contentWidth <= 0f || contentHeight <= 0f || frame.width <= 0 || frame.height <= 0) return
        val scale = minOf(frame.width / contentWidth, frame.height / contentHeight)
        webView.pivotX = 0f
        webView.pivotY = 0f
        webView.scaleX = scale
        webView.scaleY = scale
    }

    private fun showCaptureLibrary() {
        currentPage = "captures"
        val images = outputDirectory("image").listFiles()?.filter { it.isFile && it.extension.equals("png", true) } ?: emptyList()
        val videos = outputDirectory("video").listFiles()?.filter { it.isFile && it.extension.equals("mp4", true) } ?: emptyList()
        val files = (images + videos).sortedByDescending { it.lastModified() }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(18, 18, 18, 12)
            setBackgroundColor(pageBackground())
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(appButton("← Back") { if (webView.url.isNullOrBlank()) showHome() else openBrowser() },
            LinearLayout.LayoutParams(-2, 46))
        header.addView(textLine("Your captures", 23f, true), LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = 14 })
        root.addView(header)
        root.addView(textLine("${files.size} saved items", 12f).apply { setTextColor(secondaryText()); setPadding(2, 4, 2, 12) })

        if (files.isEmpty()) {
            root.addView(textLine("Your gallery is empty", 20f, true))
            root.addView(textLine("Snapshots and recordings will appear here after you capture a website.", 14f).apply { setTextColor(secondaryText()) })
        } else {
            val grid = GridView(this).apply {
                numColumns = 2
                horizontalSpacing = (10 * resources.displayMetrics.density).toInt()
                verticalSpacing = (12 * resources.displayMetrics.density).toInt()
                stretchMode = GridView.STRETCH_COLUMN_WIDTH
                clipToPadding = false
                setPadding(0, 4, 0, 12)
                adapter = CaptureGridAdapter(files)
                setOnItemClickListener { _, _, position, _ ->
                    val selected = files[position]
                    if (selected.extension.equals("png", true)) openImageCapture(selected) else openVideoCapture(selected)
                }
            }
            root.addView(grid, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        setContentView(root)
    }

    private inner class CaptureGridAdapter(private val files: List<File>) : BaseAdapter() {
        override fun getCount() = files.size
        override fun getItem(position: Int) = files[position]
        override fun getItemId(position: Int) = files[position].lastModified()

        override fun getView(position: Int, convertView: View?, parent: android.view.ViewGroup?): View {
            val file = files[position]
            val video = file.extension.equals("mp4", true)
            val tile = (convertView as? LinearLayout) ?: LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                background = roundedSurface(surfaceColor(), 12, if (darkTheme) 0xFF3D3D3D.toInt() else 0xFFE6E0D5.toInt())
                clipToOutline = true
                val density = resources.displayMetrics.density
                addView(ImageView(this@MainActivity).apply {
                    tag = "capture-thumb"
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    setBackgroundColor(if (darkTheme) 0xFF303030.toInt() else 0xFFECECEC.toInt())
                }, LinearLayout.LayoutParams(-1, (126 * density).toInt()))
                addView(LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(10, 7, 10, 9)
                    tag = "capture-meta"
                    addView(TextView(this@MainActivity).apply {
                        tag = "capture-name"
                        textSize = 12f
                        maxLines = 1
                        ellipsize = android.text.TextUtils.TruncateAt.END
                        setTextColor(primaryText())
                        typeface = android.graphics.Typeface.DEFAULT_BOLD
                    })
                    addView(TextView(this@MainActivity).apply {
                        tag = "capture-kind"
                        textSize = 10f
                        setTextColor(secondaryText())
                    })
                }, LinearLayout.LayoutParams(-1, -2))
            }
            val thumb = tile.findViewWithTag<ImageView>("capture-thumb")
            thumb.setImageBitmap(createCaptureThumbnail(file, video))
            tile.findViewWithTag<TextView>("capture-name").text = file.nameWithoutExtension
            tile.findViewWithTag<TextView>("capture-kind").text =
                (if (video) "VIDEO" else "IMAGE") + "  ·  " + android.text.format.DateFormat.format("dd MMM yyyy", file.lastModified())
            return tile
        }
    }

    private fun createCaptureThumbnail(file: File, video: Boolean): Bitmap? {
        return try {
            if (video) {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(file.absolutePath)
                    retriever.getScaledFrameAtTime(1_000_000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 480, 270)
                        ?: retriever.getScaledFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 480, 270)
                } finally {
                    retriever.release()
                }
            } else {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.absolutePath, bounds)
                var sample = 1
                while (bounds.outWidth / sample > 640 || bounds.outHeight / sample > 640) sample *= 2
                BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
            }
        } catch (_: Exception) { null }
    }

    private fun openImageCapture(file: File) {
        val image = ZoomableCaptureImage(this).apply {
            setBackgroundColor(Color.BLACK)
            scaleType = ImageView.ScaleType.MATRIX
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            var sample = 1
            while (bounds.outWidth / sample > 2400 || bounds.outHeight / sample > 2400) sample *= 2
            setImageBitmap(BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample }))
            contentDescription = file.name
        }
        activeImageViewer = image
        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(image, FrameLayout.LayoutParams(-1, -1))
        }
        val dialog = AlertDialog.Builder(this).setTitle(file.name).setView(root)
            .setPositiveButton("Close", null).create()
        dialog.setOnDismissListener { activeImageViewer = null }
        dialog.show()
        dialog.window?.setLayout(-1, (resources.displayMetrics.heightPixels * 0.82f).toInt())
    }

    private inner class ZoomableCaptureImage(context: Context) : ImageView(context) {
        private val matrixValue = Matrix()
        private var scaleFactor = 1f
        private var lastX = 0f
        private var lastY = 0f
        private val scaleDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                scaleFactor = (scaleFactor * detector.scaleFactor).coerceIn(1f, 5f)
                matrixValue.postScale(detector.scaleFactor, detector.scaleFactor, detector.focusX, detector.focusY)
                matrixValue.getValues(FloatArray(9))
                this@ZoomableCaptureImage.imageMatrix = matrixValue
                return true
            }
        })
        private val gestures = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDoubleTap(e: MotionEvent): Boolean {
                matrixValue.set(fitMatrix)
                scaleFactor = 1f
                this@ZoomableCaptureImage.imageMatrix = matrixValue
                return true
            }
        })
        private val fitMatrix = Matrix()
        init { scaleType = ImageView.ScaleType.MATRIX; this.imageMatrix = matrixValue }
        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            val drawable = drawable ?: return
            val fit = minOf(w.toFloat() / drawable.intrinsicWidth.coerceAtLeast(1), h.toFloat() / drawable.intrinsicHeight.coerceAtLeast(1))
            val dx = (w - drawable.intrinsicWidth * fit) / 2f
            val dy = (h - drawable.intrinsicHeight * fit) / 2f
            fitMatrix.reset()
            fitMatrix.setScale(fit, fit)
            fitMatrix.postTranslate(dx, dy)
            matrixValue.set(fitMatrix)
            scaleFactor = 1f
            imageMatrix = matrixValue
        }
        override fun onTouchEvent(event: MotionEvent): Boolean {
            scaleDetector.onTouchEvent(event)
            gestures.onTouchEvent(event)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> { lastX = event.x; lastY = event.y }
                MotionEvent.ACTION_MOVE -> if (!scaleDetector.isInProgress && scaleFactor > 1f) {
                    matrixValue.postTranslate(event.x - lastX, event.y - lastY)
                    // A fresh Matrix instance forces ImageView to invalidate and redraw the pan.
                    this.imageMatrix = Matrix(matrixValue)
                    lastX = event.x; lastY = event.y
                }
            }
            return true
        }
    }

    private fun openVideoCapture(file: File) {
        val player = VideoView(this)
        val controller = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(14, 10, 14, 14)
            setBackgroundColor(Color.BLACK)
        }
        val seek = SeekBar(this)
        val time = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 11f
            text = "0:00 / 0:00"
        }
        val errorLabel = TextView(this).apply {
            setTextColor(0xFFFFB4AB.toInt())
            textSize = 13f
            gravity = Gravity.CENTER
            visibility = View.GONE
            text = "This video cannot be played."
        }
        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val speeds = floatArrayOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
        var speedIndex = 2
        var mediaPlayer: MediaPlayer? = null
        var wasPrepared = false
        val play = Button(this).apply { text = "Pause"; isAllCaps = false }
        val speed = Button(this).apply { text = "1.0×"; isAllCaps = false }
        val back = Button(this).apply { text = "−10s"; isAllCaps = false }
        val forward = Button(this).apply { text = "+10s"; isAllCaps = false }
        controls.addView(back, LinearLayout.LayoutParams(0, 48, 1f))
        controls.addView(play, LinearLayout.LayoutParams(0, 48, 1f))
        controls.addView(forward, LinearLayout.LayoutParams(0, 48, 1f))
        controls.addView(speed, LinearLayout.LayoutParams(0, 48, 1f))
        controller.addView(seek)
        controller.addView(time)
        controller.addView(errorLabel)
        controller.addView(controls)
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
            addView(player, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(controller, LinearLayout.LayoutParams(-1, -2))
        }
        val dialog = AlertDialog.Builder(this).setTitle(file.name).setView(body)
            .setPositiveButton("Close", null).create()
        activeVideoDialog = dialog
        activeVideoPlayer = player
        activeVideoMediaPlayer = null
        activeVideoSeekBar = seek
        activeVideoPlayButton = play
        activeVideoErrorLabel = errorLabel

        fun formatTime(milliseconds: Int): String {
            val safe = milliseconds.coerceAtLeast(0)
            return "${safe / 60000}:${(safe / 1000 % 60).toString().padStart(2, '0')}"
        }
        val updateRunnable = object : Runnable {
            override fun run() {
                if (!dialog.isShowing) return
                val duration = player.duration.coerceAtLeast(0)
                val position = player.currentPosition.coerceIn(0, duration.coerceAtLeast(0))
                if (wasPrepared) {
                    if (seek.max != duration) seek.max = duration
                    seek.progress = position
                    time.text = "${formatTime(position)} / ${formatTime(duration)}"
                }
                seek.postDelayed(this, 350)
            }
        }
        play.setOnClickListener {
            if (player.isPlaying || activeVideoPlaybackRequested) {
                activeVideoPlaybackRequested = false
                player.pause()
                play.text = "Play"
            } else if (wasPrepared) {
                activeVideoPlaybackRequested = true
                player.start()
                play.text = "Pause"
                seek.removeCallbacks(updateRunnable)
                seek.post(updateRunnable)
            }
        }
        back.setOnClickListener {
            if (wasPrepared) player.seekTo((player.currentPosition - 10_000).coerceAtLeast(0))
        }
        forward.setOnClickListener {
            if (wasPrepared) player.seekTo((player.currentPosition + 10_000).coerceAtMost(player.duration.coerceAtLeast(0)))
        }
        speed.setOnClickListener {
            speedIndex = (speedIndex + 1) % speeds.size
            try {
                val selectedSpeed = speeds[speedIndex]
                mediaPlayer?.let { mp ->
                    if (android.os.Build.VERSION.SDK_INT >= 23) {
                        mp.playbackParams = PlaybackParams().setSpeed(selectedSpeed)
                    } else {
                        throw UnsupportedOperationException("Playback speed requires Android 6.0 or later.")
                    }
                }
                speed.text = "${speeds[speedIndex]}×"
            } catch (_: Exception) {
                speedIndex = 2
                speed.text = "1.0×"
                toast("Playback speed is not supported by this video.")
            }
        }
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) time.text = "${formatTime(progress)} / ${formatTime(player.duration)}"
            }
            override fun onStartTrackingTouch(sb: SeekBar?) = Unit
            override fun onStopTrackingTouch(sb: SeekBar?) {
                if (wasPrepared) player.seekTo(sb?.progress ?: 0)
            }
        })
        val doubleTap = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            // GestureDetector otherwise returns false for ACTION_DOWN by default.
            // A View.OnTouchListener that returns false there may stop receiving the
            // remaining events, making double-tap seeking unreliable across Android versions.
            override fun onDown(e: MotionEvent): Boolean = true

            override fun onDoubleTap(e: MotionEvent): Boolean {
                if (!wasPrepared) return true
                if (e.x < player.width / 2f) {
                    player.seekTo((player.currentPosition - 10_000).coerceAtLeast(0))
                } else {
                    player.seekTo((player.currentPosition + 10_000).coerceAtMost(player.duration.coerceAtLeast(0)))
                }
                return true
            }
        })
        player.setOnTouchListener { _, event ->
            doubleTap.onTouchEvent(event)
            true
        }
        player.setOnErrorListener { _, _, _ ->
            wasPrepared = false
            errorLabel.visibility = View.VISIBLE
            play.isEnabled = false
            speed.isEnabled = false
            seek.isEnabled = false
            time.text = "Unable to play this video"
            true
        }
        player.setVideoURI(Uri.fromFile(file))
        player.setOnPreparedListener { mp ->
            mediaPlayer = mp
            activeVideoMediaPlayer = mp
            wasPrepared = true
            seek.max = player.duration.coerceAtLeast(0)
            seek.progress = 0
            time.text = "${formatTime(0)} / ${formatTime(player.duration)}"
            activeVideoPlaybackRequested = true
            mp.start()
            play.text = "Pause"
            seek.removeCallbacks(updateRunnable)
            seek.post(updateRunnable)
        }
        dialog.setOnDismissListener {
            resumeVideoOnForeground = false
            activeVideoPlaybackRequested = false
            seek.removeCallbacks(updateRunnable)
            player.stopPlayback()
            if (activeVideoDialog === dialog) {
                activeVideoDialog = null
                activeVideoPlayer = null
                activeVideoMediaPlayer = null
                activeVideoSeekBar = null
                activeVideoPlayButton = null
                activeVideoErrorLabel = null
            }
        }
        dialog.show()
        dialog.window?.setLayout(-1, (resources.displayMetrics.heightPixels * 0.88f).toInt())
    }

    private fun navigate(raw: String) {
        val value = raw.trim()
        if (value.isEmpty()) return
        val target = when {
            value.startsWith("https://") || value.startsWith("http://") -> value
            value.contains(".") && !value.contains(" ") -> "https://$value"
            else -> "https://www.google.com/search?q=" + android.net.Uri.encode(value)
        }
        mainFrameLoadFailed = false
        failedMainFrameUrl = null
        requestedMainFrameUrl = target
        status.text = "Loading…"
        webView.loadUrl(target)
        recordingWebView?.loadUrl(target)
    }

    private fun showSnapOptions() {
        val options = arrayOf("Visible webpage area", "Full website · split into screenshots")
        AlertDialog.Builder(this)
            .setTitle("Take a snapshot")
            .setItems(options) { _, which -> chooseSnapshotResolution(which == 1) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun setCaptureResolution(baseWidth: Int) {
        if (displayMode == "Mobile") {
            val sourceWidth = webView.width.coerceAtLeast(1)
            val sourceHeight = webView.height.coerceAtLeast(1)
            chosenWidth = if (baseWidth >= 1920) 1080 else 720
            chosenHeight = (chosenWidth.toFloat() * sourceHeight / sourceWidth)
                .toInt().coerceAtLeast(1)
        } else {
            chosenWidth = baseWidth
            chosenHeight = if (baseWidth >= 1920) 1080 else 720
        }
    }

    private fun chooseSnapshotResolution(fullPage: Boolean) {
        val choices = if (displayMode == "Mobile")
            arrayOf("HD · mobile portrait", "Full HD · mobile portrait")
        else arrayOf("1280 × 720 (HD)", "1920 × 1080 (Full HD)")
        AlertDialog.Builder(this)
            .setTitle("Snapshot output resolution")
            .setItems(choices) { _, which ->
                setCaptureResolution(if (which == 0) 1280 else 1920)
                if (fullPage) saveFullPageSnapshot() else saveViewportSnapshot()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun outputDirectory(kind: String): File {
        val base = getExternalFilesDir(if (kind == "video") Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES)
            ?: filesDir
        return File(base, "Snapshots").apply { mkdirs() }
    }

    private fun fileName(ext: String): String {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        return "snapshots-$stamp.$ext"
    }

    // Capture the composited WebView surface on every supported Android version.
    // View.draw(Canvas) can return incomplete/blank frames on newer hardware-accelerated
    // WebViews too, especially after rapid full-page scrolling in emulator/device GPUs.
    private fun captureWebViewBitmap(onCaptured: (Bitmap?) -> Unit) {
        if (webView.width <= 0 || webView.height <= 0) {
            onCaptured(null)
            return
        }
        val bitmap = Bitmap.createBitmap(webView.width, webView.height, Bitmap.Config.ARGB_8888)
        val location = IntArray(2)
        webView.getLocationInWindow(location)
        val source = Rect(
            location[0], location[1],
            location[0] + webView.width, location[1] + webView.height
        )
        PixelCopy.request(window, source, bitmap, { result ->
            if (result == PixelCopy.SUCCESS) onCaptured(bitmap)
            else {
                bitmap.recycle()
                onCaptured(null)
            }
        }, Handler(Looper.getMainLooper()))
    }

    private fun saveViewportSnapshot() {
        if (webView.width <= 0 || webView.height <= 0) {
            toast("Open a webpage before taking a snapshot.")
            return
        }
        status.text = "Capturing webpage…"
        captureWebViewBitmap { pageBitmap ->
            if (pageBitmap == null) {
                status.text = "Snapshot failed"
                toast("Could not capture the webpage. Try again.")
                return@captureWebViewBitmap
            }
            try {
                val bitmap = Bitmap.createBitmap(chosenWidth, chosenHeight, Bitmap.Config.ARGB_8888)
                try {
                    val canvas = Canvas(bitmap)
                    canvas.drawColor(Color.WHITE)
                    val scale = minOf(chosenWidth.toFloat() / webView.width, chosenHeight.toFloat() / webView.height)
                    canvas.save()
                    canvas.translate((chosenWidth - webView.width * scale) / 2f, (chosenHeight - webView.height * scale) / 2f)
                    canvas.scale(scale, scale)
                    canvas.drawBitmap(pageBitmap, 0f, 0f, null)
                    canvas.restore()
                    saveBitmap(bitmap)
                } finally {
                    bitmap.recycle()
                }
            } finally {
                pageBitmap.recycle()
            }
        }
    }

    private fun saveFullPageSnapshot() {
        if (webView.width <= 0 || webView.height <= 0 || webView.url.isNullOrBlank()) {
            toast("Open a webpage before taking a snapshot.")
            return
        }

        status.text = "Measuring webpage…"
        val measureScript = """
            (function() {
                var root = document.scrollingElement || document.documentElement;
                var body = document.body;
                return {
                    height: Math.max(root ? root.scrollHeight : 0, body ? body.scrollHeight : 0,
                        document.documentElement ? document.documentElement.offsetHeight : 0),
                    viewportHeight: window.innerHeight || (root ? root.clientHeight : 0),
                    scrollY: window.scrollY || (root ? root.scrollTop : 0)
                };
            })();
        """.trimIndent()

        webView.evaluateJavascript(measureScript) { raw ->
            var oldScrollY = 0
            try {
                val info = org.json.JSONObject(raw ?: "{}")
                val cssHeight = info.optInt("height", 0)
                val cssViewportHeight = info.optInt("viewportHeight", 0)
                oldScrollY = info.optInt("scrollY", 0)
                if (cssHeight <= 0 || cssViewportHeight <= 0) {
                    throw IllegalStateException("The webpage dimensions are unavailable.")
                }

                val maxScrollY = (cssHeight - cssViewportHeight).coerceAtLeast(0)
                val count = kotlin.math.ceil(cssHeight.toDouble() / cssViewportHeight)
                    .toInt().coerceAtLeast(1)
                val base = "snapshots-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
                var index = 0
                var saved = 0
                var finished = false

                fun finish(message: String, success: Boolean) {
                    if (finished) return
                    finished = true
                    webView.evaluateJavascript("window.scrollTo(0, $oldScrollY)", null)
                    status.text = message
                    if (success) toast("Full-page capture saved as $saved images")
                    else toast(message)
                }

                fun captureNext() {
                    if (index >= count) {
                        finish("Saved $saved full-page screenshots", true)
                        return
                    }

                    // Scroll in CSS pixels, then wait for the browser compositor to paint the new viewport.
                    val targetY = (index * cssViewportHeight).coerceAtMost(maxScrollY)
                    val scrollScript = """
                        (function() {
                            window.scrollTo(0, $targetY);
                            if (document.scrollingElement) document.scrollingElement.scrollTop = $targetY;
                            true;
                        })();
                    """.trimIndent()

                    webView.evaluateJavascript(scrollScript) {
                        webView.postDelayed({
                            webView.evaluateJavascript(
                                "(function(){return window.scrollY || (document.scrollingElement ? document.scrollingElement.scrollTop : 0);})()"
                            ) { scrollRaw ->
                                try {
                                    val actualY = scrollRaw?.trim('"')?.toDoubleOrNull()?.toInt() ?: 0
                                    if (targetY > 0 && kotlin.math.abs(actualY - targetY) > 8) {
                                        throw IllegalStateException("The webpage did not scroll to segment ${index + 1}.")
                                    }
                                    // Wait until WebView has committed the scrolled DOM state to its
                                    // visual compositor. A fixed delay alone is not sufficient on
                                    // Android 9: PixelCopy can otherwise return a successful but
                                    // stale/white frame for CSS backgrounds and later segments.
                                    webView.postInvalidateOnAnimation()
                                    webView.postVisualStateCallback(
                                        index.toLong() + 1L,
                                        object : WebView.VisualStateCallback() {
                                            override fun onComplete(requestId: Long) {
                                                webView.postDelayed({
                                            try {
                                                val scale = minOf(
                                                    chosenWidth.toFloat() / webView.width,
                                                    chosenHeight.toFloat() / webView.height
                                                )
                                            // The final scroll position is clamped to maxScrollY. When
                                            // the document height is not an exact viewport multiple,
                                            // that makes the last viewport overlap the previous one.
                                            // Crop that duplicated top portion so the exported
                                            // segments form a continuous, non-overlapping sequence.
                                            val overlapCss = if (index == count - 1)
                                                (index * cssViewportHeight - targetY).coerceAtLeast(0)
                                            else 0
                                            val overlapPixels = (overlapCss.toFloat() *
                                                webView.height / cssViewportHeight * scale)
                                                .toInt().coerceIn(0, chosenHeight - 1)
                                            val outputHeight = (chosenHeight - overlapPixels).coerceAtLeast(1)
                                            captureWebViewBitmap { pageBitmap ->
                                                if (pageBitmap == null) {
                                                    finish("Full-page capture failed: WebView pixels unavailable.", false)
                                                    return@captureWebViewBitmap
                                                }
                                                try {
                                                    val bitmap = Bitmap.createBitmap(chosenWidth, outputHeight, Bitmap.Config.ARGB_8888)
                                                    try {
                                                        val canvas = Canvas(bitmap)
                                                        canvas.drawColor(Color.WHITE)
                                                        canvas.save()
                                                        canvas.translate(
                                                            (chosenWidth - webView.width * scale) / 2f,
                                                            (chosenHeight - webView.height * scale) / 2f - overlapPixels
                                                        )
                                                        canvas.scale(scale, scale)
                                                        canvas.drawBitmap(pageBitmap, 0f, 0f, null)
                                                        canvas.restore()

                                                        val file = File(
                                                            outputDirectory("image"),
                                                            "$base-part-${(index + 1).toString().padStart(3, '0')}.png"
                                                        )
                                                        FileOutputStream(file).use {
                                                            if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) {
                                                                throw IllegalStateException("Could not encode screenshot segment.")
                                                            }
                                                        }
                                                        saved++
                                                    } finally {
                                                        bitmap.recycle()
                                                    }
                                                } catch (error: Exception) {
                                                    finish("Full-page capture stopped: ${error.message}", false)
                                                    return@captureWebViewBitmap
                                                } finally {
                                                    pageBitmap.recycle()
                                                }
                                                index++
                                                status.text = "Capturing webpage · $index/$count"
                                                captureNext()
                                            }
                                        } catch (error: Exception) {
                                            finish("Full-page capture stopped: ${error.message}", false)
                                            }
                                                }, 90)
                                            }
                                        }
                                    )
                                } catch (error: Exception) {
                                    finish("Full-page capture stopped: ${error.message}", false)
                                }
                            }
                        }, 550)
                    }
                }

                status.text = "Capturing webpage · 0/$count"
                captureNext()
            } catch (error: Exception) {
                webView.evaluateJavascript("window.scrollTo(0, $oldScrollY)", null)
                status.text = "Full-page capture failed"
                toast("Could not measure the webpage. Try a visible-area snapshot.")
            }
        }
    }

    private fun saveBitmap(bitmap: Bitmap) {
        try {
            val file = File(outputDirectory("image"), fileName("png"))
            FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
            status.text = "Saved snapshot: ${file.name}"
            toast("Snapshot saved")
        } catch (error: Exception) {
            toast("Snapshot failed: ${error.message}")
        }
    }

    private fun chooseResolutionAndStart() {
        if (webView.url.isNullOrBlank()) {
            toast("Open a webpage before recording.")
            return
        }
        val choices = if (displayMode == "Mobile")
            arrayOf("HD · mobile portrait", "Full HD · mobile portrait")
        else arrayOf("HD · 1280 × 720", "Full HD · 1920 × 1080")
        AlertDialog.Builder(this)
            .setTitle("Website recording quality")
            .setItems(choices) { _, which ->
                setCaptureResolution(if (which == 0) 1280 else 1920)
                startWebpageRecording()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    /**
     * Records a private Presentation display containing a second WebView.
     * The virtual display is connected only to MediaRecorder's surface: it never
     * mirrors the phone display or captures Snapshots controls/system UI.
     */
    @Suppress("DEPRECATION") // MediaRecorder(Context) is API 31+; keep the Android 9–10 fallback.
    private fun startWebpageRecording() {
        if (recording || virtualDisplay != null) return
        val sourceUrl = webView.url ?: return
        try {
            val output = File(outputDirectory("video"), fileName("mp4"))
            recordingFile = output
            val mediaRecorder = if (android.os.Build.VERSION.SDK_INT >= 31) MediaRecorder(this) else MediaRecorder()
            recorder = mediaRecorder
            mediaRecorder.setVideoSource(MediaRecorder.VideoSource.SURFACE)
            mediaRecorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            mediaRecorder.setOutputFile(output.absolutePath)
            mediaRecorder.setVideoEncoder(MediaRecorder.VideoEncoder.H264)
            mediaRecorder.setVideoSize(chosenWidth, chosenHeight)
            mediaRecorder.setVideoFrameRate(30)
            // Keep H.264 encoding sustainable while retaining the selected pixel dimensions.
            mediaRecorder.setVideoEncodingBitRate(if (chosenWidth >= 1920) 5_000_000 else 2_500_000)
            mediaRecorder.prepare()

            val displayManager = getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
            val cssViewportWidth = if (displayMode == "Desktop") 1366 else
                (webView.width / resources.displayMetrics.density).toInt().coerceAtLeast(320)
            // Match the virtual display's aspect ratio to the selected webpage viewport.
            // Mobile output height is derived from the actual WebView bounds, so the
            // recording remains portrait instead of being letterboxed into landscape.
            val recordingDensityDpi = ((chosenWidth * 160f / cssViewportWidth).toInt() - 1).coerceIn(72, 640)
            virtualDisplay = displayManager.createVirtualDisplay(
                "Snapshots-Webpage-Recording",
                chosenWidth,
                chosenHeight,
                recordingDensityDpi,
                mediaRecorder.surface,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION
            ) ?: throw IllegalStateException("Android could not create the private recording display.")

            val display = virtualDisplay?.display
                ?: throw IllegalStateException("The private recording display is unavailable.")
            val capturePresentation = object : android.app.Presentation(this, display) {
                override fun onCreate(savedInstanceState: Bundle?) {
                    super.onCreate(savedInstanceState)
                    val captureBrowser = WebView(this@MainActivity).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.loadsImagesAutomatically = true
                        settings.useWideViewPort = true
                        settings.loadWithOverviewMode = false
                        settings.userAgentString = webView.settings.userAgentString
                        settings.cacheMode = android.webkit.WebSettings.LOAD_DEFAULT
                        webViewClient = object : WebViewClient() {
                            override fun onPageFinished(view: WebView?, url: String?) {
                                view?.let { page ->
                                    enforceViewportForMode(page) {
                                        // Keep the private WebView compositor producing frames even when
                                        // the webpage itself is visually static. The transparent,
                                        // sub-pixel transform pulse does not alter captured page pixels.
                                        page.evaluateJavascript(
                                            "(function(){if(document.getElementById('snapshots-capture-pulse'))return;" +
                                                "var style=document.createElement('style');" +
                                                "style.textContent='@keyframes snapshotsCapturePulse{from{transform:translate3d(0,0,0)}to{transform:translate3d(.01px,0,0)}}';" +
                                                "document.documentElement.appendChild(style);" +
                                                "var pulse=document.createElement('div');pulse.id='snapshots-capture-pulse';" +
                                                "pulse.style.cssText='position:fixed;left:0;top:0;width:1px;height:1px;opacity:0;pointer-events:none;z-index:-1;will-change:transform;animation:snapshotsCapturePulse 33ms steps(2,end) infinite';" +
                                                "document.documentElement.appendChild(pulse);})();",
                                            null
                                        )
                                        status.post { status.text = "Recording webpage · ${chosenWidth} × ${chosenHeight}" }
                                    }
                                }
                            }
                        }
                        webChromeClient = WebChromeClient()
                        setBackgroundColor(Color.WHITE)
                    }
                    recordingWebView = captureBrowser
                    setContentView(captureBrowser)
                    captureBrowser.loadUrl(sourceUrl)
                }
            }
            recordingPresentation = capturePresentation
            capturePresentation.show()
            mediaRecorder.start()
            recording = true
            startRecordingFrameRefresh()
            recordButton.text = "Stop"
            bottomRecordButton.text = "Stop"
            status.text = "Recording webpage · ${chosenWidth} × ${chosenHeight}"
            toast("Website-only recording started. Phone controls are not included.")
        } catch (error: Exception) {
            cleanupRecording()
            recordingFile?.delete()
            recordingFile = null
            toast("Could not start website recording: ${error.message}")
        }
    }

    private fun stopRecording() {
        val output = recordingFile
        var saved = false
        try {
            recorder?.stop()
            saved = output?.exists() == true && (output?.length() ?: 0L) > 1024L
        } catch (error: Exception) {
            toast("Recording was too short or could not be finalized.")
        } finally {
            cleanupRecording()
        }
        if (saved && output != null) {
            status.text = "Saved video: ${output.name}"
            toast("Website recording saved")
        } else {
            output?.delete()
            toast("No usable recording was saved. Record for at least a few seconds.")
        }
    }

    private fun startRecordingFrameRefresh() {
        stopRecordingFrameRefresh()
        val target = recordingWebView ?: return
        val choreographer = Choreographer.getInstance()
        val callback = object : Choreographer.FrameCallback {
            private var lastInvalidationNanos = 0L

            override fun doFrame(frameTimeNanos: Long) {
                if (!recording || recordingWebView !== target) return
                // Virtual-display composition can drop a portion of requested frames,
                // particularly on newer emulator graphics stacks. Refresh at 30 fps so
                // the encoder still receives a stable 15+ fps after compositor drops.
                // A lower HD bitrate reduces H.264 pressure without changing output size.
                val frameIntervalNanos = 1_000_000_000L / 30L
                if (lastInvalidationNanos == 0L ||
                    frameTimeNanos - lastInvalidationNanos >= frameIntervalNanos) {
                    lastInvalidationNanos = frameTimeNanos
                    // This WebView is hosted on a Presentation backed by a virtual display.
                    // postInvalidateOnAnimation schedules against the primary display's
                    // frame clock, which can defer or coalesce invalidations on newer Android
                    // releases. Request a normal invalidation here; the 30 fps gate above
                    // still caps rendering work at the encoder's configured frame rate.
                    target.invalidate()
                }
                choreographer.postFrameCallback(this)
            }
        }
        recordingFrameCallback = callback
        choreographer.postFrameCallback(callback)
    }

    private fun stopRecordingFrameRefresh() {
        val callback = recordingFrameCallback ?: return
        Choreographer.getInstance().removeFrameCallback(callback)
        recordingFrameCallback = null
    }

    private fun cleanupRecording() {
        stopRecordingFrameRefresh()
        try { recordingPresentation?.dismiss() } catch (_: Exception) {}
        try { recordingWebView?.stopLoading(); recordingWebView?.destroy() } catch (_: Exception) {}
        try { virtualDisplay?.release() } catch (_: Exception) {}
        try { recorder?.reset(); recorder?.release() } catch (_: Exception) {}
        recordingPresentation = null
        recordingWebView = null
        virtualDisplay = null
        recorder = null
        recording = false
        if (::recordButton.isInitialized) recordButton.text = "Record"
        if (::bottomRecordButton.isInitialized) bottomRecordButton.text = "Record"
    }

    private fun pageBackground() = if (darkTheme) 0xFF111111.toInt() else Color.WHITE
    private fun surfaceColor() = if (darkTheme) 0xFF252525.toInt() else 0xFFF5F5F5.toInt()
    private fun primaryText() = if (darkTheme) Color.WHITE else 0xFF171717.toInt()
    private fun secondaryText() = if (darkTheme) 0xFFBBBBBB.toInt() else 0xFF666666.toInt()
    private fun goldColor() = 0xFFC5A04A.toInt()
    private fun dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()

    private fun textLine(value: String, size: Float = 15f, bold: Boolean = false) = TextView(this).apply {
        text = value; textSize = size; setTextColor(primaryText()); if (bold) typeface = android.graphics.Typeface.DEFAULT_BOLD
        setPadding(0, dp(6), 0, dp(6))
    }
    private fun roundedSurface(fill: Int, radiusDp: Int, stroke: Int = fill): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusDp * resources.displayMetrics.density
            setColor(fill)
            setStroke((1 * resources.displayMetrics.density).toInt().coerceAtLeast(1), stroke)
        }

    private fun appButton(label: String, primary: Boolean = false, action: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        textSize = 14f
        letterSpacing = 0.015f
        typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
        setTextColor(if (primary) Color.BLACK else primaryText())
        background = roundedSurface(
            if (primary) goldColor() else surfaceColor(),
            14,
            if (primary) goldColor() else if (darkTheme) 0xFF414141.toInt() else 0xFFE4DCCB.toInt()
        )
        elevation = 2f * resources.displayMetrics.density
        minHeight = dp(48)
        setPadding(dp(16), dp(8), dp(16), dp(8))
        setOnClickListener { action() }
    }
    private fun showHome() {
        currentPage = "home"
        val metrics = resources.displayMetrics
        val widthDp = (metrics.widthPixels / metrics.density).toInt()
        val compact = widthDp < 380
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(12))
            setBackgroundColor(pageBackground())
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(appButton("☰") { showNavigation() }, LinearLayout.LayoutParams(dp(42), dp(44)))
        val logo = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            try { assets.open("snapshots-icon.webp").use { setImageBitmap(BitmapFactory.decodeStream(it)) } } catch (_: Exception) {}
        }
        header.addView(logo, LinearLayout.LayoutParams(dp(34), dp(34)))
        header.addView(textLine("SNAPSHOTS", if (compact) 15f else 17f, true), LinearLayout.LayoutParams(0, -2, 1f))
        val christoLogo = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            try { assets.open("christoway-logo.webp").use { setImageBitmap(BitmapFactory.decodeStream(it)) } } catch (_: Exception) {}
        }
        header.addView(christoLogo, LinearLayout.LayoutParams(dp(48), dp(30)))
        header.addView(appButton(if (darkTheme) "Light" else "Dark") { toggleTheme() },
            LinearLayout.LayoutParams(dp(76), dp(44)).apply { leftMargin = dp(6) })
        page.addView(header)

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(if (compact) 28 else 38), 0, dp(24))
        }
        content.addView(textLine("Capture the web.", if (compact) 29f else 33f, true))
        content.addView(textLine("Your way.", if (compact) 29f else 33f, true).apply {
            setTextColor(goldColor())
        })
        content.addView(textLine(
            "Browse websites, take high-quality snapshots and record website walkthroughs in one place.",
            if (compact) 16f else 17f
        ).apply {
            setTextColor(secondaryText())
            setPadding(0, dp(12), 0, dp(20))
        })
        content.addView(appButton("Open Browser  →", true) { openBrowser() },
            LinearLayout.LayoutParams(-1, dp(52)))
        content.addView(View(this), LinearLayout.LayoutParams(1, dp(28)))
        content.addView(textLine("A SIMPLE WORKSPACE FOR WEBSITE CAPTURE", 11f, true).apply {
            setTextColor(goldColor())
        })
        content.addView(textLine("Browse. Capture. Keep.", 21f, true))
        content.addView(textLine(
            "Choose a display mode, capture a webpage or record your browsing session. Your saved captures stay together in one library.",
            15f
        ).apply {
            setTextColor(secondaryText())
            setPadding(0, dp(2), 0, dp(8))
        })

        val scroll = android.widget.ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
            addView(content, android.widget.FrameLayout.LayoutParams(-1, -2))
        }
        page.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        page.addView(textLine("A Christo Way product", 13f).apply {
            gravity = Gravity.CENTER
            setTextColor(secondaryText())
            setPadding(0, dp(8), 0, dp(4))
        })
        setContentView(page)
    }
    private fun openBrowser() {
        currentPage = "browser"; setContentView(browserRoot)
        if (webView.url.isNullOrBlank()) { address.setText(""); status.text = "Enter a website address to begin" }
    }
    private fun showNavigation() {
        val drawer = android.app.Dialog(this)
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(22, 28, 18, 20)
            setBackgroundColor(pageBackground())
        }
        val heading = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val mark = ImageView(this)
        try { assets.open("snapshots-icon.webp").use { mark.setImageBitmap(BitmapFactory.decodeStream(it)) } } catch (_: Exception) {}
        heading.addView(mark, LinearLayout.LayoutParams(46, 46))
        val brand = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(12, 0, 0, 0) }
        brand.addView(textLine("SNAPSHOTS", 17f, true))
        brand.addView(textLine("CHRISTO WAY", 10f).apply { setTextColor(goldColor()) })
        heading.addView(brand)
        panel.addView(heading)
        panel.addView(View(this), LinearLayout.LayoutParams(1, 24))
        panel.addView(View(this).apply { setBackgroundColor(if (darkTheme) 0xFF393939.toInt() else 0xFFE8E4DA.toInt()) },
            LinearLayout.LayoutParams(-1, 1))
        panel.addView(View(this), LinearLayout.LayoutParams(1, 14))

        val destinations = listOf(
            Triple("Home", "Your Snapshots starting point", "home"),
            Triple("Browser", "Browse and capture websites", "browser"),
            Triple("Captures", "Your saved images and videos", "captures"),
            Triple("Settings", "Appearance and app preferences", "settings"),
            Triple("FAQ", "Answers about using Snapshots", "faq"),
            Triple("About", "About this product", "about"),
            Triple("Support", "Help and support information", "support")
        )
        destinations.forEachIndexed { index, item ->
            val entry = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(14, 10, 10, 10)
                setBackgroundColor(if (currentPage == item.third) surfaceColor() else Color.TRANSPARENT)
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    drawer.dismiss()
                    when (item.third) {
                        "home" -> showHome()
                        "browser" -> openBrowser()
                        "captures" -> { openBrowser(); showCaptureLibrary() }
                        "settings" -> showSettings()
                        "faq" -> showInfo("FAQ")
                        "about" -> showInfo("About")
                        else -> showInfo("Support")
                    }
                }
            }
            entry.addView(textLine(item.first, 16f, true))
            entry.addView(textLine(item.second, 11f).apply { setTextColor(secondaryText()) })
            panel.addView(entry, LinearLayout.LayoutParams(-1, 66))
        }
        panel.addView(View(this), LinearLayout.LayoutParams(1, 0, 1f))
        panel.addView(textLine("A Christo Way product", 11f).apply { setTextColor(secondaryText()) })
        drawer.setContentView(panel)
        drawer.setCancelable(true)
        drawer.window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            attributes = attributes.apply {
                width = (resources.displayMetrics.widthPixels * 0.82f).toInt()
                height = WindowManager.LayoutParams.MATCH_PARENT
                gravity = Gravity.LEFT or Gravity.TOP
                dimAmount = 0.48f
            }
        }
        drawer.show()
        drawer.window?.setLayout((resources.displayMetrics.widthPixels * 0.82f).toInt(), WindowManager.LayoutParams.MATCH_PARENT)
    }
    private fun infoPage(title: String): LinearLayout {
        val p = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(22, 20, 22, 24); setBackgroundColor(pageBackground()) }
        p.addView(appButton("← Back") { showHome() }, LinearLayout.LayoutParams(-2, 46))
        p.addView(textLine(title, 28f, true)); return p
    }
    private fun showSettings() {
        currentPage = "settings"
        val p = infoPage("Settings")
        p.addView(textLine("Appearance", 17f, true))
        p.addView(textLine("Choose the theme used throughout Snapshots.", 14f).apply { setTextColor(secondaryText()) })
        val themePreference = getSharedPreferences("snapshots", MODE_PRIVATE).getString("theme", "system") ?: "system"
        val themeLabel = when (themePreference) { "dark" -> "Dark"; "light" -> "Light"; else -> "System default" }
        p.addView(appButton("Change theme  ·  " + themeLabel) {
            val opts = arrayOf("Light", "Dark", "System default")
            AlertDialog.Builder(this).setTitle("Appearance").setItems(opts) { _, which ->
                val selected = when (which) { 1 -> "dark"; 2 -> "system"; else -> "light" }
                getSharedPreferences("snapshots", MODE_PRIVATE).edit().putString("theme", selected).apply()
                val systemDark = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
                darkTheme = when (selected) { "dark" -> true; "light" -> false; else -> systemDark }
                showSettings()
            }.show()
        }, LinearLayout.LayoutParams(-1, 52))
        p.addView(textLine("Recording", 17f, true))
        p.addView(textLine("Choose HD or Full HD when starting a recording. Independent webpage rendering and recording resolution are still being developed.", 14f).apply { setTextColor(secondaryText()) })
        setContentView(p)
    }
    private fun showInfo(title: String) {
        currentPage = title.lowercase()
        val p = infoPage(title)
        val content = when (title) {
            "FAQ" -> listOf(
                "What is Snapshots?" to "A browser and website-capture app by Christo Way.",
                "Can I capture a full webpage?" to "Choose Snap, then Full webpage. This feature is experimental and may not work on every long or dynamically loaded page.",
                "Can I choose Mobile and Desktop?" to "Yes. Choose a mode in the browser. Rendering accuracy is still being tested.",
                "Where are my captures saved?" to "Open Captures from the browser toolbar to view saved images and MP4 videos.",
                "Does recording capture my phone screen?" to "No. Snapshots records a webpage inside a private app-owned display. Phone controls, notifications and system UI are not mirrored."
            )
            "About" -> listOf("About Snapshots" to "Snapshots is a website browser and capture tool developed by Christo Way. It brings webpage browsing, snapshots and video recordings into one focused Android app. This Android build is an early proof of concept.")
            else -> listOf("Snapshots Support" to "Support contact details will be published before the public release. For now, consult the FAQ and include your Android version and steps to reproduce when reporting an issue.")
        }
        content.forEach { (q,a) -> p.addView(textLine(q, 16f, true)); p.addView(textLine(a, 14f).apply { setTextColor(secondaryText()) }) }
        setContentView(p)
    }
    private fun toggleTheme() {
        darkTheme = !darkTheme
        getSharedPreferences("snapshots", MODE_PRIVATE).edit().putString("theme", if (darkTheme) "dark" else "light").apply()
        if (currentPage == "browser") { applyThemeToBrowser(); setContentView(browserRoot) } else if (currentPage == "settings") showSettings() else showHome()
    }
    private fun applyThemeToBrowser() {
        browserRoot.setBackgroundColor(pageBackground()); toolbar.setBackgroundColor(pageBackground())
        pageFrame?.setBackgroundColor(pageBackground()); status.setTextColor(secondaryText())
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    override fun onPause() {
        val player = activeVideoPlayer
        if (player != null && (player.isPlaying || activeVideoPlaybackRequested)) {
            // Preserve playback intent even if Android has already paused the underlying
            // MediaPlayer as part of its background transition.
            resumeVideoOnForeground = true
            activeVideoPlaybackRequested = true
            if (player.isPlaying) player.pause()
            activeVideoPlayButton?.text = "Play"
        }
        super.onPause()
    }

    private fun resumeVideoWhenReady(player: VideoView, dialog: AlertDialog, attempt: Int = 0) {
        if (!resumeVideoOnForeground || activeVideoPlayer !== player || !dialog.isShowing ||
            isFinishing || (android.os.Build.VERSION.SDK_INT >= 17 && isDestroyed)) {
            return
        }
        if (player.isPlaying) {
            resumeVideoOnForeground = false
            activeVideoPlaybackRequested = true
            activeVideoPlayButton?.text = "Pause"
            return
        }
        try {
            // VideoView.start() remembers the request if its surface/player is not ready yet.
            player.start()
        } catch (_: IllegalStateException) {
            // A transient surface transition can make start unavailable; retry below.
        } catch (_: Exception) {
            // Retry while the same viewer remains active.
        }
        if (attempt < 20) {
            player.postDelayed({ resumeVideoWhenReady(player, dialog, attempt + 1) }, 250L)
        } else if (player.isPlaying) {
            resumeVideoOnForeground = false
            activeVideoPlaybackRequested = true
            activeVideoPlayButton?.text = "Pause"
        }
    }

    override fun onResume() {
        super.onResume()
        if (resumeVideoOnForeground) {
            val player = activeVideoPlayer
            val dialog = activeVideoDialog
            if (player != null && dialog?.isShowing == true) {
                player.post { resumeVideoWhenReady(player, dialog) }
            } else {
                resumeVideoOnForeground = false
                activeVideoPlaybackRequested = false
            }
        }
    }

    @Deprecated("Handled through the Activity back navigation callback")
    override fun onBackPressed() {
        if (recording) {
            stopRecording()
            return
        }
        when (currentPage) {
            "browser" -> if (webView.canGoBack()) webView.goBack() else showHome()
            "home" -> finish()
            else -> showHome()
        }
    }

    override fun onDestroy() {
        if (recording) stopRecording() else if (recorder != null || virtualDisplay != null) cleanupRecording()
        if (::webView.isInitialized) webView.destroy()
        super.onDestroy()
    }
}
