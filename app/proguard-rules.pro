-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# Kotlinx Serialization
-keepclassmembers class * {
    @kotlinx.serialization.Serializable *;
}
-keep @kotlinx.serialization.Serializable class com.alexandrina.app.** { *; }
-keepclassmembers class com.alexandrina.app.**$$serializer { *; }

# Room Database & Entities
-keep class * extends androidx.room.RoomDatabase { *; }
-keep @androidx.room.Entity class com.alexandrina.app.data.db.** { *; }
-keep class com.alexandrina.app.data.db.ChapterSummaryRow { *; }

# PDFBox-Android & Jsoup
-keep class com.tom_roush.** { *; }
-dontwarn com.tom_roush.**
-dontwarn java.awt.**
-dontwarn javax.imageio.**
-dontwarn org.bouncycastle.**
-dontwarn org.apache.commons.logging.**
-keep class org.jsoup.** { *; }
-dontwarn org.jsoup.**
