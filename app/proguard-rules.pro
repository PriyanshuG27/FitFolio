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

# Preserve Kotlinx Serialization DTOs in core:model, core:database, core:weather & core:ml
-keepclassmembers class com.fitfolio.core.model.** {
    *** Companion;
}
-keepclasseswithmembers class com.fitfolio.core.model.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.fitfolio.core.model.**$$serializer { *; }
-keepclassmembers class com.fitfolio.core.database.backup.** {
    *** Companion;
}
-keepclasseswithmembers class com.fitfolio.core.database.backup.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclassmembers class com.fitfolio.core.weather.** {
    *** Companion;
}
-keepclasseswithmembers class com.fitfolio.core.weather.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclassmembers class com.fitfolio.core.ml.** {
    *** Companion;
}
-keepclasseswithmembers class com.fitfolio.core.ml.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# ONNX Runtime Mobile (QNN + XNNPACK JNI)
-keep class ai.onnxruntime.** { *; }
-dontwarn ai.onnxruntime.**

# LiteRT 2.4.x (CompiledModel CPU + GPU JNI)
-keep class com.google.ai.edge.litert.** { *; }
-dontwarn com.google.ai.edge.litert.**

# LiteRT-LM 0.20.x (SmolVLM2 / Edge VLM JNI configs & callbacks — AAR lacks consumer proguard.txt)
-keep class com.google.ai.edge.litertlm.** { *; }
-keepclassmembers class com.google.ai.edge.litertlm.** { *; }
-dontwarn com.google.ai.edge.litertlm.**

# ML Kit Subject Segmentation & Vision
-keep class com.google.mlkit.vision.** { *; }
-keep class com.google.mlkit.common.** { *; }
-dontwarn com.google.mlkit.**

# MediaPipe Tasks Vision (FaceLandmarker JNI / Protobuf)
-keep class com.google.mediapipe.** { *; }
-dontwarn com.google.mediapipe.**

# ML Kit GenAI Prompt / Google AICore
-keep class com.google.mlkit.genai.** { *; }
-dontwarn com.google.mlkit.genai.**
-keep class com.google.android.apps.aicore.** { *; }
-dontwarn com.google.android.apps.aicore.**

# Jetpack Glance 1.2.0 (AppWidget Receiver, ActionCallback, & Kotlinx Serialization state)
-keep class * extends androidx.glance.appwidget.GlanceAppWidget
-keep class * extends androidx.glance.appwidget.GlanceAppWidgetReceiver
-keep class * implements androidx.glance.appwidget.action.ActionCallback {
    public <init>();
}
-keep class androidx.glance.** { *; }
-dontwarn androidx.glance.**
-keepclassmembers class com.fitfolio.widget.** {
    *** Companion;
}
-keepclasseswithmembers class com.fitfolio.widget.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# WorkManager & Hilt WorkerFactory reflection
-keep class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
-keep class * extends androidx.work.WorkerFactory
-keep class androidx.hilt.work.** { *; }

# OkHttp / Okio optional JVM/Android platform classes
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# AndroidX AppFunctions 1.0.0 generated service, inventories & serializable factories
-keep class * extends androidx.appfunctions.AppFunctionService { *; }
-keep class com.fitfolio.appfunctions.** { *; }
-dontwarn android.app.appfunctions.**
