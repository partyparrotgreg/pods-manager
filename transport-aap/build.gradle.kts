plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "dev.greg.pods.aap"
    compileSdk {
        version = release(37)
    }
    defaultConfig {
        minSdk = 31
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    api(project(":core-proto"))
    implementation(libs.coroutines.android)
    implementation(libs.hiddenapibypass)
    implementation(libs.hilt.android)
}
