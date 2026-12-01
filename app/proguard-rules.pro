# Artu has no reflection-based serialization: org.json-free, hand-written JSON in :core.
# Keep the Android components declared in the manifest (R8 does this automatically) and Media3's own rules apply.
-keepattributes SourceFile,LineNumberTable
-dontwarn org.jetbrains.annotations.**
