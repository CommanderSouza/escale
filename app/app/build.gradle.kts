import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
}

// The release key lives outside the repo and the cloud: ~/.secrets/escale-android.jks, its
// password in escale-android.pass. Without them, release builds come out unsigned.
val secrets = File(System.getProperty("user.home"), ".secrets")
val releaseKey = File(secrets, "escale-android.jks")
val releasePassword = File(secrets, "escale-android.pass")

android {
    androidResources {
        generateLocaleConfig = true
    }

    packaging {
        // Android only lets an app run a program it unpacked at install, and Syncthing is one.
        jniLibs.useLegacyPackaging = true
        // The network engine, 20 MB for each kind of processor. As with Syncthing, 64-bit ARM only.
        for (abi in listOf("armeabi-v7a", "x86", "x86_64")) jniLibs.excludes.add("lib/$abi/libgojni.so")
        resources.excludes.add("META-INF/DEPENDENCIES")
        resources.excludes.add("META-INF/LICENSE")
        resources.excludes.add("META-INF/LICENSE.txt")
        resources.excludes.add("META-INF/license.txt")
        resources.excludes.add("META-INF/NOTICE")
        resources.excludes.add("META-INF/NOTICE.txt")
        resources.excludes.add("META-INF/notice.txt")
        resources.excludes.add("META-INF/ASL2.0")
        resources.excludes.add("META-INF/LICENSE.md")
        resources.excludes.add("META-INF/NOTICE.md")
    }

    compileSdk {
        version = release(libs.versions.compileSdk.get().toInt()) {
            minorApiLevel = libs.versions.compileSdkMinor.get().toInt()
        }
    }
    defaultConfig {
        applicationId = "local.escale.android"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        versionCode = 36
        versionName = "0.27.0"
    }

    signingConfigs {
        if (releaseKey.exists() && releasePassword.exists()) {
            create("release") {
                storeFile = releaseKey
                storePassword = releasePassword.readText().trim()
                keyAlias = "escale"
                keyPassword = storePassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = signingConfigs.findByName("release")
        }
        debug {
            applicationIdSuffix = ".debug"
            isDebuggable = true
        }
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

    lint {
        abortOnError = false
    }
    namespace = "de.mm20.launcher2"
    buildFeatures {
        buildConfig = true
    }
}


dependencies {
    implementation(libs.bundles.kotlin)

    //Android Jetpack
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.core)

    implementation(libs.coil.core)
    implementation(libs.coil.svg)

    implementation(libs.koin.android)

    implementation(project(":data:applications"))
    implementation(project(":data:appshortcuts"))
    implementation(project(":core:applock"))
    implementation(project(":services:backup"))
    implementation(project(":services:badges"))
    implementation(project(":core:base"))
    implementation(project(":data:calculator"))
    implementation(project(":data:calendar"))
    implementation(project(":data:contacts"))
    implementation(project(":core:crashreporter"))
    implementation(project(":data:currencies"))
    implementation(project(":data:customattrs"))
    implementation(project(":data:searchable"))
    implementation(project(":data:plugins"))
    implementation(project(":data:themes"))
    implementation(project(":core:theme-contract"))
    implementation(project(":data:i18n"))
    implementation(project(":data:files"))
    implementation(project(":core:i18n"))
    implementation(project(":services:icons"))
    implementation(project(":core:ktx"))
    implementation(project(":services:music"))
    implementation(project(":data:notifications"))
    implementation(project(":libs:webdav"))
    implementation(project(":core:permissions"))
    implementation(project(":core:profiles"))
    implementation(project(":core:preferences"))
    implementation(project(":services:search"))
    implementation(project(":services:tags"))
    implementation(project(":data:unitconverter"))
    implementation(project(":app:ui"))
    implementation(project(":data:weather"))
    implementation(project(":data:websites"))
    implementation(project(":data:widgets"))
    implementation(project(":data:wikipedia"))
    implementation(project(":data:database"))
    implementation(project(":data:search-actions"))
    implementation(project(":services:global-actions"))
    implementation(project(":services:widgets"))
    implementation(project(":services:favorites"))
    implementation(project(":data:locations"))
    implementation(project(":services:plugins"))
    implementation(project(":core:devicepose"))
    implementation(project(":features:feed"))
    implementation(project(":features:ntfy"))
    implementation(project(":features:automations"))
    implementation(project(":features:dav"))
    implementation(project(":features:shares"))
    implementation(project(":features:light"))
    implementation(project(":features:shizuku"))
    implementation(project(":features:openpgp"))
    implementation(project(":features:scan"))
    implementation(project(":features:integrations"))
    implementation(project(":features:localsend"))
    implementation(project(":features:sync"))
    implementation(project(":features:syncthing"))
    implementation(project(":features:network"))

    // Uncomment this if you want annoying notifications in your debug builds
    //debugImplementation(libs.leakcanary)
}
