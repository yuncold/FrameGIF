# JNI resolves these classes and callbacks by name, including callbacks from native threads.
-keep class com.arthenica.ffmpegkit.FFmpegKitConfig { *; }
-keep class com.arthenica.ffmpegkit.AbiDetect { *; }

# Enum names are persisted in the queue, used for themes and passed to FFmpeg filters.
-keep enum com.yuncold.framegif.** { *; }
# Compose restores these editor value objects from saved instance state.
-keep class com.yuncold.framegif.** implements java.io.Serializable { *; }
