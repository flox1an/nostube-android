# Keep kotlinx.serialization & Room & Nostr models
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** { *** Companion; }
-keepclasseswithmembers class kotlinx.serialization.json.** { kotlinx.serialization.KSerializer serializer(...); }
-keep,includedescriptorclasses class be.nostu.android.core.nostr.**$$serializer { *; }
-keepclassmembers class be.nostu.android.core.nostr.** { *** Companion; }
-keepclasseswithmembers class be.nostu.android.core.nostr.** { kotlinx.serialization.KSerializer serializer(...); }
