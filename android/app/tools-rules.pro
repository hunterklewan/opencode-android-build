# Preserve JNI callbacks and WebView bridges used by the upstream native engine.
-keep class ai.opencode.infinite.** { *; }
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
