# Codex for Android R8 / ProGuard rules

# Kotlinx Serialization
-keepattributes *Annotation*, InnerClasses, Signature, EnclosingMethod
-keep class kotlinx.serialization.json.** { *; }
-keepclassmembers class app.codex.protocol.** {
    *** Companion;
}
-keepclasseswithmembers class app.codex.protocol.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclassmembers class app.codex.ui.CodexRoute** {
    *** Companion;
}
-keepclasseswithmembers class app.codex.ui.CodexRoute** {
    kotlinx.serialization.KSerializer serializer(...);
}

# OkHttp / Okio
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# Termux JNI native bridge (must keep native methods and class names)
-keep class com.termux.terminal.JNI { *; }
-keep class com.termux.terminal.TerminalSession { *; }
-keep class com.termux.view.** { *; }

# AndroidSVG & JSoup & SnakeYAML in :core-render
-dontwarn com.caverock.androidsvg.**
-dontwarn org.jsoup.**
-dontwarn org.yaml.snakeyaml.**

# Offscreen WebView JS bridge annotations in :core-render
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
