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
