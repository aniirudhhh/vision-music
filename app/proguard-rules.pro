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
-dontwarn coil3.**
-dontwarn dev.chrisbanes.haze.**
