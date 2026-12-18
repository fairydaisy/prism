-keepattributes SourceFile,LineNumberTable

# App & Services & Manifest components
-keep class com.jarvis.pocket.v2.JarvisApp { *; }
-keep class com.jarvis.pocket.v2.capture.ReadAccessibilityService { *; }
-keep class com.jarvis.pocket.v2.capture.FloatingOrbService { *; }
-keep class com.jarvis.pocket.v2.ui.** { *; }
-keep class androidx.core.content.FileProvider { *; }

# ML Kit Chinese OCR
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.** { *; }
-dontwarn com.google.mlkit.**
-dontwarn com.google.android.gms.**
-dontwarn javax.annotation.**
