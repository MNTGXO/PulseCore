# Keep Kotlin Serialization generated metadata & serializers
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt

-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.mntgxo.pulsecore.model.**$$serializer { *; }
-keepclassmembers class com.mntgxo.pulsecore.model.** {
    *** Companion;
}
-keepclasseswithmembers class com.mntgxo.pulsecore.model.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Keep WorkManager worker constructors
-keep class * extends androidx.work.CoroutineWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}

# Keep Service and BroadcastReceiver classes
-keep class com.mntgxo.pulsecore.service.** { *; }
