plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "ru.expertds.player"
    compileSdk = 34

    defaultConfig {
        applicationId = "ru.expertds.player"
        minSdk = 26
        targetSdk = 34
        versionCode = 10
        versionName = "0.6.1"
    }

    signingConfigs {
        // Ключ для разработки лежит в репозитории: все сборки подписаны одинаково, обновления ставятся поверх.
        // Для продажи создайте свой ключ и передайте его через секреты GitHub (см. README).
        create("dev") {
            storeFile = file("expertds-dev.jks")
            storePassword = "expertds-dev"
            keyAlias = "dev"
            keyPassword = "expertds-dev"
        }
        val ksPath = System.getenv("KEYSTORE_FILE")
        if (!ksPath.isNullOrEmpty()) {
            create("prod") {
                storeFile = file(ksPath)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("prod") ?: signingConfigs.getByName("dev")
        }
        debug {
            signingConfig = signingConfigs.getByName("dev")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
}


dependencies {
    // Native Matroska/MKV playback; HTML5/WebView does not guarantee MKV support.
    implementation("androidx.media3:media3-exoplayer:1.4.1")
    implementation("androidx.media3:media3-ui:1.4.1")
    implementation("androidx.media3:media3-datasource:1.4.1")
    implementation("androidx.media3:media3-database:1.4.1")
    implementation("androidx.media3:media3-datasource:1.4.1")
    implementation("androidx.media3:media3-database:1.4.1")
}
