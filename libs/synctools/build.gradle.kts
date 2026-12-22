import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// The event and contact mapping of DAVx5's synctools, see README.md.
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
    namespace = "at.bitfire.synctools"
}

dependencies {
    implementation(libs.bundles.kotlin)
    implementation(libs.androidx.core)
    implementation(libs.guava)
    implementation(libs.slf4j.jdk)
    api(libs.ical4j)
    api(libs.ezvcard)
    compileOnly(libs.spotbugs.annotations)

    testImplementation(libs.junit)
}
