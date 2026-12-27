# Keep names, so a crash report still reads like the code.
-dontobfuscate
-keepattributes SourceFile,LineNumberTable

# The Anthropic SDK brings parts meant for servers; the app doesn't use them and Android doesn't have them.
-dontwarn java.lang.management.**
-dontwarn javax.**
-dontwarn org.slf4j.**
-dontwarn org.bouncycastle.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
-dontwarn io.swagger.**
-dontwarn com.google.errorprone.annotations.**
-dontwarn java.beans.**
-dontwarn com.github.victools.**

# LiteRT, which runs portrait blur's models: its native code reaches back into these classes by name.
-keep class org.tensorflow.lite.** { *; }
-dontwarn org.tensorflow.lite.**
