-keepattributes *Annotation*,InnerClasses,EnclosingMethod,Signature,RuntimeVisibleAnnotations,RuntimeVisibleParameterAnnotations

-keep class com.solana.mobilewalletadapter.** { *; }
-keep class com.solana.** { *; }
-dontwarn com.solana.mobilewalletadapter.**

-if @kotlinx.serialization.Serializable class **
-keepclassmembers class <1> {
    static <1>$Companion Companion;
}

-if @kotlinx.serialization.internal.NamedCompanion class **
-keepclassmembers class <1> {
    static <1>$Companion Companion;
}

-keepclasseswithmembers class com.scanbeforeyoubuy.** {
    kotlinx.serialization.KSerializer serializer(...);
}

-keep,includedescriptorclasses class com.scanbeforeyoubuy.**$$serializer { *; }
-keepclassmembers class com.scanbeforeyoubuy.** {
    *** Companion;
}
-keep class com.scanbeforeyoubuy.data.ScanEntity { *; }
-keep class com.scanbeforeyoubuy.data.ScanDatabase { *; }
-keep class * extends androidx.room.RoomDatabase { *; }
-keep class androidx.room.** { *; }
