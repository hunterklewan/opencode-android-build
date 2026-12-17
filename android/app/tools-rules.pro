# Preserve JNI callbacks and WebView bridges used by the upstream native engine.
-keep class ai.opencode.infinite.** { *; }
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# Lifecycle 2.8 compatibility with Compose UI 1.6 uses reflection.
-keep class androidx.compose.ui.platform.AndroidCompositionLocals_androidKt { *; }
-keep class androidx.lifecycle.compose.LocalLifecycleOwnerKt { *; }

-keep class ai.opencode.infinite.runtime.Assist { *; }
