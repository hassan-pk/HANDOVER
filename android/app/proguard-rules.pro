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

# ML Kit (and Firebase-style) component registrars are instantiated reflectively from manifest
# metadata by ComponentDiscovery. R8 full mode keeps the class names (consumer rules) but strips
# the no-arg constructor and getComponents(), so BarcodeScanning.getClient() found no component
# and crashed with an NPE when the QR scanner opened (preview/release builds only).
-keep class * implements com.google.firebase.components.ComponentRegistrar {
    <init>();
    public java.util.List getComponents();
}
