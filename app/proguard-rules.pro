-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.pocketllm.chat.data.**$$serializer { *; }
-keepclassmembers class com.pocketllm.chat.data.** {
    *** Companion;
}
-keepclasseswithmembers class com.pocketllm.chat.data.** {
    kotlinx.serialization.KSerializer serializer(...);
}
