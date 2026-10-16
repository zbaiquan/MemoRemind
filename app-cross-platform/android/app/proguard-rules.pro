# Flutter 引擎 / 插件注册
-keep class io.flutter.** { *; }
-keep class io.flutter.plugins.** { *; }
-dontwarn io.flutter.embedding.**

# flutter_secure_storage（Android Keystore 加密存储）
-keep class com.it_nomads.fluttersecurestorage.** { *; }

# speech_to_text（系统语音识别）
-keep class com.csdcorp.speech_to_text.** { *; }

# ota_update（应用内更新：下载 APK 并触发系统安装）
-keep class sk.fourq.otaupdate.** { *; }

# AndroidX / 反射相关
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod
-dontwarn androidx.**

# 保留原生方法（JNI）
-keepclasseswithmembernames class * {
    native <methods>;
}
