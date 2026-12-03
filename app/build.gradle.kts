import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "cc.abot.app"
    compileSdk = 34

    defaultConfig {
        applicationId = "cc.abot.app"
        minSdk = 24
        targetSdk = 34
        versionCode = 23
        versionName = "0.2.3"
    }

    buildFeatures {
        buildConfig = true
    }

    // 正式签名：CI 从环境变量读取（GitHub Secrets），本地可在 app/keystore.properties 配置
    // 两者都没有时，release 产物为未签名包（app-release-unsigned.apk）
    signingConfigs {
        val localProps = rootProject.file("app/keystore.properties")
        fun signingValue(envKey: String, propKey: String): String? =
            System.getenv(envKey) ?: if (localProps.exists()) {
                Properties().apply { localProps.inputStream().use { load(it) } }.getProperty(propKey)
            } else null
        val ksPath = signingValue("ABOT_KEYSTORE_FILE", "storeFile")
        if (ksPath != null && file(ksPath).exists()) {
            create("release") {
                storeFile = file(ksPath)
                storePassword = signingValue("ABOT_KEYSTORE_PASSWORD", "storePassword")
                keyAlias = signingValue("ABOT_KEY_ALIAS", "keyAlias")
                keyPassword = signingValue("ABOT_KEY_PASSWORD", "keyPassword")
            }
        }
    }

    buildTypes {
        release {
            // 公开发行的包先不压缩混淆，避免 WebView/JS 桥接被误删；包体积很小，没有压缩必要
            isMinifyEnabled = false
            isShrinkResources = false
            signingConfig = signingConfigs.findByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-ktx:1.9.1")
    implementation("androidx.webkit:webkit:1.11.0")
    implementation("androidx.swiperefreshlayout:swiperefreshlayout:1.1.0")
}
