# Keep Android components & JobService
-keep class com.openai.pixivbatchbookmark.MainActivity { *; }
-keep class com.openai.pixivbatchbookmark.WallpaperRotation { *; }

# Keep Kotlin coroutines & metadata essentials
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod
-dontwarn kotlinx.coroutines.**
-dontwarn top.yukonga.miuix.**
-dontwarn com.kyant.backdrop.**
-dontwarn android.graphics.RuntimeShader
