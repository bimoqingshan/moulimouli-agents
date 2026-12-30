# Preserve line numbers for crash stack traces while obfuscating symbol names.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
-keepattributes Signature,InnerClasses,EnclosingMethod,RuntimeVisibleAnnotations,RuntimeVisibleParameterAnnotations

# Android components referenced by AndroidManifest.xml
-keep class org.astravia.android.MainActivity { *; }
-keep class org.astravia.android.NewSessionTileService { *; }
-keep class org.astravia.android.app.SessionsWidget { *; }
-keep class org.astravia.android.app.LinkService { *; }
-keep class org.astravia.android.app.QuestionReplyReceiver { *; }

# WebView JavaScript bridge (ADR-0173 plugin views)
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keepclassmembers class org.astravia.android.ui.work.PluginViewWebView$Channel {
    public *;
}

# kotlinx.serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class org.astravia.android.**$$serializer { *; }
-keepclassmembers class org.astravia.android.** {
    *** Companion;
}
-keepclasseswithmembers class org.astravia.android.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Ktor / OkHttp / Coroutines
-dontwarn io.ktor.**
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.slf4j.**
-dontwarn kotlinx.atomicfu.**
-keepclassmembers class kotlinx.coroutines.** {
    volatile <fields>;
}

# WebRTC JNI callbacks and native classes
-keep class org.webrtc.** { *; }
-dontwarn org.webrtc.**

# BouncyCastle (used for E2EE X25519 / HKDF / XChaCha20-Poly1305)
-keep class org.bouncycastle.** { *; }
-dontwarn org.bouncycastle.**
-dontwarn javax.naming.**

# MLKit Barcode scanning & CameraX
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.** { *; }
-dontwarn com.google.mlkit.**
-dontwarn com.google.android.gms.**

# SQLite & AndroidX
-keep class androidx.sqlite.** { *; }
-keep class androidx.lifecycle.** { *; }
-dontwarn androidx.lifecycle.**
