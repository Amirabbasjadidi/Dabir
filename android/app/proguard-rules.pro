# Rules are added per dependency as needed.

# sherpa-onnx reads its config objects from native code by field name.
-keep class com.k2fsa.sherpa.onnx.** { *; }
