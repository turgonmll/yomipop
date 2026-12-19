# Kuromoji finds its dictionary files next to its own classes
# (Class.getResourceAsStream): renaming or moving them breaks that.
-keep class com.atilika.kuromoji.** { *; }
-dontwarn com.atilika.kuromoji.**
