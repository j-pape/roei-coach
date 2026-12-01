# R8-regels voor de release-build (minify + resource shrinking). Aanvullend op proguard-android-optimize.txt en de
# consumer-regels die de bibliotheken zelf meeleveren (Room, CameraX, Media3, Compose, Play-services).

# MediaPipe Tasks: JNI roept Java-klassen en -velden aan op naam, en de protobuf-lite-berichten worden via reflectie gelezen.
-keep class com.google.mediapipe.** { *; }
-keep class com.google.protobuf.** { *; }
-keep class com.google.mediapipe.proto.** { *; }
-dontwarn com.google.mediapipe.**
-dontwarn com.google.protobuf.**
# Flogger (door MediaPipe gebruikt) zoekt de aanroeper via klassenamen op de stack; zonder deze regel crasht Graph.<clinit> met
# "no caller found on the stack for: FluentLogger" zodra R8 de klassen hernoemt (gevonden bij de release-test op de emulator).
-keep class com.google.common.flogger.** { *; }
-dontwarn com.google.common.flogger.**

# annotatie- en autovalue-bibliotheken die MediaPipe compileert maar niet meelevert
-dontwarn javax.annotation.**
-dontwarn com.google.auto.value.**
-dontwarn autovalue.shaded.**

# Room: de gegenereerde *_Impl-klassen worden via Class.forName gevonden (de Room-consumerregels dekken dit meestal; expliciet voor de zekerheid).
-keep class * extends androidx.room.RoomDatabase { *; }
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao class * { *; }

# Rekenkern: wordt door de app aangeroepen en bevat geen reflectie, maar JSON-velden worden met org.json op naam geschreven; geen extra regels nodig.

# Leesbare stacktraces bij een crash uit Play Console (mapping.txt zit in de AAB)
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
