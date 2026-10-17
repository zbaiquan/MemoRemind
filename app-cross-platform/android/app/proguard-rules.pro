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

# jnigen（shared_preferences_android 2.5+ / path_provider_android 2.3+ 等）
# 这些插件的 Dart 侧直接经 JNI 按「原始 JVM 描述符」调用 Kotlin suspend 方法，
# 例如 SharedPreferencesApiRegistrar.getAll(
#   String, List, kotlin.coroutines.Continuation):
# R8 若把 kotlin.coroutines.Continuation 混淆成 a7，描述符随即变为
# (String,List,La7;)Object，Dart 侧 GetMethodID 查找原描述符失败，
# 启动即抛 NoSuchMethodError 导致永久卡 LOGO（v1.1.0 实测事故）。
# 必须同时保留：jni 运行时、协程类型名、所有 io.flutter 插件类的成员签名。
-keep class com.github.dart_lang.jni.** { *; }
-keep class com.github.dart_lang.jni_flutter.** { *; }
-keep class kotlin.coroutines.Continuation { *; }
-keep class kotlin.coroutines.CoroutineContext { *; }
-keep class kotlin.coroutines.CoroutineContext$* { *; }
-keep class kotlin.coroutines.intrinsics.** { *; }
-keep class kotlinx.coroutines.** { *; }

# AndroidX / 反射相关
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod
-dontwarn androidx.**

# 保留原生方法（JNI）
-keepclasseswithmembernames class * {
    native <methods>;
}
