plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

android {
    namespace = "dev.greg.pods"
    compileSdk {
        version = release(37)
    }
    defaultConfig {
        applicationId = "dev.greg.pods"
        minSdk = 31
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0"
    }
    // Release signing comes from environment variables (set by the release workflow from repo secrets).
    // Without them, release builds are left unsigned and debug builds are unaffected.
    val releaseKeystore = System.getenv("PODS_KEYSTORE_FILE")
    signingConfigs {
        if (releaseKeystore != null) {
            create("release") {
                storeFile = file(releaseKeystore)
                storePassword = System.getenv("PODS_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("PODS_KEY_ALIAS")
                keyPassword = System.getenv("PODS_KEY_PASSWORD")
            }
        }
    }
    buildTypes {
        release {
            if (releaseKeystore != null) signingConfig = signingConfigs.getByName("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(project(":core-proto"))
    implementation(project(":transport-ble"))
    implementation(project(":transport-aap"))
    implementation(project(":data"))
    implementation(project(":service"))
    implementation(project(":ui"))
    implementation(project(":surfaces"))
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.hilt.android)
    implementation(libs.coroutines.android)
    ksp(libs.hilt.compiler)
}
