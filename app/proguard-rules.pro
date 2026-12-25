# Keep OkHttp / Kotlin coroutines / WebView interfaces intact
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-dontwarn okhttp3.**
-dontwarn okio.**
