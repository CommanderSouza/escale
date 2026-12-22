import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.plugin.serialization)
}

android {
    compileSdk {
        version = release(libs.versions.compileSdk.get().toInt()) {
            minorApiLevel = libs.versions.compileSdkMinor.get().toInt()
        }
    }

    defaultConfig {
        minSdk = libs.versions.minSdk.get().toInt()
        consumerProguardFiles("consumer-rules.pro")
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
    namespace = "local.escale.scan"
}

dependencies {
    implementation(libs.bundles.kotlin)
    implementation(libs.koin.android)
    implementation(libs.androidx.core)
    api(libs.androidx.camera.core)
    implementation(libs.zxing.cpp)
    implementation(libs.zxing.core)

    implementation(project(":core:base"))

    testImplementation(libs.junit)
}
