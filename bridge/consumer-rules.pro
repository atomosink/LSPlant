# LSPlant generates DEX calls to this public callback and stores its owner.
-keep class io.github.atomosink.lsplant.bridge.HookRecord { public java.lang.Object callback(java.lang.Object[]); }
# JNI names and registration signatures must survive shrinking/obfuscation.
-keep class io.github.atomosink.lsplant.bridge.NativeBridge { *; }
