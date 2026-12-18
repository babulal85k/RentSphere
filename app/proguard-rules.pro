# R8 / ProGuard configuration for RentSphere Release Builds
# R8 Full Mode is enabled by default on AGP 8.7+.

# Preserve generic signatures and annotations required for Firestore & Kotlin metadata
-keepattributes Signature
-keepattributes *Annotation*
-keepattributes EnclosingMethod
-keepattributes InnerClasses

# Preserve RentSphere Firestore data models for reflective document deserialization
-keep class com.rentsphere.app.data.model.** { *; }

# Preserve manifest-registered Firebase Messaging Service
-keep class com.rentsphere.app.util.RentSphereFirebaseMessagingService { *; }

# Coil 3 ships its own consumer rules; PlatformContext is an Android Kotlin typealias
-dontwarn coil3.PlatformContext

# Official Razorpay Android Checkout SDK ProGuard rules
-keepattributes JavascriptInterface
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class com.razorpay.** { *; }
-dontwarn com.razorpay.**
-keepclassmembers class * implements com.razorpay.PaymentResultWithDataListener {
    public void onPaymentSuccess(java.lang.String, com.razorpay.PaymentData);
    public void onPaymentError(int, java.lang.String, com.razorpay.PaymentData);
}

# Strip verbose and debug logs in release builds
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
}
