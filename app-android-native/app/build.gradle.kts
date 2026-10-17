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
            isMinifyEnabled = false
            isShrinkResources = false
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
}
