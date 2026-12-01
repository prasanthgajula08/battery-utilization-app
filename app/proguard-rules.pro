# Keep kotlinx.serialization runtime & metadata under R8
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep class com.voltpulse.app.model.** { *; }

# Keep WorkManager worker classes and receivers
-keep class com.voltpulse.app.monitor.** { *; }
