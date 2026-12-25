# Room, Hilt, WorkManager, CameraX, ML Kit and kotlinx.serialization ship their own rules.

# ONNX Runtime ships no rules. Its native code finds these classes by name.
-keep class ai.onnxruntime.** { *; }

# Foldable support that androidx.window uses on phones that have it. It isn't in the SDK.
-dontwarn androidx.window.extensions.**
-dontwarn androidx.window.sidecar.**

# Enums are stored in the database and settings by name.
-keepclassmembers enum my.ondi.** { *; }

# Belt and braces: strip debug and verbose logging from release builds.
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
}
