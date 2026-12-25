# الاحتفاظ بواجهة جافاسكربت للتواصل مع WebView
-keepclassmembers class com.dhakirati.app.web.DeepSeekWebBridge {
    @android.webkit.JavascriptInterface <methods>;
}

# الاحتفاظ بكائنات Room الأساسية عند الحاجة
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-dontwarn androidx.room.paging.**
-dontwarn kotlinx.coroutines.**
