# Instrumentation references these APIs across APK boundaries. These rules apply only to
# the isolated staging variant; production release/next APKs keep the full optimizer.
-keep class androidx.tracing.Trace { *; }
# AndroidX Test calls Kotlin facade classes that production R8 otherwise inlines away.
-keep class kotlin.** { *; }
-keep,allowoptimization class com.aksaxiterz.qrislistener.data.AppPreferences { public *; }
-keep,allowoptimization class com.aksaxiterz.qrislistener.data.ListenerSettings { public *; }
-keep,allowoptimization class com.aksaxiterz.qrislistener.data.NotificationEvent { public *; }
-keep,allowoptimization class com.aksaxiterz.qrislistener.data.UploadStatus { public *; }
-keep,allowoptimization class com.aksaxiterz.qrislistener.network.UploadWorker$Companion { public *; }
-keepclassmembers class com.aksaxiterz.qrislistener.network.UploadWorker {
    public static final com.aksaxiterz.qrislistener.network.UploadWorker$Companion Companion;
}
-keep,allowoptimization class com.aksaxiterz.qrislistener.network.WebhookUrlPolicy { public *; }
-keep,allowoptimization class com.aksaxiterz.qrislistener.service.ListenerForegroundService$Companion { public *; }
-keepclassmembers class com.aksaxiterz.qrislistener.service.ListenerForegroundService {
    public static final com.aksaxiterz.qrislistener.service.ListenerForegroundService$Companion Companion;
}
