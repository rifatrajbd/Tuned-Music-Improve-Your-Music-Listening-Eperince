# NewPipeExtractor uses reflection / Rhino JS engine internals
-keep class org.schabi.newpipe.extractor.** { *; }
-keep class org.mozilla.javascript.** { *; }
-dontwarn org.mozilla.javascript.**
-dontwarn org.schabi.newpipe.extractor.**

# kotlinx.serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class **$$serializer { *; }
-keepclasseswithmembers class com.tunedplus.music.** {
    @kotlinx.serialization.Serializable <fields>;
}

# Retrofit / OkHttp
-dontwarn okhttp3.**
-dontwarn retrofit2.**
-keepattributes Signature, Exceptions

# NewPipeExtractor's other dependencies (JSON parser, HTML parser) and optional JDK APIs
# that Rhino references but Android doesn't have.
-keep class com.grack.nanojson.** { *; }
-dontwarn com.grack.nanojson.**
-keep class org.jsoup.** { *; }
-dontwarn org.jsoup.**
-dontwarn java.beans.**
-dontwarn javax.script.**
-dontwarn javax.lang.model.**
-dontwarn jdk.dynalink.**
-dontwarn org.slf4j.**
-dontwarn com.google.re2j.**
-dontwarn org.joda.time.**

# Kotlin coroutines / Media3 / Room ship their own rules. Keep enum names used in settings and
# backups (stored by name and read back with valueOf).
-keepclassmembers enum com.tunedplus.music.** { *; }

# Keep line numbers so crash reports stay readable.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
