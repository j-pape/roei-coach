# R8 rules for the release build (minify + resource shrinking). In addition to proguard-android-optimize.txt and the
# consumer rules that the libraries ship themselves (Room, CameraX, Media3, Compose, Play services).

# MediaPipe Tasks: JNI calls Java classes and fields by name, and the protobuf-lite messages are read through reflection.
-keep class com.google.mediapipe.** { *; }
-keep class com.google.protobuf.** { *; }
-keep class com.google.mediapipe.proto.** { *; }
-dontwarn com.google.mediapipe.**
-dontwarn com.google.protobuf.**
# Flogger (used by MediaPipe) looks up the caller via class names on the stack; without this rule Graph.<clinit> crashes with
# "no caller found on the stack for: FluentLogger" as soon as R8 renames the classes (found in the release test on the emulator).
-keep class com.google.common.flogger.** { *; }
-dontwarn com.google.common.flogger.**

# annotation and autovalue libraries that MediaPipe compiles against but does not ship
-dontwarn javax.annotation.**
-dontwarn com.google.auto.value.**
-dontwarn autovalue.shaded.**

# Room: the generated *_Impl classes are found via Class.forName (the Room consumer rules usually cover this; explicit to be safe).
-keep class * extends androidx.room.RoomDatabase { *; }
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao class * { *; }

# Computation core: called by the app and contains no reflection, but JSON fields are written by name with org.json; no extra rules needed.

# Readable stack traces for a crash from Play Console (mapping.txt is in the AAB)
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
