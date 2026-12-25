# WebRTC (kolibri-sdk calls) looks up its JNI helper by name when the native library loads;
# the SDK's consumer rules keep only livekit.org.webrtc (KOLIBRI_SDK_GAPS.md).
-keep class livekit.org.jni_zero.** { *; }
-dontwarn livekit.org.jni_zero.**
