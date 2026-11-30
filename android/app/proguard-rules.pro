# kotlinx.serialization keeps its generated serializers reachable through
# the @Serializable classes; nothing else here needs rules.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
