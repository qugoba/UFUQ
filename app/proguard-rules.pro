# Release shrinking rules (R8, Phase 5). Most libraries ship their own consumer rules; these cover
# what they don't.

# youtubedl-android maps yt-dlp's JSON with Jackson reflection and finds its own classes by name.
-keep class com.yausername.** { *; }
-keep class com.fasterxml.jackson.** { *; }
-dontwarn com.fasterxml.jackson.**
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# The library unpacks Python and FFmpeg with Apache Commons Compress/IO; parts of them refer to
# optional codecs that aren't on Android.
-dontwarn org.apache.commons.compress.**
-dontwarn org.tukaani.xz.**
-dontwarn org.brotli.dec.**
-dontwarn com.github.luben.zstd.**
-dontwarn org.objectweb.asm.**

# Stack traces of release builds stay readable with the mapping file, without file names.
-keepattributes LineNumberTable
-renamesourcefileattribute SourceFile
