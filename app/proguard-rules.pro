# The source is public: hiding names gains nothing and makes crash reports unreadable.
-dontobfuscate

# Started by class name from the phone's shell (app_process), so nothing in the app refers to it.
-keep class com.salespipeline.dialer.shell.** { *; }
-keep class com.salespipeline.dialer.recorder.** { *; }

# Pairing with the phone's own debugging service: native code and reflection.
-keep class io.github.muntashirakon.** { *; }
-keep class org.conscrypt.** { *; }
-keepclasseswithmembernames class * { native <methods>; }
-dontwarn org.conscrypt.**
-dontwarn io.github.muntashirakon.**
-dontwarn org.bouncycastle.**
-dontwarn android.sun.**
-dontwarn sun.**
-dontwarn javax.annotation.**
-dontwarn com.google.errorprone.**
