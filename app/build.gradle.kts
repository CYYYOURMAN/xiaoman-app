import java.util.Properties
import java.io.FileInputStream

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val keystoreProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) FileInputStream(f).use { load(it) }
}

// 本地开发默认值（local.properties 已 gitignore；不配就是空串，不进仓库）
//   xiaoman.dev.syncUrl / xiaoman.dev.asrUrl / xiaoman.dev.address
val devProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) FileInputStream(f).use { load(it) }
}
val hasReleaseKeystore = keystoreProps.getProperty("xiaoman.keystore") != null &&
    File(keystoreProps.getProperty("xiaoman.keystore")!!).exists()

android {
    namespace = "com.xiaoman.app"
    compileSdk = 35

    defaultConfig {
        // ⚠️ 硬约束：applicationId 必须恰好 15 字符（Termux ELF 等长原地重写：/data/data/<包名>/ = 27 字节）
        applicationId = "com.xiaoman.app"
        minSdk = 26
        // B2 PoC 分支临时：验证 targetSdk 35 下 nativeLibraryDir 可执行（正式分支仍是 28）
        targetSdk = 35
        versionCode = 22
        versionName = "0.0.22"
        buildConfigField("String", "DEV_SYNC_URL", "\"" + (devProps.getProperty("xiaoman.dev.syncUrl") ?: "") + "\"")
        buildConfigField("String", "DEV_ASR_URL", "\"" + (devProps.getProperty("xiaoman.dev.asrUrl") ?: "") + "\"")
        buildConfigField("String", "DEV_ADDRESS", "\"" + (devProps.getProperty("xiaoman.dev.address") ?: "") + "\"")

        // 只支持 arm64-v8a：内置的 Termux bootstrap / Node / DSH 引擎资产都是 arm64
        ndk {
            abiFilters += "arm64-v8a"
        }
    }

    signingConfigs {
        if (hasReleaseKeystore) {
            create("release") {
                storeFile = File(keystoreProps.getProperty("xiaoman.keystore")!!)
                storePassword = keystoreProps.getProperty("xiaoman.keystore.pass") ?: ""
                keyAlias = keystoreProps.getProperty("xiaoman.key.alias") ?: "xiaoman"
                keyPassword = keystoreProps.getProperty("xiaoman.key.pass") ?: ""
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (hasReleaseKeystore) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    // targetSdk 28 是硬约束（Android 10+ 禁止 execve 私有目录，引擎跑不了）
    // Google Play 要求 33+ 与此冲突 → APK 走直发（GitHub Release），release 不因 lint 拦截
    lint {
        checkReleaseBuilds = false
        abortOnError = false
        disable += "ExpiredTargetSdkVersion"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
    }

    // 引擎运行资产（P0-1 产物，不入 git）：直接作为 APK assets 打包，
    // 首次启动由 EngineInstaller 解包到 filesDir（Termux $PREFIX 布局）。
    sourceSets {
        getByName("main") {
            assets.srcDirs(rootProject.file("assets"))
        }
    }

    // 大资产已经是压缩格式，别再 deflate 一次（打包慢、安装慢、还占 CPU）
    androidResources {
        noCompress += listOf("zip", "bin")
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.06.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.work:work-runtime-ktx:2.9.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
}
