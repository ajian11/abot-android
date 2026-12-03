package cc.abot.app

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import android.webkit.CookieManager
import android.webkit.DownloadListener
import android.webkit.JavascriptInterface
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout

class MainActivity : AppCompatActivity() {

    companion object {
        const val HOME_URL = "https://abot.cc"
        private val HOST = "abot.cc"
    }

    private lateinit var web: WebView
    private lateinit var refresh: SwipeRefreshLayout
    private var fileCallback: ValueCallback<Array<Uri>>? = null

    private val fileChooserLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            fileCallback?.onReceiveValue(
                WebChromeClient.FileChooserParams.parseResult(result.resultCode, result.data)
            )
            fileCallback = null
        }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // 深色状态栏，与 abot.cc 黑底风格一致；内容不延伸到状态栏下方（避免遮挡网页顶部导航）
        window.statusBarColor = ContextCompat.getColor(this, R.color.abot_dark)
        window.navigationBarColor = ContextCompat.getColor(this, R.color.abot_dark)

        web = WebView(this)
        web.setBackgroundColor(0xFF0A0A0A.toInt()) // 加载期间不闪白屏，与深色站点一致
        refresh = SwipeRefreshLayout(this).apply {
            setOnRefreshListener { web.reload() }
            // 下拉刷新指示器：金色 + 绿色，呼应站点配色
            setColorSchemeColors(
                ContextCompat.getColor(this@MainActivity, R.color.abot_gold),
                ContextCompat.getColor(this@MainActivity, R.color.abot_green),
            )
        }
        refresh.addView(
            web, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        setContentView(refresh)

        initWebView()
        onBackPressedDispatcher.addCallback(this, backCallback)

        if (savedInstanceState == null) {
            web.loadUrl(HOME_URL)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun initWebView() {
        with(web.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            cacheMode = WebSettings.LOAD_DEFAULT
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            allowFileAccess = false
            allowContentAccess = false
            setSupportZoom(false)
            builtInZoomControls = false
            displayZoomControls = false
            textZoom = 100
            // 追加自定义标识，服务端可据此识别 App 端
            userAgentString = "$userAgentString ABotApp/${BuildConfig.VERSION_NAME}"
            mediaPlaybackRequiresUserGesture = false
        }

        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true)

        web.addJavascriptInterface(AbotBridge(), "ABot")
        web.webViewClient = abotClient
        web.webChromeClient = abotChrome
        web.setDownloadListener(downloadListener)
    }

    private val abotClient = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val url = request.url
            return handleExternal(url)
        }

        override fun onPageFinished(view: WebView, url: String) {
            super.onPageFinished(view, url)
            refresh.isRefreshing = false
            CookieManager.getInstance().flush()
        }

        override fun onReceivedError(
            view: WebView, request: WebResourceRequest, error: WebResourceError
        ) {
            super.onReceivedError(view, request, error)
            if (request.isForMainFrame) {
                refresh.isRefreshing = false
                showOfflinePage()
            }
        }

        override fun onReceivedHttpError(
            view: WebView, request: WebResourceRequest, errorResponse: WebResourceResponse
        ) {
            super.onReceivedHttpError(view, request, errorResponse)
            if (request.isForMainFrame && errorResponse.statusCode >= 500) {
                refresh.isRefreshing = false
                showOfflinePage()
            }
        }
    }

    private val abotChrome = object : WebChromeClient() {
        override fun onProgressChanged(view: WebView, newProgress: Int) {
            if (newProgress == 100) refresh.isRefreshing = false
        }

        override fun onShowFileChooser(
            webView: WebView,
            filePathCallback: ValueCallback<Array<Uri>>,
            fileChooserParams: FileChooserParams
        ): Boolean {
            fileCallback?.onReceiveValue(null)
            fileCallback = filePathCallback
            val intent = fileChooserParams.createIntent().apply {
                type = "*/*"
                putExtra(Intent.EXTRA_MIME_TYPES, fileChooserParams.acceptTypes)
            }
            return try {
                fileChooserLauncher.launch(intent)
                true
            } catch (_: ActivityNotFoundException) {
                fileCallback = null
                false
            }
        }
    }

    private val downloadListener = DownloadListener { url, userAgent, contentDisposition, mimetype, _ ->
        if (URLUtil.isNetworkUrl(url)) {
            val request = android.app.DownloadManager.Request(Uri.parse(url)).apply {
                setMimeType(mimetype)
                addRequestHeader("User-Agent", userAgent)
                setNotificationVisibility(android.app.DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                CookieManager.getInstance().getCookie(url)?.let { addRequestHeader("Cookie", it) }
                val name = URLUtil.guessFileName(url, contentDisposition, mimetype)
                setDestinationInExternalPublicDir(android.os.Environment.DIRECTORY_DOWNLOADS, name)
                setTitle(name)
            }
            val dm = getSystemService(Context.DOWNLOAD_SERVICE) as android.app.DownloadManager
            dm.enqueue(request)
            Toast.makeText(this@MainActivity, "开始下载：${URLUtil.guessFileName(url, contentDisposition, mimetype)}", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(this, "无效的下载链接", Toast.LENGTH_SHORT).show()
        }
    }

    /** 站内链接由 WebView 加载；站外及特殊 scheme 交给系统 */
    private fun handleExternal(uri: Uri): Boolean {
        val scheme = uri.scheme ?: return false
        if (scheme == "http" || scheme == "https") {
            val host = uri.host ?: return false
            if (host.endsWith(HOST)) return false // 站内
            // 站外 http(s) 链接：用系统浏览器打开，避免跳出 App 视觉
            try {
                startActivity(Intent(Intent.ACTION_VIEW, uri))
            } catch (_: ActivityNotFoundException) {
            }
            return true
        }
        if (scheme == "about" || scheme == "javascript" || scheme == "data" || scheme == "blob") return false
        return try {
            startActivity(Intent(Intent.ACTION_VIEW, uri))
            true
        } catch (_: ActivityNotFoundException) {
            true
        }
    }

    private val backCallback = object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() {
            if (web.canGoBack()) web.goBack() else {
                isEnabled = false
                onBackPressedDispatcher.onBackPressed()
            }
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && keyCode == KeyEvent.KEYCODE_BACK && web.canGoBack()) {
            web.goBack()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun showOfflinePage() {
        // 与 abot.cc 站点风格一致：黑底、金色标题、等宽字体、ASCII 提示
        val html = """
            <!doctype html><html lang="zh"><head><meta charset="utf-8">
            <meta name="viewport" content="width=device-width,initial-scale=1">
            <meta name="theme-color" content="#0A0A0A">
            <style>
              body{margin:0;background:#0A0A0A;color:#C9A24D;height:100vh;display:flex;align-items:center;justify-content:center;
                   font-family:ui-monospace,Menlo,Consolas,"Courier New",monospace}
              .box{padding:0 32px;text-align:center}
              pre{font-size:13px;line-height:1.2;color:#C9A24D;margin:0 0 28px;white-space:pre}
              h2{font-size:17px;font-weight:500;margin:0 0 10px;letter-spacing:1px}
              p{color:#8A8F98;font-size:13px;margin:0 0 32px}
              button{background:transparent;color:#C9A24D;border:1px solid #C9A24D;padding:12px 36px;
                     font-family:inherit;font-size:14px;letter-spacing:2px}
              button:active{background:#C9A24D;color:#0A0A0A}
            </style></head><body><div class="box">
              <pre> /\
/  \
/ /\ \
/_/__\_\</pre>
              <h2>connection lost</h2>
              <p>网络连接失败，请检查后重试</p>
              <button onclick="location.reload()">[ retry ]</button>
            </div></body></html>
        """.trimIndent()
        web.loadDataWithBaseURL(null, html, "text/html", "utf-8", null)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.data?.let { if (it.scheme == "https") web.loadUrl(it.toString()) }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        web.saveState(outState)
    }

    override fun onRestoreInstanceState(savedInstanceState: Bundle) {
        super.onRestoreInstanceState(savedInstanceState)
        web.restoreState(savedInstanceState)
    }

    override fun onDestroy() {
        web.destroy()
        super.onDestroy()
    }

    /** 提供给网页调用的原生能力 */
    inner class AbotBridge {
        @JavascriptInterface
        fun getAppVersion(): String = BuildConfig.VERSION_NAME

        @JavascriptInterface
        fun openExternal(url: String) {
            runOnUiThread { handleExternal(Uri.parse(url)) }
        }
    }
}
