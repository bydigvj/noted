# Room Database, Entities, DAOs, TypeConverters, and Generated Implementations
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao interface * { *; }
-keep class com.briefradar.app.data.db.** { *; }
-keepclassmembers class * {
    @androidx.room.TypeConverter <methods>;
}

# AI, Assistant, Flow, and Capture Data Models
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod
-keep class com.briefradar.app.ai.** { *; }
-keep class com.briefradar.app.assistant.** { *; }
-keep class com.briefradar.app.capture.** { *; }
-keep class com.briefradar.app.flow.** { *; }
-keep class com.briefradar.app.reminder.** { *; }
-keep class com.briefradar.app.widget.** { *; }
-keep class kotlin.Metadata { *; }

# Kotlinx Serialization (if present transitively)
-keepattributes RuntimeVisibleAnnotations,AnnotationDefault
-keepclassmembers class kotlinx.serialization.json.** { *; }
-if @kotlinx.serialization.Serializable class **
-keepclassmembers class <1> {
    static <1>$Companion Companion;
}

# LiteRT-LM / TensorFlow Lite / MediaPipe / ML Kit Native JNI & Callbacks
-keep class com.google.ai.edge.litertlm.** { *; }
-keep class com.google.mediapipe.** { *; }
-keep class com.google.mlkit.** { *; }
-keepclasseswithmembers class * {
    native <methods>;
}
-dontwarn com.google.mlkit.genai.**
-dontwarn com.google.mediapipe.**
-dontwarn org.tensorflow.**

# Android Entry Points (Services, Receivers, TileService, WorkManager, Glance Widgets)
-keep public class * extends android.service.notification.NotificationListenerService
-keep public class * extends android.content.BroadcastReceiver
-keep public class * extends android.service.quicksettings.TileService
-keep public class * extends androidx.work.multiprocess.RemoteWorkerService
-keep public class * extends androidx.work.multiprocess.RemoteCoroutineWorker
-keep public class * extends androidx.glance.appwidget.GlanceAppWidget
-keep public class * extends androidx.glance.appwidget.GlanceAppWidgetReceiver
-keep public class * implements androidx.glance.appwidget.action.ActionCallback {
    public <init>();
}
