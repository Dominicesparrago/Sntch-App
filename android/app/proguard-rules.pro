# SNTCH ProGuard rules

# Keep Room entities and DAOs
-keep class com.sntch.app.data.** { *; }

# Keep Compose generated code
-keep class androidx.compose.** { *; }
-keep class org.jetbrains.compose.** { *; }

# Keep WorkManager
-keep class androidx.work.** { *; }

# Keep Navigation
-keep class androidx.navigation.** { *; }

# Keep lifecycle ViewModels
-keep class androidx.lifecycle.** { *; }

# Keep ZXing
-keep class com.google.zxing.** { *; }

# Keep CameraX
-keep class androidx.camera.** { *; }

# Keep JSON
-keep class org.json.** { *; }

# Keep Kotlin coroutines
-keep class kotlinx.coroutines.** { *; }

# Keep Robolectric test classes (only in debug, but harmless here)
-keep class com.sntch.app.ui.ScreenshotTest { *; }

# Allow reflection on data classes for Room/KSP
-keepclassmembers class * {
    @androidx.room.Entity *;
    @androidx.room.Dao *;
}

# Suppress warnings
-dontwarn org.robolectric.**
-dontwarn org.json.**
-dontwarn kotlin.reflect.**