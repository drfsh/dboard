# The IME service and activities are referenced from the manifest; AGP keeps those automatically.

# Voice typing: Vosk calls its native library through JNA, which finds classes and methods by name.
-keep class com.sun.jna.** { *; }
-keep class * extends com.sun.jna.** { *; }
-keep class * implements com.sun.jna.** { *; }
-keep class org.vosk.** { *; }
-dontwarn java.awt.**
