# Add project specific ProGuard rules here.
-keepattributes *Annotation*, InnerClasses
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# @Serializable classes live in model, data and quick; keep their generated
# serializers so saved designs, bundles and ToDo items still decode.
-keep,includedescriptorclasses class com.lockcanvas.app.**$$serializer { *; }
-keepclassmembers class com.lockcanvas.app.** {
    *** Companion;
}
-keepclasseswithmembers class com.lockcanvas.app.** {
    kotlinx.serialization.KSerializer serializer(...);
}
