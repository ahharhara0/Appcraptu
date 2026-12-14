# Sentinel AI Release R8 Rules

# Keep Retrofit interfaces & Moshi DTOs
-keepattributes Signature,InnerClasses,EnclosingMethod,RuntimeVisibleAnnotations,RuntimeVisibleParameterAnnotations
-keepclassmembers class com.example.data.remote.** { *; }
-keep class com.example.data.remote.**Dto { *; }
-keepclassmembers class * {
    @com.squareup.moshi.Json <fields>;
}
-keep @interface com.squareup.moshi.JsonClass
-keepclassmembers @com.squareup.moshi.JsonClass class * { *; }

# Keep Room entities & generated implementations
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class * { *; }
-dontwarn androidx.room.**

# Keep WorkManager Workers
-keepclassmembers class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}

# OkHttp / Conscrypt optional warnings
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# Coroutines & Firebase AI Logic safety
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler
-keepclassmembers class * implements kotlinx.coroutines.CoroutineExceptionHandler { *; }
-keep class com.google.firebase.ai.** { *; }
-keep class com.google.firebase.appcheck.** { *; }

# Strip debug/verbose Log calls in release
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}

