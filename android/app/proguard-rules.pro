# ProGuard / R8 Rules for Safar Tracking (com.kangekie.safartracking)

# Repackage & optimize classes cleanly in release
-allowaccessmodification
-repackageclasses 'o'

# Strip verbose debug logs from release APK/AAB
-assumenosideeffects class android.util.Log {
    public static boolean isLoggable(java.lang.String, int);
    public static int v(...);
    public static int d(...);
    public static int i(...);
}

# Keep enum values()/valueOf() used during manual Firestore serialization
-keepclassmembers enum com.konvoiku.touring.model.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# Keep FileProvider & ViewModel factory constructors
-keep class androidx.core.content.FileProvider { *; }
-keepclassmembers class * extends androidx.lifecycle.ViewModel {
    <init>(...);
}

# Keep osmdroid reflection/tile provider classes
-keep class org.osmdroid.** { *; }
-dontwarn org.osmdroid.**

# Keep Firebase / OkHttp / Coroutines compatibility
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn javax.annotation.**
-dontwarn org.codehaus.mojo.animal_sniffer.IgnoreJRERequirement

# Preserve stack trace line numbers for crash diagnostics without leaking local variables
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
