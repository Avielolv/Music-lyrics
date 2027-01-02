# V4: conservar JNI (DSP/FFmpeg) y Media3
-keep class com.autolyrics.web.** { *; }
-keepclasseswithmembernames class * { native <methods>; }
-keep class androidx.media3.** { *; }
-dontwarn androidx.media3.**
