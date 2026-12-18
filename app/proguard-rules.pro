# Release shrinking rules (R8, Phase 5). Most libraries ship their own consumer rules; these cover
# what they don't.

# youtubedl-android maps yt-dlp's JSON with Jackson reflection and finds its own classes by name.
-keep class com.yausername.** { *; }
-keep class com.fasterxml.jackson.** { *; }
-dontwarn com.fasterxml.jackson.**
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# The library unpacks Python and FFmpeg with Apache Commons Compress/IO; ExtraFieldUtils instantiates
# ZipExtraField subclasses (AsiExtraField, etc.) via reflection, and parts refer to optional codecs.
-keep class org.apache.commons.compress.archivers.zip.** { *; }
-dontwarn org.apache.commons.compress.**
-dontwarn org.tukaani.xz.**
-dontwarn org.brotli.dec.**
-dontwarn com.github.luben.zstd.**
-dontwarn org.objectweb.asm.**

# NewPipeExtractor uses Mozilla Rhino for YouTube JS signature/n-param deobfuscation.
-keep class org.mozilla.javascript.** { *; }
-keep class org.mozilla.classfile.ClassFileWriter
-dontwarn org.mozilla.javascript.**
-dontwarn org.mozilla.classfile.**
-dontwarn org.schabi.newpipe.extractor.**

# Stack traces of release builds stay readable with the mapping file, without file names.
-keepattributes LineNumberTable
-renamesourcefileattribute SourceFile
