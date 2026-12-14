import com.android.build.gradle.tasks.MergeSourceSetFolders
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.TaskAction
import org.gradle.kotlin.dsl.coreLibraryDesugaring
import java.util.Properties
import java.util.Random
import java.io.FileInputStream

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
    kotlin("plugin.serialization") version "2.2.0"
    id("com.google.devtools.ksp") version "2.3.9"
    id("com.google.dagger.hilt.android")
}

abstract class GenerateOpenMWAssets : DefaultTask() {
    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @TaskAction
    fun createOutputDirectory() {
        outputDirectory.get().asFile.mkdirs()
    }
}

val keystoreProperties = Properties()
val keystorePropertiesFile = rootProject.file("release-keystore.properties")
if (keystorePropertiesFile.exists()) {
    keystoreProperties.load(FileInputStream(keystorePropertiesFile))
}

// ---------------------------------------------------------------------------------------------
// Release version — the SINGLE source of truth for "what version is this?".
//
// Stored WITHOUT a `v` prefix; display contexts (options footer, identity marker) add `v` at
// render time, and the GitHub release TAG carries one (`v0.8.0`), so anything comparing the two
// must strip it. Bump this one line per release.
// ---------------------------------------------------------------------------------------------
val releaseVersion = "1.5.0"

// Derive the OS-facing versionCode from `releaseVersion` rather than hand-maintaining a second
// number. It used to be a hardcoded `2` that never moved, which meant the package manager had no
// idea 0.9.0 was newer than 0.8.0 — updates still installed (Android only rejects a STRICTLY
// lower code), but any logic reasoning about version ordering via versionCode was silently wrong.
//
// Scheme: major * 10000 + minor * 100 + patch, so 0.8.0 -> 800 and 0.7.5 -> 705. That gives each
// of minor/patch two digits; the require() below fails the build loudly rather than silently
// wrapping if a component ever exceeds 99 (at which point widen the multipliers).
val derivedVersionCode = run {
    val parts = releaseVersion.split(".").map { it.trim().takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
    val major = parts.getOrElse(0) { 0 }
    val minor = parts.getOrElse(1) { 0 }
    val patch = parts.getOrElse(2) { 0 }
    require(minor in 0..99 && patch in 0..99) {
        "releaseVersion '$releaseVersion' has a minor/patch component over 99; the " +
            "major*10000 + minor*100 + patch versionCode scheme would collide. Widen it."
    }
    major * 10000 + minor * 100 + patch
}

val generatedAssetsDir = layout.buildDirectory.dir("generated_assets")
val generateOpenMWAssets = tasks.register<GenerateOpenMWAssets>("generateOpenMWAssets") {
    outputDirectory.set(generatedAssetsDir)
}

// Task to restore pinned native libraries after CMake overwrites them.
// These libraries must match the versions used in the working backup build
// (openmw-ds-20260702.apk) — fresh CMake builds produce incompatible versions.
val restorePinnedLibs = tasks.register("restorePinnedLibs") {
    val backupLibsDir = file("src/main/backup-libs/arm64-v8a")
    val jniLibsDir = file("src/main/jniLibs/arm64-v8a")
    inputs.dir(backupLibsDir)
    outputs.dir(jniLibsDir)
    doLast {
        backupLibsDir.listFiles()?.forEach { lib ->
            lib.copyTo(File(jniLibsDir, lib.name), overwrite = true)
            println("Restored pinned lib: ${lib.name}")
        }
    }
}

// Run at configuration time, before any tasks execute
val generatedLibopenmwDir = layout.buildDirectory.dir("generated_assets/libopenmw")
val assetsDir = generatedLibopenmwDir.get().asFile
if (!assetsDir.exists() || assetsDir.listFiles().isNullOrEmpty()) {
    fileTree(".cxx") {
        include("**/openmw-stamp/openmw-install")
    }.forEach {
        it.delete()
        println("Deleted stale openmw-install stamp — generated_assets missing")
    }
}

android {
    namespace = "org.openmw"
    compileSdk = 37
    ndkVersion = "29.0.14206865"
    buildToolsVersion = "36.0.0"

    signingConfigs {
        create("release") {
            keyAlias = keystoreProperties.getProperty("keyAlias")
            keyPassword = keystoreProperties.getProperty("keyPassword")
            storeFile = keystoreProperties.getProperty("storeFile")?.let { file(it) }
            storePassword = keystoreProperties.getProperty("storePassword")
        }
    }

    defaultConfig {
        applicationId = "org.openmw.ds"
        minSdk = 26

        //noinspection OldTargetApi
        targetSdk = 36
        versionCode = derivedVersionCode
        versionName = providers.exec {
            // A source archive or a checkout owned by another OS user may not permit Git to
            // resolve HEAD during Gradle configuration. Keep builds reproducible in that case.
            isIgnoreExitValue = true
            commandLine("git", "rev-parse", "--short", "HEAD")
        }.standardOutput.asText.get().trim().ifBlank { releaseVersion }

        buildConfigField("int", "RANDOMIZER", "${Random().nextInt(999).let { if (it < 0) -it else it }}")

        // Human-readable release label, separate from the git-hash `versionName` (which
        // stays as-is for crash-report precision). Bump `releaseVersion` at the top of this
        // file — it also drives versionCode above. Stored WITHOUT a `v` prefix; display
        // contexts add `v` at render time.
        buildConfigField("String", "RELEASE_VERSION", "\"$releaseVersion\"")

        ndk {
            //noinspection ChromeOsAbiSupport
            abiFilters += listOf("arm64-v8a")
        }

        @Suppress("UnstableApiUsage")
        externalNativeBuild {
            cmake {
                val generatedAssetsPath =
                    generatedAssetsDir.get().asFile.invariantSeparatorsPath
                arguments(
                    "-DANDROID_STL=c++_shared",
                    "-DGENERATED_ASSETS_DIR=$generatedAssetsPath",
                    "-DOPENMW_SRC=${project.findProperty("OPENMW_SRC") ?: ""}"
                )
            }
        }

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables {
            useSupportLibrary = true
        }
        multiDexEnabled = true
    }

    androidComponents.onVariants { variant ->
        val cap = variant.name.replaceFirstChar { it.uppercase() }
        variant.sources.assets?.addGeneratedSourceDirectory(
            generateOpenMWAssets,
            GenerateOpenMWAssets::outputDirectory
        )
        // The Android variant name is NOT always the CMake build type AGP generates.
        // AGP maps a non-debuggable `release` variant to the `RelWithDebInfo` CMake build
        // type (it keeps native debug symbols for crash stack traces), so the real task is
        // `buildCMakeRelWithDebInfo[arm64-v8a]` — there is NO `buildCMakeRelease` task.
        // Map variant -> CMake task suffix explicitly; deriving one from the other silently
        // wires `mergeReleaseAssets`/`restorePinnedLibs` to a non-existent task (the latter
        // failure is the dangerous one: the release APK would ship UNPINNED native libs).
        val cmakeBuildType = when (variant.name) {
            "release" -> "RelWithDebInfo"
            else -> cap   // debug -> Debug (names already line up)
        }
        val cmakeTaskName = "buildCMake$cmakeBuildType[arm64-v8a]"
        val stageAssetsTaskName = "stageOpenMWAssets$cap"
        tasks.register(stageAssetsTaskName) {
            dependsOn(cmakeTaskName)
            mustRunAfter(cmakeTaskName)
            doLast {
                val stagedOpenmwDir = assetsDir.resolve("libopenmw/openmw")
                stagedOpenmwDir.mkdirs()

                val stagedResourcesDir = assetsDir.resolve("libopenmw/resources")
                val stagedDefaultsFile = stagedOpenmwDir.resolve("defaults.bin")

                if (!stagedDefaultsFile.isFile) {
                    val defaultsFile = if (file(".cxx").exists()) {
                        file(".cxx").walkTopDown()
                            .filter { it.isFile && it.name == "defaults.bin" }
                            .sortedByDescending { it.lastModified() }
                            .firstOrNull()
                    } else {
                        null
                    } ?: throw GradleException(
                        "OpenMW native build did not produce defaults.bin"
                    )
                    copy {
                        from(defaultsFile)
                        into(stagedOpenmwDir)
                    }
                }

                if (!stagedOpenmwDir.resolve("settings.fallback.cfg").isFile) {
                    val settingsFile = file("settings.fallback.cfg")
                    if (!settingsFile.isFile) {
                        throw GradleException(
                            "OpenMW settings.fallback.cfg source is missing"
                        )
                    }
                    copy {
                        from(settingsFile)
                        into(stagedOpenmwDir)
                    }
                }

                if (!stagedResourcesDir.isDirectory) {
                    val cxxResourcesDir = if (file(".cxx").exists()) {
                        file(".cxx").walkTopDown()
                            .filter { it.isDirectory && it.name == "resources" }
                            .sortedByDescending { it.lastModified() }
                            .firstOrNull()
                    } else {
                        null
                    } ?: throw GradleException(
                        "OpenMW native build did not produce the resources directory"
                    )
                    copy {
                        from(cxxResourcesDir)
                        into(stagedResourcesDir)
                    }
                }

                listOf("gamecontrollerdb.txt", "openmw.cfg").forEach { name ->
                    val target = stagedOpenmwDir.resolve(name)
                    if (!target.isFile) {
                        val source = file(name)
                        if (source.isFile) {
                            copy {
                                from(source)
                                into(stagedOpenmwDir)
                            }
                        }
                    }
                }

                copy {
                    from(file("ui"))
                    into(assetsDir.resolve("libopenmw/ui"))
                }
                copy {
                    from(file("../3rdparty-licenses.txt"))
                    into(assetsDir.resolve("libopenmw"))
                }

                listOf(
                    stagedDefaultsFile,
                    stagedOpenmwDir.resolve("settings.fallback.cfg"),
                    stagedResourcesDir
                ).forEach { required ->
                    if (!required.exists()) {
                        throw GradleException(
                            "OpenMW asset staging did not produce ${required.relativeTo(assetsDir)}"
                        )
                    }
                }
            }
        }
        tasks.named("merge${cap}Assets").configure {
            dependsOn(generateOpenMWAssets)
            dependsOn(cmakeTaskName)
            dependsOn(stageAssetsTaskName)
        }
        tasks.withType<MergeSourceSetFolders>().configureEach {
            if (name == "merge${cap}Assets") {
                dependsOn(generateOpenMWAssets)
                dependsOn(cmakeTaskName)
                dependsOn(stageAssetsTaskName)
            }
            if (name == "merge${cap}JniLibFolders") {
                dependsOn(restorePinnedLibs)
            }
        }
        tasks.matching { it.name == cmakeTaskName }.configureEach {
            finalizedBy(restorePinnedLibs)
        }
        // Lint's release "vital" model/analysis tasks scan the merged assets — which
        // include our generated_assets source directory — but AGP does NOT wire them to
        // `generateOpenMWAssets` (the task that declares that dir as its output). Without
        // this, the FIRST-EVER release build fails Gradle's implicit-dependency validation on
        // `generate${cap}LintVitalReportModel`. The debug variant never runs lint-vital,
        // so this only ever bites the release variant. Declare the dependency explicitly
        // (Gradle's own recommended fix); it can't cycle since generateOpenMWAssets has no
        // lint dependency.
        tasks.matching {
            it.name.contains("lint", ignoreCase = true) && it.name.contains(cap)
        }.configureEach {
            dependsOn(generateOpenMWAssets)
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
            // Keep the macOS (Android Studio) and Linux (Docker) native caches
            // apart so an IDE sync can never poison the container build.
            if (System.getenv("ALPHA3_DOCKER") != null) {
                buildStagingDirectory = file(".cxx-docker")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.getByName("release")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            signingConfig = signingConfigs.getByName("debug")
            /*isDebuggable = false
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                          "proguard-rules.pro"
            )
            isJniDebuggable = false*/
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
        isCoreLibraryDesugaringEnabled = true
    }
    buildFeatures {
        compose = true
        viewBinding = true
        buildConfig = true
    }
    composeOptions {
        kotlinCompilerExtensionVersion = "2.2.0"
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
        jniLibs {
            useLegacyPackaging = true
            //keepDebugSymbols += "**/*.so"
        }
    }
    sourceSets {
        getByName("main") {
            jniLibs.directories.add("src/main/jniLibs")
        }
    }
    dependenciesInfo {
        includeInApk = true
        includeInBundle = true
    }
}

dependencies {
    // androidx/ktx
    implementation(libs.core.ktx)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.documentfile)
    implementation(libs.androidx.runner)
    implementation(libs.androidx.espresso.core)
    implementation(libs.androidx.profileinstaller)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.androidx.concurrent.futures)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.text)
    implementation(libs.androidx.compose.foundation)
    coreLibraryDesugaring(libs.desugar.jdk.libs) // support some java8 features

    // compose
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.ui.tooling)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.material.icons.extended)
    implementation(libs.coil.compose)
    implementation(libs.coil.svg)
    implementation(libs.coil.gif)
    implementation(libs.reorderable)
    implementation(libs.colorpicker.compose)

    // compose adaptive
    implementation(libs.androidx.compose.adaptive)
    implementation(libs.androidx.compose.material3.adaptive.navigation.suite)
    implementation(libs.androidx.compose.adaptive.layout)
    implementation(libs.androidx.compose.adaptive.navigation)

    // Hilt injector
    ksp(libs.kotlin.metadata.jvm)
    implementation(libs.hilt.android)
    ksp(libs.hilt.android.compiler)
    implementation(libs.androidx.hilt.navigation.compose)

    // data store
    implementation(libs.androidx.room.ktx)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.datastore)

    // web/parse
    implementation(libs.androidx.webkit)
    implementation(libs.okhttp)
    implementation(libs.jsoup)
    implementation(libs.gson)
    implementation(libs.protobuf.javalite)
    implementation(libs.guava)

    // lazy to organize XD
    implementation(libs.relinker)
    implementation(libs.androidx.window)
    implementation(libs.animate.compose)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation(libs.core)
    implementation(libs.org.eclipse.jgit)
    implementation(libs.translate)
    implementation(libs.androidx.sqlite.bundled)
    implementation(libs.accompanist.pager)
    implementation(libs.accompanist.pager.indicators)
    implementation(libs.x.zip.jbinding.xandroid)
    implementation(libs.bcprov.jdk18on)

    // rooms
    implementation(libs.androidx.room.runtime)
    ksp(libs.androidx.room.compiler)

    // test
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.ui.test.junit4)
    debugImplementation(libs.androidx.ui.tooling)
    debugImplementation(libs.androidx.ui.test.manifest)
}
