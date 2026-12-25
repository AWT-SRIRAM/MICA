# MICA Android R8 / ProGuard Keep Rules
# Optimized for 120 FPS Compose performance while preserving JNI, reflection, and serialization.

# Keep VideoLAN LibVLC native/JNI bindings intact
-keep class org.videolan.libvlc.** { *; }
-keep interface org.videolan.libvlc.** { *; }
-dontwarn org.videolan.libvlc.**

# Keep AndroidX Media3 session / library service & Guava futures
-keep class androidx.media3.** { *; }
-keep interface androidx.media3.** { *; }
-dontwarn androidx.media3.**
-dontwarn com.google.common.**
-dontwarn com.google.errorprone.annotations.**

# Keep legacy MediaBrowserService / MediaSessionCompat callbacks
-keep class android.support.v4.media.** { *; }
-keep class androidx.media.** { *; }

# Keep Room entities, DAOs, and generated database classes
-keep class * extends androidx.room.RoomDatabase { *; }
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao interface * { *; }
-dontwarn androidx.room.**

# Keep Mica Android components, services, receivers, and widgets referenced by Manifest / reflection
-keep class app.mica.PlaybackService { *; }
-keep class app.mica.MicaMediaLibraryService { *; }
-keep class app.mica.MicaQuickPlayTileService { *; }
-keep class app.mica.MicaMedia3MusicEngine { *; }
-keep class app.mica.BitPerfectAudioController { *; }
-keep class app.mica.MicaMusicWidgetProvider { *; }
-keep class app.mica.widget.** { *; }
-keep class app.mica.config.** { *; }
-keep class app.mica.MainActivity { *; }
-keep class app.mica.SavedMedia { *; }
-keep class app.mica.MediaItem { *; }
-keep class app.mica.SavedLastPlayback { *; }
-keep class app.mica.AudioEffectSettings { *; }

# Keep Jetpack Glance & Palette internals for home screen widgets
-keep class androidx.glance.** { *; }
-dontwarn androidx.glance.**
-keep class androidx.palette.** { *; }

# Keep Liquid Glass backdrop library internals
-keep class com.kyant.backdrop.** { *; }
-dontwarn com.kyant.backdrop.**

# Keep WebView @JavascriptInterface callbacks
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# Preserve line numbers for readable crash reports
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
-keepattributes *Annotation*
-keepattributes Signature
-keepattributes EnclosingMethod
-keepattributes InnerClasses

# Suppress harmless warnings for optional Android/JVM/AndroidX classes
-dontwarn org.jetbrains.annotations.**
-dontwarn org.jspecify.annotations.**
-dontwarn org.checkerframework.**
-dontwarn com.google.j2objc.annotations.**
-dontwarn javax.annotation.**
-dontwarn javax.lang.model.**
-dontwarn java.lang.invoke.**
-dontwarn org.slf4j.**
-dontwarn sun.misc.Unsafe
-dontwarn androidx.window.**
-dontwarn org.codehaus.mojo.animal_sniffer.**
-dontwarn kotlin.Metadata
