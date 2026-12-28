# TDLib JNI bindings (called directly from native libtdjni.so)
-keep class org.drinkless.tdlib.** { *; }
-keepclassmembers class org.drinkless.tdlib.** { *; }

# Keep kotlinx.serialization generated serializers & descriptors
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** { *** Companion; }
-keepclasseswithmembers class kotlinx.serialization.json.** { kotlinx.serialization.KSerializer serializer(...); }
-keep,includedescriptorclasses class com.cloudvault.app.**$$serializer { *; }
-keepclassmembers class com.cloudvault.app.** {
    *** Companion;
}
-keepclasseswithmembers class com.cloudvault.app.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Room & WorkManager reflection safety
-keep class * extends androidx.room.RoomDatabase
-keep class com.cloudvault.app.data.local.entity.** { *; }
-keep class com.cloudvault.app.data.local.dao.** { *; }

# ML Kit Text Recognition
-keep class com.google.mlkit.** { *; }
-dontwarn com.google.mlkit.**

# OkHttp / optional dependencies
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
-dontwarn org.bouncycastle.**
