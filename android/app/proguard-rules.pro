# CameraX provides its own consumer rules.
# Keep native ORT entry points and Java bindings used by JNI.
-keep class ai.onnxruntime.** { *; }
