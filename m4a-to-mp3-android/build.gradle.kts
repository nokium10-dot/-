buildscript {
    dependencies {
        // AGP 9 includes Kotlin, but pin the newer KGP used by Compose Compiler.
        classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.5.0")
    }
}

plugins {
    id("com.android.application") version "9.4.0" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.5.0" apply false
}
