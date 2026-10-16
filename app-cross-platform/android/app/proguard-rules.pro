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

# sherpa-onnx（端侧语音识别，JNI 调用 onnxruntime 原生库，R8 fullMode 下务必保留）
# 原生 ASR 服务（NativeAsrService.kt）import com.k2fsa.sherpa.onnx.*
-keep class com.k2fsa.sherpa.onnx.** { *; }
-keep class sherpa.onnx.** { *; }

# package_info_plus / shared_preferences 等 plus 系列插件
-keep class dev.fluttercommunity.** { *; }

# AndroidX / 反射相关
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod
-dontwarn androidx.**

# 保留原生方法（JNI）
-keepclasseswithmembernames class * {
    native <methods>;
}
