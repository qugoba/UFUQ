# youtubedl-android maps yt-dlp JSON with Jackson reflection.
-keep class com.yausername.** { *; }
-keep class com.fasterxml.jackson.databind.** { *; }
-dontwarn com.fasterxml.jackson.databind.**
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# Full keep rules are finalized in Phase 5 (release hardening).
