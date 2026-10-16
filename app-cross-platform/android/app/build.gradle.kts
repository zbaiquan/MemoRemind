import java.util.Properties

plugins {
    id("com.android.application")
    // The Flutter Gradle Plugin must be applied after the Android and Kotlin Gradle plugins.
    id("dev.flutter.flutter-gradle-plugin")
}

// 发布签名配置：从 android/key.properties 读取（该文件与 .jks 均不入库）
val keystorePropertiesFile = rootProject.file("key.properties")
val keystoreProperties = Properties()
if (keystorePropertiesFile.exists()) {
    keystorePropertiesFile.inputStream().use { keystoreProperties.load(it) }
}

android {
    namespace = "com.zbaiquan.memoremind"
    // 对齐最新稳定版 Android 16 (API 36)
    compileSdk = 36
    ndkVersion = flutter.ndkVersion

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        // ota_update 7.x 依赖 core library desugaring（向下兼容较新 Java API）
        isCoreLibraryDesugaringEnabled = true
    }

    defaultConfig {
        applicationId = "com.zbaiquan.memoremind"
        // Android 7.0 (API 24) 起：兼顾覆盖面与安全性（Keystore/加密 API 完善）
        minSdk = 24
        targetSdk = 36
        versionCode = flutter.versionCode
        versionName = flutter.versionName
        // 仅保留中文资源，减小体积
        resourceConfigurations += listOf("zh", "en")
        // sherpa-onnx 原生库按 ABI 打包体积大，仅保留主流 arm64-v8a 控制 APK 体积
        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    // 排除非 arm64-v8a 架构的预编译 .so（abiFilters 对插件 jniLibs 中的 .so 不生效）
    packaging {
        jniLibs {
            excludes += setOf("lib/armeabi-v7a/**", "lib/x86_64/**", "lib/x86/**")
        }
    }

    signingConfigs {
        if (keystorePropertiesFile.exists()) {
            create("release") {
                keyAlias = keystoreProperties["keyAlias"] as String
                keyPassword = keystoreProperties["keyPassword"] as String
                storeFile = file(keystoreProperties["storeFile"] as String)
                storePassword = keystoreProperties["storePassword"] as String
                storeType = keystoreProperties["storeType"] as String
                // 显式启用 v1/v2/v3 签名：v2 为 Android 7.0+(API24) 强制要求，v3 支持密钥轮换（适配 Android 16）；
                // targetSdk 36 的 APK 若仅含 v1 签名会被安装器拒绝（"安装包没有签名文件"）。
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
            }
        }
        // CI 无 release 密钥时回退到 debug 签名，必须同样启用 v2，否则 Android 11+ 拒绝安装。
        getByName("debug") {
            enableV1Signing = true
            enableV2Signing = true
            enableV3Signing = true
        }
    }

    buildTypes {
        release {
            // 有正式签名用正式签名，否则回退到 debug 签名（便于本地直接出包）
            signingConfig = if (keystorePropertiesFile.exists()) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
            // 代码压缩 + 混淆 + 资源收缩（对标大厂 release 基线）
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17
    }
}

flutter {
    source = "../.."
}

dependencies {
    // ota_update 7.x 要求开启 core library desugaring
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.4")
}

// ============================================================================
// sherpa-onnx JNI 原生库下载
// ----------------------------------------------------------------------------
// sherpa_onnx Flutter 包提供了 libsherpa-onnx-c-api.so / cxx-api.so /
// libonnxruntime.so，但不包含 libsherpa-onnx-jni.so（Java/Kotlin API 的 JNI 桥接）。
// 原生 ASR 服务（NativeAsrService.kt）依赖 com.k2fsa.sherpa.onnx.* Kotlin 类，
// 这些类通过 JNI 调用 libsherpa-onnx-jni.so，因此需要从官方 Android 发布包补充该库。
// 该 .so 不入库，构建时自动下载到 jniLibs/arm64-v8a/。
// ============================================================================
val sherpaOnnxVersion = "1.13.8"
val sherpaJniLib = file("src/main/jniLibs/arm64-v8a/libsherpa-onnx-jni.so")

// 执行外部命令的辅助函数（ProcessBuilder，兼容 Gradle Kotlin DSL）
fun runCommand(vararg args: String) {
    val proc = ProcessBuilder(*args).redirectErrorStream(true).start()
    val exit = proc.waitFor()
    if (exit != 0) {
        val output = proc.inputStream.bufferedReader().readText()
        throw GradleException("命令执行失败 (exit=$exit): ${args.joinToString(" ")}\n$output")
    }
}

val downloadSherpaOnnxJni by tasks.registering {
    description = "下载 sherpa-onnx JNI 库（供原生 ASR 服务使用）"
    group = "build"
    outputs.file(sherpaJniLib)
    doLast {
        if (sherpaJniLib.exists() && sherpaJniLib.length() > 0) {
            logger.lifecycle("sherpa-onnx JNI 库已存在，跳过下载: ${sherpaJniLib.absolutePath}")
            return@doLast
        }
        val tarballUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/" +
            "v$sherpaOnnxVersion/sherpa-onnx-v$sherpaOnnxVersion-android.tar.bz2"
        val tmpDir = layout.buildDirectory.dir("sherpa-download").get().asFile
        tmpDir.mkdirs()
        val tarball = file("$tmpDir/sherpa-onnx-android.tar.bz2")
        logger.lifecycle("下载 sherpa-onnx Android 发布包: $tarballUrl")
        // 用 curl 下载（ProcessBuilder 方式，避免 Gradle exec 在 Kotlin DSL 中的解析问题）
        runCommand("curl", "-sL", "-o", tarball.absolutePath, tarballUrl)
        // 仅解压 arm64-v8a 的 jni 库（归档内路径带 ./ 前缀）
        runCommand(
            "tar", "xjf", tarball.absolutePath,
            "-C", tmpDir.absolutePath,
            "./jniLibs/arm64-v8a/libsherpa-onnx-jni.so",
        )
        val extracted = file("$tmpDir/jniLibs/arm64-v8a/libsherpa-onnx-jni.so")
        sherpaJniLib.parentFile.mkdirs()
        extracted.copyTo(sherpaJniLib, overwrite = true)
        logger.lifecycle("sherpa-onnx JNI 库已就位: ${sherpaJniLib.absolutePath}")
        // 清理临时 tarball
        tarball.delete()
    }
}

// 确保在编译前完成 JNI 库下载
tasks.named("preBuild") {
    dependsOn(downloadSherpaOnnxJni)
}
