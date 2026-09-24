# kotlinx.serialization: keep generated serializers of the shared models and navigation routes.
-keepattributes *Annotation*, InnerClasses
-keepclassmembers class app.taigaclient.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class app.taigaclient.**$$serializer { *; }
-dontwarn org.slf4j.**
