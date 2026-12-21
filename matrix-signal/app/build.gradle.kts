plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "com.pir.matrixsignal"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.pir.matrixsignal"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
    }
}
