plugins {
    id("com.android.application")
}

android {
    namespace = "app.iris"
    compileSdk = 37

    defaultConfig {
        applicationId = "app.iris"
        minSdk = 26
        targetSdk = 35
        versionCode = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionName = "0.1." + (System.getenv("GITHUB_RUN_NUMBER") ?: "0")
        // Phones only (64-bit ARM): keeps the APK small; GeckoView ships one engine per ABI.
        ndk { abiFilters += listOf("arm64-v8a") }
    }

    signingConfigs {
        // The release key: the keystore is in the repository, locked by a long random password that
        // lives only in the repository's Actions secret IRIS_KEY_PASSWORD (and the owner's backup).
        // The same key on every build, so each new APK installs over the last one.
        create("release") {
            val pw = System.getenv("IRIS_KEY_PASSWORD")
                ?: error("IRIS_KEY_PASSWORD is not set: add it under Settings → Secrets and variables → Actions")
            storeFile = file("../keystore/release.jks")
            storePassword = pw
            keyAlias = "iris"
            keyPassword = pw
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
        }
    }

    // The engine's native libraries compressed in the APK (unpacked once at install): about 200 MB
    // uncompressed, a fraction of that to download.
    packaging { jniLibs { useLegacyPackaging = true } }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

dependencies {
    // GeckoView, release channel (Firefox 161). Moved up by hand with each Firefox release.
    implementation("org.mozilla.geckoview:geckoview:161.0.20261118180411")
    // SVG icons (@icon), drawn at the size they are shown.
    implementation("com.caverock:androidsvg-aar:1.4")
}
