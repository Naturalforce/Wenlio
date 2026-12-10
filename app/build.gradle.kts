import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// ── Release 签名配置 ──
// 凭据放 local.properties（已在 .gitignore 中，不进版本库）。
// 缺文件/缺项时视为未配置，release 不挂签名，不影响日常开发。
val keystoreProps: Map<String, String> = run {
    val f = rootProject.file("local.properties")
    if (f.exists()) {
        val p = Properties()
        f.inputStream().use { p.load(it) }
        p.stringPropertyNames().associateWith { p.getProperty(it) }
    } else emptyMap()
}
val hasReleaseKey = keystoreProps["wenlio.release.storeFile"]?.isNotBlank() == true

android {
    namespace = "com.xxxxlol.music"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.xxxxlol.music"
        minSdk = 28
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        create("release") {
            val storePath = keystoreProps["wenlio.release.storeFile"]
            if (!storePath.isNullOrBlank()) {
                storeFile = rootProject.file(storePath)
                storePassword = keystoreProps["wenlio.release.storePassword"]
                keyAlias = keystoreProps["wenlio.release.keyAlias"]
                keyPassword = keystoreProps["wenlio.release.keyPassword"]
            }
        }
    }

    buildTypes {
        release {
            // R8：代码收缩 + 混淆 + 资源压缩。
            // 之前是关掉的，包体和启动都吃亏；现在开着并靠 proguard-rules.pro 兜底反射点。
            // 关掉 obfuscation 无所谓，我们只要收缩；但混淆能再省一点 dex 体积，保留默认。
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            // 只有 keystore 存在时才挂签名，否则保持可构建
            if (hasReleaseKey) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    // Media3 的绝大多数公开 API 都标注了 UnstableApi。
    // 我们在整个模块内接受这一点（官方推荐的项目级做法），
    // 否则每次调用都要写 @OptIn，lint 也会报 100+ 条 UnsafeOptInUsageError。
    lint {
        // Media3 UnstableApi 已在编译期通过 opt-in 处理，无需重复报告
        disable += "UnsafeOptInUsageError"
        // 纯竖屏应用，锁定方向是明确的产品决定
        disable += "LockedOrientationActivity"
        // 启动器图标放在 mipmap 而不是 drawable，属正常做法
        disable += "IconLocation"
        disable += "DiscouragedApi"
        // 依赖版本升级由人工按需决策，不在 lint 里刷屏
        disable += "NewerVersionAvailable"
        disable += "AndroidGradlePluginVersion"
        // 以下为风格建议（KTX 扩展、未用资源），不影响正确性
        disable += "UseKtx"
        disable += "UnusedResources"
        checkDependencies = false
    }
    testOptions {
    unitTests.isReturnDefaultValues = true
    unitTests.all {
        // 联网测试通过环境变量传参，避免把凭据写进仓库
        it.systemProperty("dav.url", System.getenv("DAV_URL") ?: "")
        it.systemProperty("dav.user", System.getenv("DAV_USER") ?: "")
        it.systemProperty("dav.pass", System.getenv("DAV_PASS") ?: "")
    }
}

packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }

    // release APK 输出文件名固定，方便脚本取用
    androidComponents {
        onVariants(selector().withBuildType("release")) { variant ->
            variant.outputs.forEach { output ->
                (output as? com.android.build.api.variant.impl.VariantOutputImpl)
                    ?.outputFileName?.set("wenlio-release.apk")
            }
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.kotlinx.coroutines.android)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.service)
    implementation(libs.androidx.documentfile)
    implementation(libs.androidx.palette)

    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.media3.datasource.okhttp)

    implementation(libs.io.coil.compose)
    implementation(libs.io.coil.network.okhttp)

    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
}
