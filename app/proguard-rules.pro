# ═══════════════════════════════════════════════════
# 🎵 Al Atheer — ProGuard Rules
# ═══════════════════════════════════════════════════

# ─── معلومات التصحيح ───
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
-keepattributes Signature
-keepattributes *Annotation*
-keepattributes EnclosingMethod
-keepattributes InnerClasses

# ─── NewPipeExtractor ───
-keep class org.schabi.newpipe.** { *; }
-keep class com.github.TeamNewPipe.** { *; }
-dontwarn org.schabi.newpipe.**
-dontwarn com.github.TeamNewPipe.**

# ─── OkHttp ───
-dontwarn okhttp3.**
-dontwarn okio.**
-keep class okhttp3.** { *; }
-keep class okio.** { *; }

# ─── ExoPlayer / Media3 ───
-keep class androidx.media3.** { *; }
-dontwarn androidx.media3.**

# ─── Glide ───
-keep public class * implements com.bumptech.glide.module.GlideModule
-keep class * extends com.bumptech.glide.module.AppGlideModule
-keep class com.bumptech.glide.** { *; }
-dontwarn com.bumptech.glide.**

# ─── Kotlin stdlib ───
-dontwarn kotlin.**
-dontwarn kotlinx.**
-keep class kotlin.** { *; }
-keepclassmembers class **$WhenMappings {
    <fields>;
}

# ─── Gson ───
-dontwarn sun.misc.**
-keep class com.google.gson.** { *; }

# ─── Rhino (JS engine) ───
-keep class org.mozilla.javascript.** { *; }
-keep class org.mozilla.classfile.** { *; }
-dontwarn org.mozilla.javascript.**
-dontwarn org.mozilla.classfile.**

# ─── jsoup ───
-keep class org.jsoup.** { *; }
-dontwarn org.jsoup.**

# ─── NanoJSON ───
-keep class com.grack.nanojson.** { *; }
-dontwarn com.grack.nanojson.**

# ─── NanoHTTPD ───
-keep class fi.iki.elonen.** { *; }
-dontwarn fi.iki.elonen.**

# ─── كلاسات التطبيق ───
-keep class com.abd.ytmusic.** { *; }
-keep class com.abd.ytmusic.AppIcons$* { *; }
-keep class com.abd.ytmusic.CapsuleManager$* { *; }
-keep class com.abd.ytmusic.SongItem$* { *; }

# ─── Parcelable ───
-keep class * implements android.os.Parcelable {
    public static final android.os.Parcelable$Creator *;
}
-keepclassmembers class * implements android.os.Parcelable {
    public static final android.os.Parcelable$Creator CREATOR;
}

# ─── Serializable ───
-keepclassmembers class * implements java.io.Serializable {
    static final long serialVersionUID;
    private static final java.io.ObjectStreamField[] serialPersistentFields;
    private void writeObject(java.io.ObjectOutputStream);
    private void readObject(java.io.ObjectInputStream);
    java.lang.Object writeReplace();
    java.lang.Object readResolve();
}

# ─── Android Components ───
-keep public class * extends android.app.Activity
-keep public class * extends android.app.Application
-keep public class * extends android.app.Service
-keep public class * extends android.content.BroadcastReceiver
-keep public class * extends android.content.ContentProvider

-keepclassmembers class * extends android.content.Context {
    public void *(android.view.View);
    public void *(android.view.MenuItem);
}

# ─── Resources ───
-keepclassmembers class **.R$* {
    public static <fields>;
}

# ─── WebView ───
-keepclassmembers class * extends android.webkit.WebViewClient {
    public void *(android.webkit.WebView, java.lang.String, android.graphics.Bitmap);
    public boolean *(android.webkit.WebView, java.lang.String);
}
-keepclassmembers class * extends android.webkit.WebChromeClient {
    public void *(android.webkit.WebView, java.lang.String);
}

# ─── javax.script ───
-dontwarn javax.script.**
-dontwarn java.lang.invoke.**
-keep class javax.script.** { *; }