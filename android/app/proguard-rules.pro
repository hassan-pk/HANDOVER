# kotlinx.serialization: keep generated serializers for @Serializable classes (routes, DTOs).
-keepattributes *Annotation*, InnerClasses
-keepclassmembers @kotlinx.serialization.Serializable class ** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
-if @kotlinx.serialization.Serializable class **
-keepclassmembers class <1>$Companion {
    kotlinx.serialization.KSerializer serializer(...);
}

# Compile-time-only annotations referenced by Guava (via ML Kit / CameraX); absent at runtime.
-dontwarn com.google.j2objc.annotations.RetainedWith
