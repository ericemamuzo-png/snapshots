package way.christo.snapshots.poc

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.webkit.WebView
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** Executes only the small set of UI actions explicitly enabled in the router. */
internal class DebugMainActivityHandler(
    private val activityProvider: () -> MainActivity?,
    private val artifactUploader: (File) -> JSONObject
) : DebugCommandRouter.Handler {
    override fun execute(command: String, args: JSONObject): JSONObject {
        val activity = activityProvider() ?: throw IllegalStateException("Snapshots browser activity is not available.")
        val result = AtomicReference<JSONObject>()
        val failure = AtomicReference<Exception>()
        val latch = CountDownLatch(1)
        Handler(Looper.getMainLooper()).post {
            try {
                result.set(executeOnMain(activity, command, args))
            } catch (error: Exception) {
                failure.set(error)
            } finally {
                latch.countDown()
            }
        }
        if (!latch.await(8, TimeUnit.SECONDS)) throw IllegalStateException("The app did not respond to the test command in time.")
        failure.get()?.let { throw it }
        val output = result.get() ?: JSONObject()
        if (command == "capture.viewport") {
            val localPath = output.optString("local_path")
            if (localPath.isBlank()) throw IllegalStateException("The snapshot was not saved.")
            val artifact = artifactUploader(File(localPath))
            output.remove("local_path")
            output.put("artifact", artifact)
        }
        return output
    }

    private fun executeOnMain(activity: MainActivity, command: String, args: JSONObject): JSONObject {
        val webView = field(activity, "webView") as WebView
        return when (command) {
            "device.status" -> JSONObject()
                .put("android_version", android.os.Build.VERSION.RELEASE)
                .put("app_version", activity.packageManager.getPackageInfo(activity.packageName, 0).versionName ?: "unknown")
                .put("screen", field(activity, "currentPage"))
                .put("viewport", field(activity, "displayMode"))
                .put("url", webView.url ?: "")
                .put("title", webView.title ?: "")
                .put("loading_progress", webView.progress)
            "app.navigate" -> {
                when (args.getString("page")) {
                    "Home" -> invoke(activity, "showHome")
                    "Browser" -> invoke(activity, "openBrowser")
                    "Captures" -> { invoke(activity, "openBrowser"); invoke(activity, "showCaptureLibrary") }
                    "Settings" -> invoke(activity, "showSettings")
                    "FAQ" -> invoke(activity, "showInfo", String::class.java, "FAQ")
                    "About" -> invoke(activity, "showInfo", String::class.java, "About")
                    "Support" -> invoke(activity, "showInfo", String::class.java, "Support")
                    else -> throw IllegalArgumentException("App page is not allowed.")
                }
                JSONObject().put("page", args.getString("page"))
            }
            "browser.open", "browser.navigate" -> {
                invoke(activity, "openBrowser")
                invoke(activity, "navigate", String::class.java, args.getString("url"))
                JSONObject().put("url", args.getString("url")).put("navigation", "started")
            }
            "browser.reload" -> { webView.reload(); JSONObject().put("url", webView.url ?: "").put("navigation", "reloading") }
            "browser.back" -> {
                if (webView.canGoBack()) webView.goBack()
                JSONObject().put("url", webView.url ?: "").put("can_go_back", webView.canGoBack())
            }
            "browser.forward" -> {
                if (webView.canGoForward()) webView.goForward()
                JSONObject().put("url", webView.url ?: "").put("can_go_forward", webView.canGoForward())
            }
            "browser.set_viewport" -> {
                setField(activity, "displayMode", args.getString("mode"))
                invoke(activity, "applyDisplayMode", Boolean::class.javaPrimitiveType!!, true)
                JSONObject().put("viewport", args.getString("mode"))
            }
            "browser.get_state" -> JSONObject()
                .put("url", webView.url ?: "")
                .put("title", webView.title ?: "")
                .put("loading_progress", webView.progress)
                .put("viewport", field(activity, "displayMode"))
                .put("view_width_px", webView.width)
                .put("view_height_px", webView.height)
                .put("scroll_x", webView.scrollX)
                .put("scroll_y", webView.scrollY)
            "browser.tap" -> {
                val x = (args.getDouble("x") * webView.width).toFloat()
                val y = (args.getDouble("y") * webView.height).toFloat()
                val time = SystemClock.uptimeMillis()
                val down = MotionEvent.obtain(time, time, MotionEvent.ACTION_DOWN, x, y, 0)
                val up = MotionEvent.obtain(time, time + 60, MotionEvent.ACTION_UP, x, y, 0)
                try { webView.dispatchTouchEvent(down); webView.dispatchTouchEvent(up) }
                finally { down.recycle(); up.recycle() }
                JSONObject().put("tap_x_px", x).put("tap_y_px", y)
            }
            "browser.scroll" -> {
                val dy = args.getInt("dy")
                webView.scrollBy(0, dy)
                JSONObject().put("scroll_y", webView.scrollY)
            }
            "capture.viewport" -> {
                if (webView.url.isNullOrBlank()) throw IllegalStateException("Open a webpage before taking a snapshot.")
                val captureStartedAt = System.currentTimeMillis()
                invoke(activity, "saveViewportSnapshot")
                val directory = invoke(activity, "outputDirectory", String::class.java, "image") as File
                val latest = directory.listFiles()?.filter {
                    it.extension.equals("png", true) && it.lastModified() >= captureStartedAt - 1000
                }?.maxByOrNull { it.lastModified() }
                if (latest == null) throw IllegalStateException("The snapshot file was not created.")
                JSONObject().put("saved", true)
                    .put("file_name", latest.name)
                    .put("bytes", latest.length())
                    .put("local_path", latest.absolutePath)
            }
            "capture.list" -> {
                val imageDirectory = invoke(activity, "outputDirectory", String::class.java, "image") as File
                val videoDirectory = invoke(activity, "outputDirectory", String::class.java, "video") as File
                val files = ((imageDirectory.listFiles()?.filter { it.isFile } ?: emptyList()) +
                    (videoDirectory.listFiles()?.filter { it.isFile } ?: emptyList()))
                    .sortedByDescending { it.lastModified() }.take(100)
                val items = JSONArray()
                files.forEach { items.put(JSONObject().put("name", it.name).put("kind", if (it.extension.equals("mp4", true)) "video" else "image").put("bytes", it.length())) }
                JSONObject().put("items", items).put("count", files.size)
            }
            "gallery.open" -> { invoke(activity, "showCaptureLibrary"); JSONObject().put("page", "captures") }
            else -> throw IllegalArgumentException("This command is not implemented in this debug build.")
        }
    }

    private fun field(target: Any, name: String): Any? {
        val item: Field = target.javaClass.getDeclaredField(name).apply { isAccessible = true }
        return item.get(target)
    }

    private fun setField(target: Any, name: String, value: Any) {
        target.javaClass.getDeclaredField(name).apply { isAccessible = true }.set(target, value)
    }

    private fun invoke(target: Any, name: String): Any? =
        target.javaClass.getDeclaredMethod(name).apply { isAccessible = true }.invoke(target)

    private fun invoke(target: Any, name: String, parameterType: Class<*>, value: Any): Any? {
        val method: Method = target.javaClass.getDeclaredMethod(name, parameterType).apply { isAccessible = true }
        return method.invoke(target, value)
    }
}
