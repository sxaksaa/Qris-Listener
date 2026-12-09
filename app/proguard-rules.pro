# WorkManager stores worker class names across app updates and constructs workers by reflection.
# Keep the existing name and public factory constructor while optimizing the implementation.
-keep,allowoptimization class com.aksaxiterz.qrislistener.network.UploadWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}

# Tink's optional Error Prone annotations are compile-time metadata, not runtime dependencies.
# Suppress only the four annotation types reported by R8, not missing classes generally.
-dontwarn com.google.errorprone.annotations.CanIgnoreReturnValue
-dontwarn com.google.errorprone.annotations.CheckReturnValue
-dontwarn com.google.errorprone.annotations.Immutable
-dontwarn com.google.errorprone.annotations.RestrictedApi
