# ProGuard rules for Alexandrina (minify disabled by default for safe PDFBox & reflection support)
-keepattributes *Annotation*
-keepclassmembers class * {
    @kotlinx.serialization.Serializable *;
}
-keep class com.tom_roush.** { *; }
-dontwarn com.tom_roush.**
