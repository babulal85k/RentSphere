# R8 / Proguard configuration for RentSphere

# Preserve generic signatures and annotations
-keepattributes Signature
-keepattributes *Annotation*
-keepattributes EnclosingMethod
-keepattributes InnerClasses

# Preserve Firebase and data models for Firestore deserialization
-keep class com.rentsphere.app.data.model.** { *; }
-keepclassmembers class com.rentsphere.app.data.model.** {
    <init>(...);
    <fields>;
    <methods>;
}

# Preserve Coil image loader components
-keep class io.coilkt.** { *; }
