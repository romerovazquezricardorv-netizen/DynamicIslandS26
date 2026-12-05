plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.island.s26"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.island.s26"
        minSdk = 28
        targetSdk = 35
        versionCode = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionName = "1.0"
    }
    signingConfigs {
        create("island") {
            storeFile = file("island.keystore")
            storePassword = "island123"
            keyAlias = "island"
            keyPassword = "island123"
        }
    }
    buildTypes {
        debug { signingConfig = signingConfigs.getByName("island") }
        release { isMinifyEnabled = false }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
