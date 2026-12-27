import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.library)
}

android {
    compileSdk {
        version = release(libs.versions.compileSdk.get().toInt()) {
            minorApiLevel = libs.versions.compileSdkMinor.get().toInt()
        }
    }

    defaultConfig {
        minSdk = libs.versions.minSdk.get().toInt()
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    kotlin {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_11)
        }
    }
    buildFeatures {
        aidl = true
    }
    namespace = "local.escale.shizuku"
}

dependencies {
    implementation(libs.bundles.kotlin)
    implementation(libs.koin.android)
    implementation(libs.androidx.core)
    implementation(libs.shizuku.api)
    implementation(libs.shizuku.provider)

    implementation(project(":core:base"))
    implementation(project(":core:i18n"))

    testImplementation(libs.junit)
}

