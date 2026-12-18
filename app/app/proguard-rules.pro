-keepattributes SourceFile,LineNumberTable

# App & Services & Manifest components
-keep class com.jarvis.pocket.JarvisApp { *; }
-keep class com.jarvis.pocket.capture.ReadService { *; }
-keep class com.jarvis.pocket.pet.PetService { *; }
-keep class com.jarvis.pocket.ui.** { *; }
-keep class androidx.core.content.FileProvider { *; }

# ML Kit Chinese OCR
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.** { *; }
-dontwarn com.google.mlkit.**
-dontwarn com.google.android.gms.**
-dontwarn javax.annotation.**
