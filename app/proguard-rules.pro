# ==============================================================================
# FlowBox 1.0 — R8 / ProGuard Hardening & Reflection/JNI Keep Rules
# ==============================================================================

# Preserve stack trace line numbers & source file attributes for diagnostics
-keepattributes SourceFile,LineNumberTable
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# ------------------------------------------------------------------------------
# Domain Models & Kotlinx Serialization
# ------------------------------------------------------------------------------
-keep class com.flowbox.core.model.** { *; }
-keep class com.flowbox.core.data.RemoteCredentials { *; }
-keep class com.flowbox.core.data.RemoteCredentials$** { *; }

-keep,includedescriptorclasses class com.flowbox.**$$serializer { *; }
-keepclassmembers class com.flowbox.** {
    *** Companion;
}
-keepclasseswithmembers class com.flowbox.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keepattributes RuntimeVisibleAnnotations,AnnotationDefault
-dontwarn kotlinx.serialization.**

# ------------------------------------------------------------------------------
# Room Database, Entities & DAOs
# ------------------------------------------------------------------------------
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao interface * { *; }
-keep class com.flowbox.core.data.db.** { *; }
-dontwarn androidx.room.paging.**

# ------------------------------------------------------------------------------
# WorkManager Workers & CoroutineWorker Reflection Instantiation
# ------------------------------------------------------------------------------
-keep public class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
-keep class com.flowbox.feature.cloud.transfer.CloudTransferWorker { *; }
-keep class com.flowbox.feature.downloads.ScheduledDownloadWorker { *; }

# ------------------------------------------------------------------------------
# AndroidX Security Crypto / Google Tink
# ------------------------------------------------------------------------------
-keep class androidx.security.crypto.** { *; }
-keep class com.google.crypto.tink.** { *; }
-dontwarn com.google.crypto.tink.**

# ------------------------------------------------------------------------------
# youtubedl-android (yt-dlp + FFmpeg + aria2c + commons-compress + Jackson)
# ------------------------------------------------------------------------------
-keep class com.yausername.** { *; }
-keep class com.yausername.youtubedl_android.** { *; }
-keep class com.yausername.youtubedl_common.** { *; }
-keep class com.yausername.ffmpeg.** { *; }
-keep class com.yausername.aria2c.** { *; }
-keep class org.apache.commons.** { *; }
-keep class com.fasterxml.jackson.** { *; }
-dontwarn com.yausername.**
-dontwarn com.fasterxml.jackson.**
-dontwarn org.apache.commons.**
-dontwarn org.tukaani.**

# ------------------------------------------------------------------------------
# libtorrent4j (SWIG JNI native methods & alert classes)
# ------------------------------------------------------------------------------
-keep class org.libtorrent4j.** { *; }
-keepclasseswithmembernames class org.libtorrent4j.** {
    native <methods>;
}
-dontwarn org.libtorrent4j.**

# ------------------------------------------------------------------------------
# SMBJ (SMB2/3 protocol, crypto providers, MBassador event bus)
# ------------------------------------------------------------------------------
-keep class com.hierynomus.** { *; }
-keep class net.engio.mbassy.** { *; }
-keep class org.bouncycastle.** { *; }
-dontwarn com.hierynomus.**
-dontwarn net.engio.mbassy.**
-dontwarn org.bouncycastle.**
-dontwarn javax.naming.**
-dontwarn java.lang.management.**
-dontwarn org.ietf.jgss.**
-dontwarn javax.security.auth.kerberos.**

# ------------------------------------------------------------------------------
# Sardine-Android (WebDAV + SimpleXML serialization)
# ------------------------------------------------------------------------------
-keep class com.thegrizzlylabs.sardineandroid.** { *; }
-keep class org.simpleframework.xml.** { *; }
-keepclassmembers,allowobfuscation class * {
    @org.simpleframework.xml.* <fields>;
    @org.simpleframework.xml.* <methods>;
}
-dontwarn com.thegrizzlylabs.sardineandroid.**
-dontwarn org.simpleframework.xml.**
-dontwarn javax.xml.stream.**

# ------------------------------------------------------------------------------
# NanoHTTPD (LocalRemoteStreamProxy)
# ------------------------------------------------------------------------------
-keep class fi.iki.elonen.** { *; }
-dontwarn fi.iki.elonen.**

# ------------------------------------------------------------------------------
# Zip4j (Archive inspection & safe extraction)
# ------------------------------------------------------------------------------
-keep class net.lingala.zip4j.** { *; }
-dontwarn net.lingala.zip4j.**

# ------------------------------------------------------------------------------
# AndroidX Media3 (ExoPlayer, HLS, DASH, MediaSession, Transformer)
# ------------------------------------------------------------------------------
-keep class androidx.media3.** { *; }
-dontwarn androidx.media3.**

# ------------------------------------------------------------------------------
# OkHttp & Okio
# ------------------------------------------------------------------------------
-keepattributes Signature
-keepattributes *Annotation*
-keep class okhttp3.** { *; }
-keep interface okhttp3.** { *; }
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
-dontwarn org.slf4j.**
-dontwarn java.awt.**
-dontwarn javax.swing.**
