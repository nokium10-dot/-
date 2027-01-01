plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val releaseKey = System.getenv("PIR_ICON_SCALE_KEYSTORE")

android {
    namespace = "com.pirtech.piriconscale"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.pirtech.piriconscale"
        minSdk = 31
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"
    }

    signingConfigs {
        create("persistent") {
            if (releaseKey != null) {
                storeFile = file(releaseKey)
                storePassword = System.getenv("PIR_ICON_SCALE_STORE_PASSWORD")
                keyAlias = System.getenv("PIR_ICON_SCALE_KEY_ALIAS")
                keyPassword = System.getenv("PIR_ICON_SCALE_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName(if (releaseKey != null) "persistent" else "debug")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    compileOnly("io.github.libxposed:api:101.0.1")
    implementation("io.github.libxposed:service:101.0.0")
}
