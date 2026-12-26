-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.mahanoriginal.lecturescribe.data.remote.**$$serializer { *; }
-keepclassmembers class com.mahanoriginal.lecturescribe.data.remote.** {
    *** Companion;
}
-keepclasseswithmembers class com.mahanoriginal.lecturescribe.data.remote.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.mahanoriginal.lecturescribe.domain.model.**$$serializer { *; }
-keepclassmembers class com.mahanoriginal.lecturescribe.domain.model.** {
    *** Companion;
}
