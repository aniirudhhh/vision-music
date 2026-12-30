-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod,SourceFile,LineNumberTable
-keep class com.visionmusic.app.data.** { *; }
-keep,includedescriptorclasses class com.visionmusic.app.**$$serializer { *; }
-keepclassmembers enum com.visionmusic.app.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
-keep public class com.visionmusic.app.MainActivity { *; }
-keep public class com.visionmusic.app.VisionMusicApp { *; }
-keep public class com.visionmusic.app.player.MusicPlaybackService { *; }
-keep public class com.visionmusic.app.widget.MusicWidgetProvider { *; }
-keep class org.schabi.newpipe.** { *; }
-keep class org.mozilla.** { *; }
-keep class com.grack.nanojson.** { *; }
-keep class org.jsoup.** { *; }
-dontwarn org.mozilla.**
-dontwarn org.schabi.newpipe.**
-dontwarn org.jsoup.**
-dontwarn javax.annotation.**
-dontwarn java.lang.invoke.**
-dontwarn java.nio.file.**
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-keep class androidx.media3.session.** { *; }
-dontwarn androidx.media3.**
# WorkManager creates its generated Room database & workers via reflection under R8
-keep class androidx.work.impl.WorkDatabase_Impl { public <init>(); }
-keep class * extends androidx.work.ListenableWorker { public <init>(android.content.Context, androidx.work.WorkerParameters); }
-dontwarn androidx.work.**
# ONNX Runtime JNI bridge for optional downloadable AutoMix beat/vocal models
-keep class ai.onnxruntime.** { *; }
-keepclasseswithmembernames,includedescriptorclasses class * { native <methods>; }
-dontwarn ai.onnxruntime.**
-dontwarn coil3.**
-dontwarn dev.chrisbanes.haze.**
