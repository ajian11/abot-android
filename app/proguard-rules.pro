# WebView JS 接口不混淆
-keepclassmembers class cc.abot.app.MainActivity$* {
    @android.webkit.JavascriptInterface <methods>;
}

# 保留 WebView 相关
-keepclassmembers class * extends android.webkit.WebChromeClient {
    public *;
}
-keepclassmembers class * extends android.webkit.WebViewClient {
    public *;
}
