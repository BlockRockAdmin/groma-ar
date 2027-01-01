# GROMA — ProGuard / R8 Rules (Release)

# Keep kotlinx.serialization generated serializers & annotations
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.alessandro.roomscanpro.**$$serializer { *; }
-keepclassmembers class com.alessandro.roomscanpro.** {
    *** Companion;
}
-keepclasseswithmembers class com.alessandro.roomscanpro.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Keep Google ARCore JNI / native callbacks
-keep class com.google.ar.core.** { *; }
-keep interface com.google.ar.core.** { *; }
-dontwarn com.google.ar.core.**

# Keep CameraX & Guava ListenableFuture references
-keep class androidx.camera.** { *; }
-dontwarn com.google.common.util.concurrent.**
