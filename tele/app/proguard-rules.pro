-keep class io.lucarne.tv.data.** { *; }
-keepclassmembers class kotlinx.serialization.json.** { *** Companion; }
-dontwarn org.bouncycastle.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
-keep class androidx.media3.decoder.ffmpeg.** { *; }

# A11yTrim : liste des services d'accessibilité vue par Compose
-keepnames class androidx.compose.ui.platform.AndroidComposeView
-keepnames class androidx.compose.ui.platform.AndroidComposeViewAccessibilityDelegateCompat
-keepclassmembers class androidx.compose.ui.platform.AndroidComposeViewAccessibilityDelegateCompat { java.util.List enabledServices; }
