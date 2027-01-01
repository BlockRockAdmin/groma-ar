# GROMA (com.linkvibes.groma) — ProGuard / R8 Rules (Release)

# Keep kotlinx.serialization generated serializers & annotations
-keepattributes *Annotation*, InnerClasses, Signature
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.linkvibes.groma.domain.model.**$$serializer { *; }
-keepclassmembers class com.linkvibes.groma.domain.model.** {
    *** Companion;
}
-keepclasseswithmembers class com.linkvibes.groma.domain.model.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Keep Google ARCore JNI / native callbacks
-keep class com.google.ar.core.** { *; }
-keep interface com.google.ar.core.** { *; }
-dontwarn com.google.ar.core.**

# Keep CameraX & Guava ListenableFuture references
-keep class androidx.camera.** { *; }
-dontwarn com.google.common.util.concurrent.**
