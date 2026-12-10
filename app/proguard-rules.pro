# ─────────────────────────────────────────────────────────────
# 叙乐 R8 规则
#
# 目标：允许收缩/混淆，但把「运行期按名字找」的部分全部钉住。
# 出问题的地方基本就三类：Media3 的 session/service、反射字段、JSON。
# ─────────────────────────────────────────────────────────────

# ── AndroidX Media3 ──
# MediaSessionService 由系统按类名绑定，混淆后报「service not found」
-keep class com.xxxxlol.music.player.PlaybackService { *; }
-keep class com.xxxxlol.music.MainActivity { *; }
-keep class com.xxxxlol.music.DownloadsActivity { *; }
-keep class com.xxxxlol.music.SelectionActivity { *; }
-keep class com.xxxxlol.music.WenlioApp { *; }

# Media3 内部有大量 @UnstableApi 的反射与 JNI 回调
-keep class androidx.media3.** { *; }
-dontwarn androidx.media3.**

# ── Kotlin 协程 ──
-keepclassmembers class kotlinx.coroutines.** { volatile <fields>; }
-dontwarn kotlinx.coroutines.**

# ── OkHttp / Okio ──
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# ── Coil ──
-dontwarn coil3.**

# ── 我们的数据模型 ──
# Track / MusicLibrary 等会在 JSON 与 SQLite 之间来回序列化
-keep class com.xxxxlol.music.data.** { *; }
-keep class com.xxxxlol.music.player.PlaybackStateStore** { *; }

# 枚举的 values()/valueOf() 被反射调用
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# Parcelable / Serializable（Activity 传参、Bundle）
-keepclassmembers class * implements android.os.Parcelable {
    public static final android.os.Parcelable$Creator *;
}
-keepclassmembers class * implements java.io.Serializable {
    static final long serialVersionUID;
    private static final java.io.ObjectStreamField[] serialPersistentFields;
    private void writeObject(java.io.ObjectOutputStream);
    private void readObject(java.io.ObjectInputStream);
    java.lang.Object writeReplace();
    java.lang.Object readResolve();
}

# 保留行号，堆栈可读（崩溃定位用）
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
