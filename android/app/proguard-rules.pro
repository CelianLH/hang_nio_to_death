-keepattributes *Annotation*, InnerClasses, Signature
-dontnote kotlinx.serialization.AnnotationsKt

-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.shuto.happyvalley.niopowerswapassist.**$$serializer {
    *;
}
-keepclassmembers class com.shuto.happyvalley.niopowerswapassist.** {
    *** Companion;
}
-keepclasseswithmembers class com.shuto.happyvalley.niopowerswapassist.** {
    kotlinx.serialization.KSerializer serializer(...);
}

-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

-dontwarn org.slf4j.**
-dontwarn javax.annotation.**
