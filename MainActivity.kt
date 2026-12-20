package com.auracast.kiosk

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.net.http.SslError
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

class MainActivity : AppCompatActivity() {

    companion object {
        const val PREFS_NAME = "auracast_kiosk_prefs"
        const val KEY_SERVER_URL = "terminal_url"
        const val KEY_AUTO_BOOT = "auto_boot"
        private const val RETRY_DELAY_MS = 5000L
        private const val TAP_WINDOW_MS = 2200L
    }

    private lateinit var rootContainer: FrameLayout
    private var webView: WebView? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var retryRunnable: Runnable? = null

    private var cornerTapCount = 0
    private var lastTapAt = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Prevent screen sleep & keep display edge-to-edge under cutouts
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        rootContainer = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        setContentView(rootContainer)
        applyImmersiveFullscreen()

        initWebView()
        loadTerminalUrl()
    }

    override fun onResume() {
        super.onResume()
        applyImmersiveFullscreen()
        webView?.onResume()
    }

    override fun onPause() {
        webView?.onPause()
        super.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applyImmersiveFullscreen()
    }

    private fun applyImmersiveFullscreen() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    private fun getConfiguredUrl(): String {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val saved = prefs.getString(KEY_SERVER_URL, null)?.trim()
        return if (!saved.isNullOrEmpty()) saved else getString(R.string.default_terminal_url)
    }

    private fun normalizeTerminalUrl(rawInput: String): String {
        var url = rawInput.trim()
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            url = "https://$url"
        }
        if (!url.contains("mode=terminal") && !url.endsWith("/terminal")) {
            val sep = if (url.contains("?")) "&" else "?"
            url = "$url${sep}mode=terminal&kiosk=1"
        }
        return url
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun initWebView() {
        webView?.let { existing ->
            rootContainer.removeView(existing)
            existing.destroy()
        }

        val wv = WebView(this).apply {
            setBackgroundColor(Color.BLACK)
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            overScrollMode = View.OVER_SCROLL_NEVER
            isHorizontalScrollBarEnabled = false
            isVerticalScrollBarEnabled = false

            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                databaseEnabled = true
                mediaPlaybackRequiresUserGesture = false
                useWideViewPort = true
                loadWithOverviewMode = true
                allowFileAccess = true
                allowContentAccess = true
                setSupportZoom(false)
                builtInZoomControls = false
                displayZoomControls = false
                cacheMode = WebSettings.LOAD_DEFAULT
                mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                userAgentString = "$userAgentString AuraCastKioskAPK/1.0"
            }

            addJavascriptInterface(NativeKioskBridge(), "AuraCastNative")

            webChromeClient = object : WebChromeClient() {
                override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
                    return true
                }
            }

            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(
                    view: WebView?,
                    request: WebResourceRequest?
                ): Boolean {
                    return false
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    cancelRetry()
                    applyImmersiveFullscreen()
                }

                override fun onReceivedError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    error: WebResourceError?
                ) {
                    if (request?.isForMainFrame == true) {
                        showOfflineRetryView(
                            error?.description?.toString() ?: "Waiting for network..."
                        )
                        scheduleRetry()
                    }
                }

                override fun onReceivedSslError(
                    view: WebView?,
                    handler: SslErrorHandler?,
                    error: SslError?
                ) {
                    // Reject untrusted SSL certificates in production;
                    // for internal LAN IP testing configure trusted local certs.
                    handler?.cancel()
                }

                override fun onRenderProcessGone(
                    view: WebView?,
                    detail: RenderProcessGoneDetail?
                ): Boolean {
                    // Automatic watchdog recovery if Android reclaims WebView renderer
                    mainHandler.post {
                        initWebView()
                        loadTerminalUrl()
                    }
                    return true
                }
            }
        }

        webView = wv
        rootContainer.addView(wv)
    }

    private fun loadTerminalUrl() {
        cancelRetry()
        webView?.loadUrl(getConfiguredUrl())
    }

    private fun scheduleRetry() {
        cancelRetry()
        val task = Runnable { loadTerminalUrl() }
        retryRunnable = task
        mainHandler.postDelayed(task, RETRY_DELAY_MS)
    }

    private fun cancelRetry() {
        retryRunnable?.let { mainHandler.removeCallbacks(it) }
        retryRunnable = null
    }

    private fun showOfflineRetryView(reason: String) {
        val html = """
            <!doctype html>
            <html>
              <body style="margin:0;background:#020617;color:#e2e8f0;font-family:sans-serif;display:flex;align-items:center;justify-content:center;height:100vh;text-align:center;">
                <div style="max-width:480px;padding:24px;">
                  <div style="font-size:18px;font-weight:700;margin-bottom:8px;">AuraCast Kiosk Browser</div>
                  <div style="font-size:13px;color:#94a3b8;margin-bottom:14px;">Connecting to Command Server — automatic retry every 5s...</div>
                  <div style="font-size:11px;color:#64748b;font-family:monospace;">$reason</div>
                </div>
              </body>
            </html>
        """.trimIndent()
        webView?.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null)
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.action == MotionEvent.ACTION_DOWN) {
            val w = rootContainer.width.coerceAtLeast(1)
            // Top-right 220px hotspot for hidden operator APK settings
            if (ev.x >= w - 220 && ev.y <= 220) {
                val now = System.currentTimeMillis()
                cornerTapCount = if (now - lastTapAt <= TAP_WINDOW_MS) cornerTapCount + 1 else 1
                lastTapAt = now
                if (cornerTapCount >= 5) {
                    cornerTapCount = 0
                    openKioskSettingsDialog()
                    return true
                }
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        // TV Remote Menu / Info / Settings keys open APK settings overlay
        if (
            keyCode == KeyEvent.KEYCODE_MENU ||
            keyCode == KeyEvent.KEYCODE_INFO ||
            keyCode == KeyEvent.KEYCODE_SETTINGS ||
            keyCode == KeyEvent.KEYCODE_F9
        ) {
            openKioskSettingsDialog()
            return true
        }
        // Prevent accidental Back key from closing signage playback
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun openKioskSettingsDialog() {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val padding = (20 * resources.displayMetrics.density).toInt()
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, padding / 2, padding, padding / 2)
        }

        val urlLabel = TextView(this).apply {
            text = "AuraCast Server Terminal URL"
            textSize = 13f
        }
        val urlInput = EditText(this).apply {
            setText(getConfiguredUrl())
            inputType = InputType.TYPE_TEXT_VARIATION_URI
            setSingleLine(true)
        }
        val autoBootBox = CheckBox(this).apply {
            text = "Auto-launch fullscreen on power reboot"
            isChecked = prefs.getBoolean(KEY_AUTO_BOOT, true)
        }
        val hintText = TextView(this).apply {
            text = "Device: ${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE})"
            textSize = 11f
            setPadding(0, 14, 0, 0)
        }

        layout.addView(urlLabel)
        layout.addView(urlInput)
        layout.addView(autoBootBox)
        layout.addView(hintText)

        AlertDialog.Builder(this)
            .setTitle("AuraCast Kiosk APK Settings")
            .setView(layout)
            .setPositiveButton("Save & Reload") { _, _ ->
                val normalized = normalizeTerminalUrl(urlInput.text.toString())
                prefs.edit()
                    .putString(KEY_SERVER_URL, normalized)
                    .putBoolean(KEY_AUTO_BOOT, autoBootBox.isChecked)
                    .apply()
                loadTerminalUrl()
            }
            .setNeutralButton("Clear Cache") { _, _ ->
                webView?.clearCache(true)
                loadTerminalUrl()
            }
            .setNegativeButton("Close") { dialog, _ ->
                dialog.dismiss()
                applyImmersiveFullscreen()
            }
            .show()
    }

    override fun onDestroy() {
        cancelRetry()
        webView?.destroy()
        webView = null
        super.onDestroy()
    }

    inner class NativeKioskBridge {
        @JavascriptInterface
        fun getDeviceInfo(): String {
            return "${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE}"
        }

        @JavascriptInterface
        fun openSettings() {
            mainHandler.post { openKioskSettingsDialog() }
        }

        @JavascriptInterface
        fun reloadPage() {
            mainHandler.post { loadTerminalUrl() }
        }

        @JavascriptInterface
        fun clearCacheAndReload() {
            mainHandler.post {
                webView?.clearCache(true)
                loadTerminalUrl()
            }
        }
    }
}
