// SPDX-License-Identifier: GPL-3.0-or-later
import org.gradle.process.ExecOperations
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.io.ByteArrayOutputStream
import javax.inject.Inject

plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.plugin.serialization)
}

// Syncthing itself. To update it, change the tag and its commit (see docs/syncthing.md).
val syncthingVersion = "v2.2.0"
val syncthingCommit = "4c7658921531133bfcb7f73679bf4263555d5332"
val syncthingNdk = "30.0.16248370"

/** Clones Syncthing at a pinned commit and builds it for 64-bit ARM phones, all inside the build directory. */
abstract class BuildSyncthing @Inject constructor(
    private val exec: ExecOperations,
    private val files: FileSystemOperations,
) : DefaultTask() {
    @get:Input
    abstract val version: Property<String>

    @get:Input
    abstract val commit: Property<String>

    @get:Input
    abstract val minSdk: Property<Int>

    @get:Input
    abstract val ndkVersion: Property<String>

    @get:Internal
    abstract val ndk: DirectoryProperty

    @get:Internal
    abstract val work: DirectoryProperty

    @get:OutputDirectory
    abstract val output: DirectoryProperty

    private fun run(dir: File, env: Map<String, String>, vararg command: String): String {
        val out = ByteArrayOutputStream()
        exec.exec {
            workingDir(dir)
            environment(env)
            commandLine(*command)
            standardOutput = out
        }
        return out.toString().trim()
    }

    @TaskAction
    fun build() {
        val work = work.get().asFile.apply { mkdirs() }
        val source = File(work, "syncthing")
        if (!File(source, ".git").exists() || run(source, emptyMap(), "git", "rev-parse", "HEAD") != commit.get()) {
            files.delete { delete(source) }
            run(work, emptyMap(), "git", "-c", "advice.detachedHead=false", "clone", "--quiet", "--depth", "1",
                "--branch", version.get(), "https://github.com/syncthing/syncthing.git", source.path)
        }
        // A tag can be moved, a commit cannot.
        val head = run(source, emptyMap(), "git", "rev-parse", "HEAD")
        check(head == commit.get()) { "Syncthing ${version.get()} is at $head, not at the pinned ${commit.get()}" }

        val clang = File(ndk.get().asFile, "toolchains/llvm/prebuilt/linux-x86_64/bin/aarch64-linux-android${minSdk.get()}-clang")
        // Go keeps everything it downloads and builds here, and its own settings are left alone.
        val env = mapOf(
            "GOPATH" to File(work, "go").path,
            "GOMODCACHE" to File(work, "go/pkg/mod").path,
            "GOCACHE" to File(work, "go/cache").path,
            "GOENV" to "off",
            "GOTOOLCHAIN" to "local",
            "GOFLAGS" to "-buildvcs=false -modcacherw",
            "GO111MODULE" to "on",
            "CGO_ENABLED" to "1",
            // For the anet library: https://github.com/wlynxg/anet#how-to-build-with-go-1230-or-later
            "EXTRA_LDFLAGS" to "-checklinkname=0",
            "BUILD_HOST" to "escale",
            "BUILD_USER" to "reproducible-build",
            "SOURCE_DATE_EPOCH" to "0",
            "STTRACE" to "",
        )
        run(source, env, "go", "run", "build.go", "-goos", "android", "-goarch", "arm64", "-cc", clang.path,
            "-version", version.get(), "-no-upgrade", "build")
        // Android only unpacks files named like a library, and only runs programs it unpacked itself.
        val target = File(output.get().asFile, "arm64-v8a/libsyncthingnative.so")
        target.parentFile.mkdirs()
        File(source, "syncthing").copyTo(target, overwrite = true)
    }
}

android {
    compileSdk {
        version = release(libs.versions.compileSdk.get().toInt()) {
            minorApiLevel = libs.versions.compileSdkMinor.get().toInt()
        }
    }
    ndkVersion = syncthingNdk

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

    testOptions {
        unitTests {
            // Robolectric reads the module's own strings.
            isIncludeAndroidResources = true
            all {
                it.jvmArgs(
                    "--add-exports=java.base/jdk.internal.access=ALL-UNNAMED",
                    "--add-opens=java.base/java.io=ALL-UNNAMED",
                )
            }
        }
    }
    // The package of the upstream code, which finds its strings there.
    namespace = "com.nutomic.syncthingandroid"
}

androidComponents {
    val buildSyncthing = tasks.register<BuildSyncthing>("buildSyncthing") {
        group = "build"
        description = "Builds the Syncthing engine"
        version.set(syncthingVersion)
        commit.set(syncthingCommit)
        minSdk.set(libs.versions.minSdk.get().toInt())
        ndkVersion.set(syncthingNdk)
        ndk.set(sdkComponents.ndkDirectory)
        work.set(layout.buildDirectory.dir("engine"))
    }
    onVariants { variant ->
        variant.sources.jniLibs?.addGeneratedSourceDirectory(buildSyncthing, BuildSyncthing::output)
    }
}

dependencies {
    implementation(libs.bundles.kotlin)
    implementation(libs.koin.android)
    implementation(libs.androidx.core)
    implementation(libs.guava)
    implementation(libs.gson)
    implementation(libs.volley)
    implementation(libs.jbcrypt)
    implementation(libs.zip4j)

    implementation(project(":core:base"))
    implementation(project(":core:theme-contract"))

    testImplementation(libs.kotlin.test.junit)
    testImplementation(libs.robolectric)
}
