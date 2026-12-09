# kotlinx.serialization keeps its generated serializers via its own consumer rules.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
# osmdroid
-dontwarn org.osmdroid.**
-keep class org.osmdroid.** { *; }
