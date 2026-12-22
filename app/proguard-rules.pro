# kotlinx.serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class kotlinx.serialization.json.** { *** Companion; }
-keep,includedescriptorclasses class app.obdscanner.**$$serializer { *; }
-keepclassmembers class app.obdscanner.** { *** Companion; kotlinx.serialization.KSerializer serializer(...); }
