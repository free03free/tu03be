# No JavaScript interface and no reflection-based third-party libraries are used.
# Keep Android component constructors/entry points handled by the Android Gradle plugin.

# Vosk + JNA (تحكم صوتي): تعتمد على JNI/انعكاس
-keep class com.sun.jna.** { *; }
-keepclassmembers class * extends com.sun.jna.** { public *; }
-keep class org.vosk.** { *; }
-dontwarn java.awt.**
