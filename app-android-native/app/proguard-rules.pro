# ============================================================
# sherpa-onnx JNI 边界：native 代码通过 JNI 反射调用，必须保留
# ============================================================
-keep class com.k2fsa.sherpa.onnx.** { *; }

# ============================================================
# Moshi（KotlinJsonAdapterFactory 反射）：保留所有数据模型类及其字段
# ============================================================
-keep class com.zbaiquan.memoremind.nativeapp.data.model.** { *; }
-keepclassmembers class com.zbaiquan.memoremind.nativeapp.data.model.** { *; }
# Moshi 反射所需的 kotlin 元数据
-keep class kotlin.Metadata { *; }

# ============================================================
# Retrofit 服务接口（Retrofit 2.11 自带 consumer rules，这里兜底）
# ============================================================
-keep interface com.zbaiquan.memoremind.nativeapp.data.network.ApiService { *; }

# ============================================================
# OkHttp / Retrofit 常用兜底
# ============================================================
-dontwarn okhttp3.**
-dontwarn retrofit2.**

# ============================================================
# androidx.security.crypto（Tink）：Tink 引用 errorprone 编译期注解，
# 这些注解不随包发布，R8 报 Missing class，需 dontwarn。
# Tink 本身被 androidx.security.crypto 反射使用，需保留。
# ============================================================
-dontwarn com.google.errorprone.annotations.**
-keep class com.google.crypto.tink.** { *; }
-dontwarn com.google.crypto.tink.**

