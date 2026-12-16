-dontwarn okhttp3.**
-dontwarn okio.**
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod
-keep class androidx.annotation.Keep
-keep @androidx.annotation.Keep class * {*;}
-keepclassmembers @androidx.annotation.Keep class * {*;}
-keep class com.mrluma.maya.data.** { *; }
-keep class androidx.credentials.** { *; }

