package dev.homedroid

import android.app.Activity
import android.app.DownloadManager
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.os.SystemClock
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.inputmethod.InputMethodManager
import android.webkit.*
import android.widget.LinearLayout
import android.widget.Toast
import java.util.concurrent.Executors

/** Uses the existing local dashboard and its expiring HttpOnly session, without a JS bridge. */
class DashboardActivity : MobileActivity() {
    companion object {
        private const val TAG = "DashboardActivity"
        private val pages = setOf("overview", "modules", "web-hosting", "files", "ai", "deploys", "cluster", "camera", "ssh", "settings", "backups", "root", "port-forwarding")
        fun open(activity: Activity, page: String, showKeyboard: Boolean = false, showMouse: Boolean = false) {
            activity.startActivity(
                Intent(activity, DashboardActivity::class.java)
                    .putExtra("page", page)
                    .putExtra("keyboard", showKeyboard)
                    .putExtra("mouse", showMouse)
            )
        }
    }
    private lateinit var root: LinearLayout
    private lateinit var web: WebView
    private val worker = Executors.newSingleThreadExecutor()
    private var upload: ValueCallback<Array<Uri>>? = null
    private var starting = false
    private var connectSeq = 0
    private var rendererDead = false
    private var rendererRestarts = 0
    private var lastRendererCrashMs = 0L
    private lateinit var message: android.widget.TextView
    private lateinit var retry: android.widget.Button
    private lateinit var browser: android.widget.Button
    private lateinit var webFrame: android.widget.FrameLayout
    private lateinit var cursorOverlay: VirtualCursorOverlay
    private lateinit var pcKeyboard: PcKeyboardView
    private lateinit var virtualMouse: VirtualMouseView
    private lateinit var keyboardBtn: View
    private lateinit var mouseBtn: View
    private var autoShowKeyboard = false
    private var autoShowMouse = false
    private lateinit var base: String
    private var port = 8800

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        port = Config(this).dashboardPort
        base = "http://${PhoneSettings.PANEL_HOST}:$port"
        root = design.column().apply { setBackgroundColor(design.background) }
        root.setOnApplyWindowInsetsListener { view, insets ->
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                val edges = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime())
                view.setPadding(edges.left, edges.top, edges.right, edges.bottom)
            } else {
                @Suppress("DEPRECATION")
                view.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop, insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
            }
            insets
        }
        val openInBrowser = {
            if (!ServerService.active) ServerService.start(this)
            runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("$base/#${intent.getStringExtra("page").takeIf { it in pages } ?: "overview"}"))) }
                .onFailure { design.snackbar("Install a browser to open the dashboard") }
            Unit
        }
        autoShowKeyboard = savedInstanceState?.getBoolean("kb_open") ?: intent.getBooleanExtra("keyboard", false)
        autoShowMouse = savedInstanceState?.getBoolean("mouse_open") ?: intent.getBooleanExtra("mouse", false)
        // A slim app bar: back to the native screens, title, built-in PC keyboard & virtual mouse toggles, and "open in browser".
        val bar = design.row().apply { minimumHeight = design.dp(56); setPadding(design.dp(4), 0, design.dp(4), 0) }
        bar.addView(design.iconButton(Icon.ChevronRight, "Back to piDroid") { finish() }.apply { rotation = design.backRotation })
        bar.addView(design.text("Control panel", TypeStyle.TitleLarge).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }, design.lp(0, -2, 1f, start = Space.XS))
        mouseBtn = design.iconButton(Icon.Mouse, getString(R.string.mouse_toggle)) { toggleVirtualMouse() }
        bar.addView(mouseBtn)
        keyboardBtn = design.iconButton(Icon.Keyboard, getString(R.string.kb_toggle)) { togglePcKeyboard() }
        bar.addView(keyboardBtn)
        bar.addView(design.iconButton(Icon.OpenExternal, "Open in browser") { openInBrowser() })
        root.addView(bar)
        message = design.text("Connecting to your phone…", TypeStyle.BodyLarge, design.muted).apply {
            setPadding(design.dp(24), design.dp(24), design.dp(24), design.dp(12)); accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        root.addView(message)
        retry = design.button("Start server & connect", ButtonKind.Filled, Icon.Power) {
            if (!ServerService.active) ServerService.start(this)
            connect()
        }.apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(design.dp(24), 0, design.dp(24), design.dp(4)) } }
        root.addView(retry)
        browser = design.button("Open in browser", ButtonKind.Outlined, Icon.OpenExternal) { openInBrowser() }.apply {
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(design.dp(24), 0, design.dp(24), design.dp(12)) }
        }
        root.addView(browser)
        webFrame = android.widget.FrameLayout(this)
        web = createWebView()
        cursorOverlay = VirtualCursorOverlay(this, design)
        webFrame.addView(web, android.widget.FrameLayout.LayoutParams(-1, -1))
        webFrame.addView(cursorOverlay, android.widget.FrameLayout.LayoutParams(-1, -1))
        root.addView(webFrame, LinearLayout.LayoutParams(-1, 0, 1f))
        pcKeyboard = PcKeyboardView(
            ctx = this,
            design = design,
            onDispatchEvent = { ev ->
                if (::web.isInitialized && !rendererDead && web.visibility == View.VISIBLE) {
                    if (!web.hasFocus()) web.requestFocus()
                    web.dispatchKeyEvent(ev)
                }
            },
            onPasteRequested = {
                val clip = getSystemService(ClipboardManager::class.java)?.primaryClip
                if (clip != null && clip.itemCount > 0) clip.getItemAt(0).coerceToText(this)?.toString() else null
            },
            onClose = { setPcKeyboardVisible(false) },
            onSwitchToMouse = { setVirtualMouseVisible(true) },
        ).apply { visibility = View.GONE }
        root.addView(pcKeyboard, LinearLayout.LayoutParams(-1, -2))
        virtualMouse = VirtualMouseView(
            ctx = this,
            design = design,
            viewportSize = { web.width to web.height },
            onCursorChanged = { x, y, dragging -> cursorOverlay.updateCursor(x, y, dragging) },
            onClickFlash = { cursorOverlay.flashClick() },
            onDispatchMotion = { ev ->
                if (::web.isInitialized && !rendererDead && web.visibility == View.VISIBLE) {
                    when (ev.actionMasked) {
                        android.view.MotionEvent.ACTION_HOVER_MOVE,
                        android.view.MotionEvent.ACTION_SCROLL,
                        android.view.MotionEvent.ACTION_BUTTON_PRESS,
                        android.view.MotionEvent.ACTION_BUTTON_RELEASE -> web.dispatchGenericMotionEvent(ev)
                        else -> web.dispatchTouchEvent(ev)
                    }
                }
            },
            onSwitchToKeyboard = { setPcKeyboardVisible(true) },
            onClose = { setVirtualMouseVisible(false) },
        ).apply { visibility = View.GONE }
        root.addView(virtualMouse, LinearLayout.LayoutParams(-1, -2))
        setContentView(root); root.requestApplyInsets()
        if (autoShowMouse) {
            autoShowMouse = false
            root.post { setVirtualMouseVisible(true) }
        } else if (autoShowKeyboard) {
            autoShowKeyboard = false
            setPcKeyboardVisible(true)
        }
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT) { goBack() }
        }
        val engineVersion = WebView.getCurrentWebViewPackage()?.versionName?.substringBefore('.')?.toIntOrNull()
        if (engineVersion != null && engineVersion < 86) {
            showError("Update Android System WebView to use the control panel inside piDroid. You can also use a current browser. Use Back to piDroid for native settings and app controls.")
            browser.visibility = View.VISIBLE
            retry.text = "Update System WebView"
            retry.setOnClickListener {
                runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=com.google.android.webview"))) }
                    .onFailure { Toast.makeText(this, "Update your WebView provider through your phone's app store", Toast.LENGTH_LONG).show() }
            }
        } else if (ServerService.active) connect()
        else showError("Start your server to use the control panel on this phone.")
    }

    private fun createWebView(): WebView = WebView(this).apply {
        setBackgroundColor(design.background)
        setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, true)
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.allowFileAccess = false
        settings.allowContentAccess = true // User-selected document uploads.
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val url = request.url.toString()
                if (PhoneSettings.isPanelUrl(url, port)) return false
                if (request.isForMainFrame && request.url.scheme in setOf("http", "https")) {
                    runCatching { startActivity(Intent(Intent.ACTION_VIEW, request.url)) }
                }
                return true
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame) showError("The control panel is unavailable. Start the server or retry the connection.")
            }

            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                Log.w(TAG, "WebView renderer gone (didCrash=${detail.didCrash()}, priority=${detail.rendererPriorityAtExit()})")
                if (view !== web) {
                    disposeWebView(view)
                    return true
                }
                rendererDead = true
                starting = false
                retry.isEnabled = true
                upload?.onReceiveValue(null); upload = null
                replaceWebView()
                val now = SystemClock.elapsedRealtime()
                if (now - lastRendererCrashMs > 30_000L) rendererRestarts = 0
                lastRendererCrashMs = now
                if (!isFinishing && !isDestroyed) {
                    if (ServerService.active && rendererRestarts < 1) {
                        rendererRestarts++
                        connect()
                    } else {
                        browser.visibility = View.VISIBLE
                        showError("The control panel page stopped unexpectedly. Tap Retry to reload it, or open it in your browser.")
                    }
                }
                return true
            }
        }
        webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(view: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
                upload?.onReceiveValue(null); upload = callback
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE); type = "*/*"
                    putExtra(Intent.EXTRA_ALLOW_MULTIPLE, params.mode == FileChooserParams.MODE_OPEN_MULTIPLE)
                }
                try { startActivityForResult(intent, 10) } catch (_: android.content.ActivityNotFoundException) {
                    callback.onReceiveValue(null); upload = null
                }
                return true
            }
        }
        setDownloadListener { url, _, disposition, mime, _ ->
            if (PhoneSettings.isPanelUrl(url, port)) {
                try {
                    val name = URLUtil.guessFileName(url, disposition, mime)
                    val download = DownloadManager.Request(Uri.parse(url))
                        .addRequestHeader("Cookie", CookieManager.getInstance().getCookie(base).orEmpty())
                        .setTitle(name).setMimeType(mime)
                        .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                        .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
                    getSystemService(DownloadManager::class.java).enqueue(download)
                    Toast.makeText(this@DashboardActivity, "Saving to Downloads", Toast.LENGTH_SHORT).show()
                } catch (e: Exception) { Toast.makeText(this@DashboardActivity, "Download failed: ${e.message}", Toast.LENGTH_LONG).show() }
            } else Toast.makeText(this@DashboardActivity, "Use the browser dashboard to save this generated file", Toast.LENGTH_LONG).show()
        }
    }

    private fun replaceWebView() {
        val old = web
        disposeWebView(old)
        web = createWebView().apply { visibility = View.GONE }
        webFrame.addView(web, 0, android.widget.FrameLayout.LayoutParams(-1, -1))
        rendererDead = false
    }

    private fun disposeWebView(view: WebView) {
        (view.parent as? ViewGroup)?.removeView(view)
        runCatching { view.stopLoading() }
        runCatching { view.destroy() }
    }

    private fun connect() {
        if (starting) return
        if (rendererDead) replaceWebView()
        val seq = ++connectSeq
        starting = true; retry.isEnabled = false; web.visibility = View.GONE
        message.text = "Connecting to your phone…"
        message.visibility = View.VISIBLE
        worker.execute {
            val result = runCatching {
                // Wait for our listener. Never send the password to a possibly occupied port.
                var cookie: String? = null
                for (attempt in 0..19) {
                    cookie = Dashboard.sessionForPhone()
                    if (cookie != null) break
                    Thread.sleep(250)
                }
                checkNotNull(cookie) { "The local dashboard could not start. Check service logs, then retry." }
            }
            runOnUiThread {
                if (isFinishing || isDestroyed || seq != connectSeq) return@runOnUiThread
                starting = false; retry.isEnabled = true
                result.onSuccess { cookie ->
                    // The second cookie tells the firewall this is the phone itself, not a tunnel.
                    CookieManager.getInstance().setCookie(base, cookie) {
                        CookieManager.getInstance().setCookie(base, Dashboard.panelCookie()) {
                            if (!isFinishing && !isDestroyed && !rendererDead && seq == connectSeq) {
                                message.visibility = View.GONE; retry.visibility = View.GONE; browser.visibility = View.GONE
                                web.visibility = View.VISIBLE
                                val page = intent.getStringExtra("page").takeIf { it in pages } ?: "overview"
                                web.loadUrl("$base/#$page")
                                if (::virtualMouse.isInitialized && virtualMouse.visibility == View.VISIBLE) {
                                    web.post { virtualMouse.ensureCursorReady() }
                                } else if (::pcKeyboard.isInitialized && pcKeyboard.visibility == View.VISIBLE) {
                                    web.requestFocus()
                                }
                            }
                        }
                    }
                }.onFailure { showError(it.message ?: "Could not connect to your phone. Try again.") }
            }
        }
    }
    private fun showError(value: String) {
        message.text = value; message.visibility = View.VISIBLE
        retry.text = if (ServerService.active) "Retry connection" else "Start server & connect"
        retry.visibility = View.VISIBLE; web.visibility = View.GONE
    }
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 10) {
            val uris = if (resultCode != RESULT_OK) null else data?.clipData?.let { clips -> Array(clips.itemCount) { clips.getItemAt(it).uri } }
                ?: data?.data?.let { arrayOf(it) }
            upload?.onReceiveValue(uris); upload = null
        }
    }
    private fun togglePcKeyboard() {
        setPcKeyboardVisible(pcKeyboard.visibility != View.VISIBLE)
    }

    private fun toggleVirtualMouse() {
        setVirtualMouseVisible(virtualMouse.visibility != View.VISIBLE)
    }

    private fun setPcKeyboardVisible(show: Boolean) {
        if (!::pcKeyboard.isInitialized) return
        if (show && ::virtualMouse.isInitialized && virtualMouse.visibility == View.VISIBLE) {
            virtualMouse.releaseActiveDrag()
            virtualMouse.visibility = View.GONE
            if (::cursorOverlay.isInitialized) cursorOverlay.visibility = View.GONE
            updateToolbarToggle(mouseBtn, false)
        }
        pcKeyboard.visibility = if (show) View.VISIBLE else View.GONE
        if (::keyboardBtn.isInitialized) updateToolbarToggle(keyboardBtn, show)
        if (show) {
            getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(web.windowToken, 0)
            if (::web.isInitialized && !rendererDead && web.visibility == View.VISIBLE) {
                web.requestFocus()
            }
        }
    }

    private fun setVirtualMouseVisible(show: Boolean) {
        if (!::virtualMouse.isInitialized) return
        if (show && ::pcKeyboard.isInitialized && pcKeyboard.visibility == View.VISIBLE) {
            pcKeyboard.visibility = View.GONE
            if (::keyboardBtn.isInitialized) updateToolbarToggle(keyboardBtn, false)
        }
        if (!show) virtualMouse.releaseActiveDrag()
        virtualMouse.visibility = if (show) View.VISIBLE else View.GONE
        if (::cursorOverlay.isInitialized) cursorOverlay.visibility = if (show) View.VISIBLE else View.GONE
        if (::mouseBtn.isInitialized) updateToolbarToggle(mouseBtn, show)
        if (show) {
            getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(web.windowToken, 0)
            if (::web.isInitialized && !rendererDead && web.visibility == View.VISIBLE) {
                web.requestFocus()
                web.post { virtualMouse.ensureCursorReady() }
            }
        }
    }

    private fun updateToolbarToggle(btn: View, active: Boolean) {
        val inset = design.dp(4)
        val circle = android.graphics.drawable.InsetDrawable(
            design.shape(if (active) design.p.primaryContainer else android.graphics.Color.TRANSPARENT, Shape.FULL),
            inset,
        )
        val mask = android.graphics.drawable.InsetDrawable(design.oval(android.graphics.Color.WHITE), inset)
        btn.background = design.ripple(circle, mask)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (::pcKeyboard.isInitialized) outState.putBoolean("kb_open", pcKeyboard.visibility == View.VISIBLE)
        if (::virtualMouse.isInitialized) outState.putBoolean("mouse_open", virtualMouse.visibility == View.VISIBLE)
    }

    private fun goBack() {
        if (::virtualMouse.isInitialized && virtualMouse.visibility == View.VISIBLE) {
            setVirtualMouseVisible(false)
            return
        }
        if (::pcKeyboard.isInitialized && pcKeyboard.visibility == View.VISIBLE) {
            setPcKeyboardVisible(false)
            return
        }
        if (!::web.isInitialized || rendererDead || web.visibility != View.VISIBLE) {
            finish()
            return
        }
        // Dismiss dashboard overlays before navigating away, including with a back gesture.
        web.evaluateJavascript("(function(){var dialog=document.querySelector('dialog[open]');if(dialog){dialog.close();return true;}if(typeof sidebarOpen!=='undefined'&&sidebarOpen){setSidebar(false);return true;}return false;})()") { dismissed ->
            if (!isFinishing && !isDestroyed && !rendererDead && dismissed != "true") {
                if (web.canGoBack()) web.goBack() else finish()
            }
        }
    }
    // API 33+ uses OnBackInvokedDispatcher above; this callback supports Android 10–12.
    @android.annotation.SuppressLint("GestureBackNavigation")
    @Deprecated("Legacy back callback for API 29–32")
    override fun onBackPressed() { goBack() }
    override fun onPause() { if (::web.isInitialized && !rendererDead) runCatching { web.onPause() }; super.onPause() }
    override fun onResumeUnlocked() { if (::web.isInitialized && !rendererDead) runCatching { web.onResume() } }
    override fun onDestroy() {
        upload?.onReceiveValue(null); upload = null; worker.shutdownNow()
        if (::web.isInitialized) disposeWebView(web)
        super.onDestroy()
    }
}
