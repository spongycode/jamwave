# Keep JamWave data DTOs & Kotlinx Serialization models intact under R8.
-keepattributes *Annotation*,InnerClasses,Signature,Exceptions
-keep class com.spongycode.jamwave.data.** { *; }
-keepclasseswithmembers class * {
    kotlinx.serialization.KSerializer serializer(...);
}

# NewPipeExtractor uses Rhino JS evaluation and Protobuf-lite messages internally.
-keep class org.schabi.newpipe.extractor.** { *; }
-keep class org.mozilla.javascript.** { *; }
-keep class org.mozilla.classfile.ClassFileWriter
-keep class com.grack.nanojson.** { *; }
-keep class * extends com.google.protobuf.GeneratedMessageLite { *; }

-dontwarn org.mozilla.javascript.tools.**
-dontwarn java.beans.**
-dontwarn javax.script.**
-dontwarn jdk.dynalink.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn javax.annotation.**
