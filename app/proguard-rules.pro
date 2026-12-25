# ProGuard / R8 keep rules for Collecto (com.musictracker.app)

# Preserve source file & line numbers for crash diagnostics
-keepattributes SourceFile,LineNumberTable,*Annotation*,Signature,InnerClasses,EnclosingMethod

# Room Database, Entities, DAOs, and generated implementations
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-keep @androidx.room.Dao interface *
-keep class com.musictracker.app.data.db.** { *; }

# kotlinx.serialization (JSON export/import, LAN sync envelopes, blend payloads)
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.musictracker.app.**$$serializer { *; }
-keepclassmembers class com.musictracker.app.** {
    *** Companion;
}
-keepclasseswithmembers class com.musictracker.app.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Ktor CIO client/server & coroutines
-keep class io.ktor.** { *; }
-dontwarn io.ktor.**
-dontwarn kotlinx.atomicfu.**
-dontwarn org.slf4j.**

# JmDNS (LAN mDNS discovery)
-keep class javax.jmdns.** { *; }
-dontwarn javax.jmdns.**

# Jetpack Glance AppWidgets
-keep class * extends androidx.glance.appwidget.GlanceAppWidgetReceiver
-keep class * extends androidx.glance.appwidget.GlanceAppWidget
-keep class com.musictracker.app.widget.** { *; }

# WorkManager Workers & BroadcastReceivers
-keep class * extends androidx.work.CoroutineWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
-keep class com.musictracker.app.tracking.** { *; }
-keep class com.musictracker.app.worker.** { *; }
