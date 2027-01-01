import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

// ---- 版本注入：CI 通过 -PversionName/-PversionCode 传入；本地构建用默认值 ----
val vName = (project.findProperty("versionName") as String?)?.takeIf { it.isNotBlank() } ?: "1.0.0-dev"
val vCode = ((project.findProperty("versionCode") as String?)?.toIntOrNull()) ?: 1
val isRelease = project.hasProperty("release")

// ---- 签名：根目录 key.properties + app/upload-keystore.jks 存在时用固定签名，否则回退 debug 签名 ----
val keyPropsFile = rootProject.file("key.properties")
val keystoreFile = file("upload-keystore.jks")
val useReleaseSigning = keyPropsFile.exists() && keystoreFile.exists()

android {
    namespace = "com.zbaiquan.memoremind.nativeapp"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.zbaiquan.memoremind.nativeapp"
        minSdk = 36
        targetSdk = 36
        versionCode = vCode
        versionName = vName

        // 仅 arm64-v8a（对齐 CI 产物命名 app-native-android-arm64.apk）
        ndk { abiFilters += setOf("arm64-v8a") }

        // 发布 owner 与语音模型下载源均支持构建期注入，仓库内只留占位符：
        //   -PgithubOwner=<owner> / 环境变量 GITHUB_OWNER
        //   -PasrModelBaseUrl=<URL>/ / 环境变量 ASR_MODEL_BASE_URL
        //   -PasrModelFallbackBaseUrl=<URL>/ / 环境变量 ASR_MODEL_FALLBACK_BASE_URL
        // 未显式覆盖下载源时按 owner 自动派生；owner 未注入则保持 <OWNER> 占位。
        fun injected(prop: String, env: String): String? =
            ((project.findProperty(prop) as String?)?.takeIf { it.isNotBlank() }
                ?: System.getenv(env)?.takeIf { it.isNotBlank() })
                ?.replace("\"", "")

        val githubOwner = injected("githubOwner", "GITHUB_OWNER") ?: "<OWNER>"
        val asrModelBaseUrl = injected("asrModelBaseUrl", "ASR_MODEL_BASE_URL")
            ?: "https://raw.githubusercontent.com/$githubOwner/MemoRemind-Assets/main/asr/"
        val asrModelFallbackBaseUrl =
            injected("asrModelFallbackBaseUrl", "ASR_MODEL_FALLBACK_BASE_URL")
                ?: "https://github.com/$githubOwner/MemoRemind-Assets/releases/download/asr-model-v1/"
        buildConfigField("String", "GITHUB_OWNER", "\"$githubOwner\"")
        buildConfigField("String", "ASR_MODEL_BASE_URL", "\"$asrModelBaseUrl\"")
        buildConfigField("String", "ASR_MODEL_FALLBACK_BASE_URL", "\"$asrModelFallbackBaseUrl\"")
    }

    signingConfigs {
        if (useReleaseSigning) {
            val props = Properties().apply { keyPropsFile.inputStream().use { load(it) } }
            create("release") {
                keyAlias = props.getProperty("keyAlias")
                keyPassword = props.getProperty("keyPassword")
                storeFile = file(props.getProperty("storeFile"))
                storePassword = props.getProperty("storePassword")
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        release {
            // 开启 R8 全量混淆 + 资源裁剪：原生 dex 从未混淆的 48MB 降到 ~8MB
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = if (useReleaseSigning) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        }
    }

    packaging {
        resources { excludes += setOf("META-INF/DEPENDENCIES", "META-INF/LICENSE*", "META-INF/NOTICE*") }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.security.crypto)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.retrofit)
    implementation(libs.retrofit.converter.moshi)
    implementation(libs.okhttp)
    implementation(libs.okhttp.logging)
    implementation(libs.moshi)
    implementation(libs.moshi.kotlin)
    debugImplementation(libs.androidx.compose.ui.tooling)
    // 说明：sherpa-onnx 运行时所需的 libonnxruntime.so / libc++_shared.so 不通过
    // Maven 引入（Flutter 工程亦无此依赖，由 sherpa_onnx 插件提供），统一从下方
    // downloadSherpaOnnxJni 任务解压的官方 Android 发布包 jniLibs 中提取。
}

// ============================================================================
// sherpa-onnx JNI 原生库下载（对齐 app-cross-platform 的 downloadSherpaOnnxJni）
// ----------------------------------------------------------------------------
// 端侧语音识别（feature/asr）依赖 com.k2fsa.sherpa.onnx.* Kotlin 绑定，
// 这些类通过 JNI 调用 libsherpa-onnx-jni.so；该库运行时还依赖 libonnxruntime.so
// （经 readelf 确认 jni.so 的 NEEDED 仅含 libonnxruntime.so，c-api/cxx-api 不被使用）。
// 从 sherpa-onnx 官方 Android 发布包只提取这两个 .so 到 src/debug/jniLibs/arm64-v8a/
// （debug 构建方便本地调试；release 不打包，运行时由 NativeRuntimeManager 下载）。
// 该目录已入 .gitignore，不入库。
// ============================================================================
val sherpaOnnxVersion = "1.13.8"
// 只打进 debug 包（release 不携带，改为运行时下载，控制 APK 体积 ≤12MB）
val sherpaJniLibsDir = file("src/debug/jniLibs/arm64-v8a")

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
    description = "下载 sherpa-onnx JNI 库（供端侧语音识别使用）"
    group = "build"
    outputs.dir(sherpaJniLibsDir)
    doLast {
        val jniSo = file("$sherpaJniLibsDir/libsherpa-onnx-jni.so")
        if (jniSo.exists() && jniSo.length() > 0) {
            logger.lifecycle("sherpa-onnx JNI 库已存在，跳过下载: ${jniSo.absolutePath}")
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
        // 提取整个 arm64-v8a jniLibs 目录（jni 桥接库 + libonnxruntime + libc++_shared）
        runCommand(
            "tar", "xjf", tarball.absolutePath,
            "-C", tmpDir.absolutePath,
            "./jniLibs/arm64-v8a",
        )
        val extractedDir = file("$tmpDir/jniLibs/arm64-v8a")
        // 只保留推理必需的两个库：libonnxruntime.so + libsherpa-onnx-jni.so。
        // libsherpa-onnx-c-api.so / cxx-api.so 不被 jni.so 依赖，剔除可减 ~4.7MB。
        val keepNames = setOf("libonnxruntime.so", "libsherpa-onnx-jni.so")
        val soFiles = extractedDir.listFiles { f -> f.name in keepNames }?.toList().orEmpty()
        if (soFiles.none { it.name == "libsherpa-onnx-jni.so" }) {
            throw GradleException("发布包中未找到 arm64-v8a 的 libsherpa-onnx-jni.so: ${extractedDir.absolutePath}")
        }
        if (soFiles.none { it.name == "libonnxruntime.so" }) {
            throw GradleException("发布包中未找到 arm64-v8a 的 libonnxruntime.so: ${extractedDir.absolutePath}")
        }
        sherpaJniLibsDir.mkdirs()
        // 用 File.resolve 替代两参数 file()：Gradle 8.x 中 file(Object, PathValidation)
        // 重载会让 file(dir, name) 解析失败（String 无法匹配 PathValidation）
        soFiles.forEach { it.copyTo(sherpaJniLibsDir.resolve(it.name), overwrite = true) }
        logger.lifecycle("sherpa-onnx JNI 库已就位: ${soFiles.joinToString { it.name }}")
        // 清理临时 tarball
        tarball.delete()
    }
}

// 确保在编译前完成 JNI 库下载
tasks.named("preBuild") {
    dependsOn(downloadSherpaOnnxJni)
}
