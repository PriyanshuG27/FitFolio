# FitFolio Release ProGuard / R8 Rules

# Strip verbose, debug, and info logs in release builds to avoid leaking paths or wardrobe state
-assumenosideeffects class android.util.Log {
    public static boolean isLoggable(java.lang.String, int);
    public static int v(...);
    public static int d(...);
    public static int i(...);
}

# Preserve Kotlinx Serialization metadata and Nav3 @Serializable NavKey classes
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt

-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}

-keep,includedescriptorclasses class com.fitfolio.navigation.**$$serializer { *; }
-keep class com.fitfolio.navigation.FitFolioNavKey { *; }
-keep class * implements com.fitfolio.navigation.FitFolioNavKey {
    public static ** INSTANCE;
    *** Companion;
}
-keepclassmembers class com.fitfolio.navigation.** {
    *** Companion;
}
-keepclasseswithmembers class com.fitfolio.navigation.** {
    kotlinx.serialization.KSerializer serializer(...);
}
