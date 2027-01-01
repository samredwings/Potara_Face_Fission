# JNI resolves this class and its external method names from native code.
-keep class com.potara.facefission.NativePipe { *; }
-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}

# Native/Android callbacks and serialized model configuration retain their signatures.
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod
