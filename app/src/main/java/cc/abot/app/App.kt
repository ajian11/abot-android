package cc.abot.app

import android.app.Application
import android.webkit.CookieManager
import android.webkit.WebView

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG)
        CookieManager.getInstance().setAcceptCookie(true)
    }
}
