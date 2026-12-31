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
    namespace = "local.escale.shares"
}

dependencies {
    implementation(libs.bundles.kotlin)
    implementation(libs.koin.android)
    implementation(libs.androidx.core)

    implementation(libs.smbj)

    implementation(project(":core:base"))
    implementation(project(":core:i18n"))
    implementation(project(":core:theme-contract"))
    implementation(project(":features:integrations"))
    implementation(project(":libs:webdav"))

    testImplementation(libs.junit)
}
