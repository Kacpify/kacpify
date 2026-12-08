# Keep NewPipeExtractor, NanoJson, Jsoup & Rhino JS engine for signature/n-param decryption
-keep class org.schabi.newpipe.extractor.** { *; }
-keep class org.mozilla.javascript.** { *; }
-keep class com.grack.nanojson.** { *; }
-keep class org.jsoup.** { *; }
-dontwarn org.mozilla.javascript.**
-dontwarn org.mozilla.classfile.**
-dontwarn org.jsoup.**
-dontwarn com.grack.nanojson.**
-dontwarn javax.annotation.**
-dontwarn java.lang.invoke.**
-dontwarn org.slf4j.**

# Keep WebView @JavascriptInterface bridges for Spotify Web Player login & token refresh
-keepattributes *Annotation*
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# Keep Gson models & Room entities
-keep class com.kacpify.app.data.model.** { *; }
-keep class com.kacpify.app.data.local.** { *; }
-keep class com.kacpify.app.data.spotify.** { *; }

# Keep OkHttp / Okio
-dontwarn okhttp3.**
-dontwarn okio.**

# Keep Media3
-keep class androidx.media3.** { *; }
-dontwarn androidx.media3.**
