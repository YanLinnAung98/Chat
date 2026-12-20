# Family Chat release (R8) keep rules.
# Conservative keeps: correctness over size. Most libraries ship consumer
# rules; these cover reflection/JNI-heavy surfaces (LiveKit/WebRTC, Firebase).
# A signed release build has not yet been device-tested — verify calls,
# sign-in, chat and profile upload on a release APK before distributing.

# Keep generic signatures / annotations used by Firebase & Kotlin reflection.
-keepattributes Signature
-keepattributes *Annotation*
-keepattributes InnerClasses
-keepattributes EnclosingMethod
-keepattributes SourceFile,LineNumberTable

# LiveKit + WebRTC (JNI / reflection heavy).
-keep class io.livekit.** { *; }
-keep interface io.livekit.** { *; }
-keep class org.webrtc.** { *; }
-keep interface org.webrtc.** { *; }
-dontwarn io.livekit.**
-dontwarn org.webrtc.**

# Firebase (Auth / Firestore / Messaging / Storage model mapping).
-keep class com.google.firebase.** { *; }
-keep interface com.google.firebase.** { *; }
-dontwarn com.google.firebase.**
-keep class com.google.android.gms.** { *; }
-dontwarn com.google.android.gms.**

# Jetpack Compose runtime (consumer rules exist; keep is a safety net).
-keep class androidx.compose.runtime.** { *; }
-dontwarn androidx.compose.**

# Coil image loading.
-keep class coil.** { *; }
-dontwarn coil.**

# App entry points referenced from the manifest / FCM service.
-keep class com.yan.familychat.MainActivity { *; }
-keep class com.yan.familychat.FamilyChatMessagingService { *; }
