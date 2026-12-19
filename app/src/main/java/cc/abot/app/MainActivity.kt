package cc.abot.app

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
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
        const val HOME_URL = "https://app.abot.cc"
        private val HOST = "abot.cc" // abot.cc 及其子域（app.abot.cc）都视为站内
        private const val PULL_TRIGGER_DP = 88

        // 下拉刷新：页面提供 __ABOT_PULL_REFRESH__ 就只重拉数据，否则回退整页 reload
        private const val PULL_REFRESH_JS =
            "(function(){try{if(typeof window.__ABOT_PULL_REFRESH__==='function')" +
            "{window.__ABOT_PULL_REFRESH__();return true}}catch(e){}return false})()"

        // 页面加载完注入一次：监听底部 Tab 切换，只有「首页」激活时才允许原生下拉刷新。
        // 站点是页内 Tab（地址不变），只能看 DOM：.m-tab.is-active[data-tab]；没有 Tab 栏的页面按地址判断（仅根路径算首页）。
        private const val PULL_SCOPE_JS =
            "(function(){if(window.__abotPullScope)return;window.__abotPullScope=1;" +
            "function report(){var b=document.querySelector('.m-tab.is-active[data-tab]')" +
            "||document.querySelector('[data-tab].is-active');" +
            "var a=b?b.getAttribute('data-tab')==='home':/^\\/(index\\.html)?$/.test(location.pathname);" +
            "try{ABot.setPullAllowed(a)}catch(e){}}" +
            // 不做防抖：站点会让观察者回调里起的定时器不触发（实测），直接同步查询，开销只是一次 querySelector
            "report();" +
            "new MutationObserver(report).observe(document.body||document.documentElement," +
            "{subtree:true,attributes:true,attributeFilter:['class'],childList:true})})()"

        // 页面加载完注入一次：监听媒体事件，把 window.__ABOT_AUDIO_PLAYING__ 同步给原生。
        // 延后一拍再读，保证网页自己的 play/pause 处理器已经更新过该变量。
        private const val AUDIO_HOOK_JS =
            "(function(){if(window.__abotAudioHook)return;window.__abotAudioHook=1;" +
            "function s(){setTimeout(function(){try{ABot.setAudioPlaying(!!window.__ABOT_AUDIO_PLAYING__)}catch(e){}},0)}" +
            "['play','playing','pause','ended'].forEach(function(t){document.addEventListener(t,s,true)});s()})()"
    }

    private lateinit var web: WebView
    private lateinit var refresh: SwipeRefreshLayout
    private var fileCallback: ValueCallback<Array<Uri>>? = null

    // 页面通过 ABot 桥接上报的状态（JS 线程写、UI 线程读）
    // pullAllowed：页面级——当前显示的是否允许下拉的视图（只有站点首页 Tab 为 true），默认 false
    // pullEnabled：手势级——网页在可滚动面板内按下且面板未到顶时传 false，抬手恢复 true
    @Volatile private var pullAllowed = false
    @Volatile private var pullEnabled = true
    @Volatile private var audioPlaying = false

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
            // 优先让页面"软刷新"（只重拉数据，不丢播放/面板状态）；页面没提供入口才整页重载
            setOnRefreshListener { triggerRefresh() }
            // 触发距离 64dp -> 88dp：面板里想回看内容时轻微下滑不会误触
            setDistanceToTriggerSync((PULL_TRIGGER_DP * resources.displayMetrics.density).toInt())
            // 只有站点首页 Tab 允许下拉；页面上报"正在滚动面板 / 正在播放"时不接管；页面本身可向上滚时同样不接管
            setOnChildScrollUpCallback { _, _ ->
                !pullAllowed || !pullEnabled || audioPlaying || web.canScrollVertically(-1)
            }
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
        // 关掉 WebView 自身的边缘回弹光晕，下拉手势完全交给外层 SwipeRefreshLayout
        web.overScrollMode = View.OVER_SCROLL_NEVER

        web.addJavascriptInterface(AbotBridge(), "ABot")
        web.webViewClient = abotClient
        web.webChromeClient = abotChrome
        web.setDownloadListener(downloadListener)
    }

    /** 下拉刷新：页面提供 __ABOT_PULL_REFRESH__ 就只重拉数据，否则回退整页 reload */
    private fun triggerRefresh() {
        web.evaluateJavascript(PULL_REFRESH_JS) { handled ->
            if (handled == "true") {
                // 软刷新没有页面加载事件，转圈在这里收
                web.postDelayed({ refresh.isRefreshing = false }, 600)
            } else {
                web.reload() // 转圈由 onProgressChanged / onPageFinished 收
            }
        }
    }

    private val abotClient = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val url = request.url
            return handleExternal(url)
        }

        override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
            super.onPageStarted(view, url, favicon)
            // 整页加载期间页面状态归零，桥接状态同步复位；首页 Tab 是否激活要等页面加载完才知道，先禁止
            pullAllowed = false
            pullEnabled = true
            audioPlaying = false
        }

        override fun onPageFinished(view: WebView, url: String) {
            super.onPageFinished(view, url)
            refresh.isRefreshing = false
            // 站内页面：监听 Tab 切换（只有首页允许下拉）与播客播放状态并同步到原生
            if (Uri.parse(url).host?.endsWith(HOST) == true) {
                view.evaluateJavascript(PULL_SCOPE_JS, null)
                view.evaluateJavascript(AUDIO_HOOK_JS, null)
            }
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

        /** 页面级开关：当前显示的视图是否允许下拉刷新（只有站点首页 Tab 为 true），默认 false */
        @JavascriptInterface
        fun setPullAllowed(allowed: Boolean) {
            pullAllowed = allowed
        }

        /** 手势级开关：网页在可滚动面板内按下且面板未到顶时传 false，抬手恢复 true */
        @JavascriptInterface
        fun setPullEnabled(enabled: Boolean) {
            pullEnabled = enabled
        }

        /** 播客播放状态，播放中原生不接管下拉手势 */
        @JavascriptInterface
        fun setAudioPlaying(playing: Boolean) {
            audioPlaying = playing
        }
    }
}
