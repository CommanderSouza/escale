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
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all {
                it.jvmArgs(
                    "--add-exports=java.base/jdk.internal.access=ALL-UNNAMED",
                    "--add-opens=java.base/java.io=ALL-UNNAMED",
                )
            }
        }
    }
    namespace = "local.escale.dav"
}

dependencies {
    implementation(libs.bundles.kotlin)
    implementation(libs.koin.android)
    implementation(libs.androidx.core)
    implementation(libs.androidx.work)
    implementation(libs.bundles.ktor)
    implementation(libs.ktor.client.auth)
    implementation(libs.ktor.client.encoding)
    implementation(libs.dav4jvm) {
        exclude(group = "junit")
        exclude(group = "org.ogce", module = "xpp3") // Android has its own
    }
    implementation(project(":libs:synctools"))

    implementation(project(":core:base"))
    implementation(project(":core:i18n"))
    implementation(project(":core:theme-contract"))
    implementation(project(":core:preferences"))
    implementation(project(":features:integrations"))

    constraints {
        // dav4jvm asks for the desktop variant
        implementation(libs.guava) {
            version { strictly(libs.versions.guava.get()) }
        }
    }

    testImplementation(libs.junit)
    testImplementation(libs.androidx.junit)
    testImplementation(libs.robolectric)
}
