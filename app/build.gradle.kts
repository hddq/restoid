import com.android.build.api.variant.BuildConfigField
import com.android.build.api.variant.ResValue
import org.gradle.api.provider.Provider

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.aboutlibraries)
}

val signingKeystorePath = providers.environmentVariable("ANDROID_SIGNING_KEYSTORE_FILE")
    .orElse(providers.gradleProperty("ANDROID_SIGNING_KEYSTORE_FILE"))
    .orNull
val signingStorePassword = providers.environmentVariable("ANDROID_SIGNING_STORE_PASSWORD")
    .orElse(providers.gradleProperty("ANDROID_SIGNING_STORE_PASSWORD"))
    .orNull
val signingKeyAlias = providers.environmentVariable("ANDROID_SIGNING_KEY_ALIAS")
    .orElse(providers.gradleProperty("ANDROID_SIGNING_KEY_ALIAS"))
    .orNull
val signingKeyPassword = providers.environmentVariable("ANDROID_SIGNING_KEY_PASSWORD")
    .orElse(providers.gradleProperty("ANDROID_SIGNING_KEY_PASSWORD"))
    .orNull

val hasReleaseSigning = listOf(
    signingKeystorePath,
    signingStorePassword,
    signingKeyAlias,
    signingKeyPassword
).all { !it.isNullOrBlank() }

fun escapeBuildConfigString(value: String): String = buildString(value.length + 16) {
    value.replace("\r\n", "\n").replace("\r", "\n").forEach { ch ->
        when (ch) {
            '\\' -> append("\\\\")
            '"' -> append("\\\"")
            '\n' -> append("\\n")
            else -> append(ch)
        }
    }
}

fun gitOutputProvider(vararg args: String): Provider<String> = providers.exec {
    commandLine("git", *args)
    workingDir = rootProject.projectDir
    isIgnoreExitValue = true
}.let { execOutput ->
    execOutput.result.zip(execOutput.standardOutput.asText) { result, stdout ->
        if (result.exitValue == 0) stdout.trim() else ""
    }
}

val gitHeadBranch: Provider<String> = gitOutputProvider("rev-parse", "--abbrev-ref", "HEAD")
val gitShortSha: Provider<String> = gitOutputProvider("rev-parse", "--short", "HEAD")
val ciHeadRef: Provider<String> = providers.environmentVariable("GITHUB_HEAD_REF")
    .map { it.trim() }
    .filter { it.isNotEmpty() }
val ciBranchRef: Provider<String> = providers.environmentVariable("GITHUB_REF_TYPE")
    .zip(providers.environmentVariable("GITHUB_REF_NAME")) { refType, refName ->
        if (refType == "branch") refName.trim() else ""
    }
    .filter { it.isNotEmpty() }

val debugBuildGitBranch: Provider<String> = gitHeadBranch.flatMap { branch ->
    if (branch.isNotEmpty() && branch != "HEAD") {
        providers.provider { branch }
    } else {
        ciHeadRef
            .orElse(ciBranchRef)
            .orElse(
                gitShortSha
                    .filter { it.isNotEmpty() }
                    .map { sha -> "detached@$sha" }
            )
            .orElse("")
    }
}

android {
    namespace = "io.github.hddq.restoid"
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }
    buildToolsVersion = "37.0.0"
    ndkVersion = "30.0.16248370"
    defaultConfig {
        applicationId = "io.github.hddq.restoid"
        minSdk = 29
        targetSdk = 37
        // Base = minor * 10 + release slot within that minor; betas, stable and patches each take the next
        // slot from 0 (e.g. v1.6.0-beta.1 -> 60, v1.6.0 -> 61, v1.6.1 -> 62; 1.5 started at 51, so v1.5.0 -> 53).
        // Per-ABI APK version code: 10 * base + abiCode. Keep this as a literal: F-Droid's checkupdates
        // regex-parses it and cannot resolve variables.
        versionCode = 61
        versionName = "1.6.0-beta.2"
        val baseVersionCode = checkNotNull(versionCode)
        val releaseVersionName = checkNotNull(versionName)
        val fastlaneChangelogsDir = layout.projectDirectory.dir("../fastlane/metadata/android/en-US/changelogs")
        val currentChangelogText = providers.fileContents(
            fastlaneChangelogsDir.file("${baseVersionCode * 10 + 2}.txt")
        ).asText.orElse(
            providers.fileContents(
                fastlaneChangelogsDir.file("$baseVersionCode.txt")
            ).asText
        ).orElse("").get().trim()
        val fullChangelogText = providers.fileContents(
            layout.projectDirectory.file("../assets/full-changelogs/v$releaseVersionName.md")
        ).asText.orElse("").get().trim()
        buildConfigField("int", "BASE_VERSION_CODE", baseVersionCode.toString())
        buildConfigField("String", "RELEASE_VERSION_NAME", "\"$releaseVersionName\"")
        buildConfigField("String", "APP_CHANGELOG", "\"${escapeBuildConfigString(currentChangelogText)}\"")
        buildConfigField("String", "APP_FULL_CHANGELOG", "\"${escapeBuildConfigString(fullChangelogText)}\"")

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        ndk {
            abiFilters.add("arm64-v8a")
            abiFilters.add("x86_64")
        }
    }

    flavorDimensions += "distribution"
    productFlavors {
        create("standard") {
            dimension = "distribution"
            isDefault = true
        }
        create("standalone") {
            dimension = "distribution"
        }
    }

    splits {
        abi {
            isEnable = true
            reset()
            include("x86_64", "arm64-v8a")
            isUniversalApk = true
        }
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = file(signingKeystorePath!!)
                storePassword = signingStorePassword
                keyAlias = signingKeyAlias
                keyPassword = signingKeyPassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            } else {
                logger.lifecycle("Release signing not configured; release APKs will be unsigned.")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        create("benchmark") {
            initWith(getByName("release"))
            matchingFallbacks += listOf("release")
            applicationIdSuffix = ".benchmark"
            versionNameSuffix = "-benchmark"
            signingConfig = signingConfigs.getByName("debug")
        }
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
    }
    testOptions {
        // android.util.Log (used for abort diagnostics) returns defaults
        // instead of throwing in plain JVM unit tests.
        unitTests.isReturnDefaultValues = true
        unitTests.all { test ->
            val benchmarksEnabled = providers.gradleProperty("restoid.benchmarks").orNull
                ?: System.getProperty("restoid.benchmarks")
                ?: "false"
            test.systemProperty("restoid.benchmarks", benchmarksEnabled)
            if (benchmarksEnabled.equals("true", ignoreCase = true)) {
                test.testLogging.showStandardStreams = true
            }
        }
    }
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
    kotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21)
        }
    }
    buildFeatures {
        compose = true
        buildConfig = true
        resValues = true
        aidl = true
    }

    packaging {
        jniLibs {
            keepDebugSymbols += "**/*.so"
            useLegacyPackaging = true
        }
    }
    androidResources {
        generateLocaleConfig = true
    }
}

val baseAppVersionCode = checkNotNull(android.defaultConfig.versionCode)
val isBetaRelease = checkNotNull(android.defaultConfig.versionName).contains("-")

androidComponents {
    onVariants { variant ->
        if (variant.buildType == "release" && isBetaRelease) {
            variant.resValues.put(
                variant.makeResValueKey("string", "app_name"),
                ResValue("Restoid Beta")
            )
            variant.resValues.put(
                variant.makeResValueKey("color", "ic_launcher_background"),
                ResValue("#673AB7")
            )
            variant.resValues.put(
                variant.makeResValueKey("color", "ic_launcher_background_end"),
                ResValue("#673AB7")
            )
        }
        val gitBranchField = if (variant.buildType == "debug") {
            debugBuildGitBranch.map { branch ->
                BuildConfigField("String", "\"${escapeBuildConfigString(branch)}\"", "Git branch for debug builds")
            }
        } else {
            providers.provider {
                BuildConfigField("String", "\"\"", null)
            }
        }
        variant.buildConfigFields?.put("BUILD_GIT_BRANCH", gitBranchField)

        variant.outputs.forEach { output ->
            val abi = output.filters
                .find { it.filterType.name == "ABI" }
                ?.identifier

            val abiCode = when (abi) {
                "arm64-v8a" -> 1
                "x86_64" -> 2
                else -> 0
            }

            output.versionCode.set((baseAppVersionCode * 10) + abiCode)
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.material)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material3.adaptive)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.libsu.core)
    implementation(libs.libsu.service)
    implementation(libs.shizuku.api)
    implementation(libs.shizuku.provider)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.coil.compose)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.androidx.biometric)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.aboutlibraries.compose)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.org.json)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}

// This task builds the restic binary from the submodule for each required Android architecture.
tasks.register<Exec>("buildBundledRestic") {
    group = "restic"
    description = "Builds restic binary from submodule using bash script"

    inputs.files(
        rootProject.file("scripts/build_dependencies.sh"),
        rootProject.file(".go-version"),
    ).withPropertyName("resticBuildInputs")
        .withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.files(
        rootProject.fileTree("restic") {
            // Skip git metadata, Go tests/testdata, and unreadable/non-UTF-8 paths that fail Gradle hashing.
            exclude("**/.git", "**/.git/**", "**/testdata/**", "**/*_test.go")
            exclude { !it.file.exists() }
        }
    ).withPropertyName("resticSourceFiles")
        .withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.property("ndkVersion", android.ndkVersion)
    inputs.property("minSdk", android.defaultConfig.minSdk ?: 0)

    outputs.files(
        file("src/main/jniLibs/arm64-v8a/librestic.so"),
        file("src/main/jniLibs/x86_64/librestic.so"),
    ).withPropertyName("resticBinaries")

    workingDir = rootProject.projectDir
    commandLine = listOf("bash", "scripts/build_dependencies.sh", "restic")
}

// This task builds the rclone binary from the submodule for each required Android architecture.
tasks.register<Exec>("buildBundledRclone") {
    group = "rclone"
    description = "Builds rclone binary from submodule using bash script"

    inputs.files(
        rootProject.file("scripts/build_dependencies.sh"),
        rootProject.file(".go-version"),
    ).withPropertyName("rcloneBuildInputs")
        .withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.files(
        rootProject.fileTree("rclone") {
            // Skip git metadata, Go tests/testdata, excluded cmd/gui dist.zip, and non-UTF-8 paths.
            exclude("**/.git", "**/.git/**", "**/testdata/**", "**/*_test.go", "cmd/gui/dist.zip")
            exclude { !it.file.exists() }
        }
    ).withPropertyName("rcloneSourceFiles")
        .withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.property("ndkVersion", android.ndkVersion)
    inputs.property("minSdk", android.defaultConfig.minSdk ?: 0)

    outputs.files(
        file("src/main/jniLibs/arm64-v8a/librclone.so"),
        file("src/main/jniLibs/x86_64/librclone.so"),
    ).withPropertyName("rcloneBinaries")

    workingDir = rootProject.projectDir
    commandLine = listOf("bash", "scripts/build_dependencies.sh", "rclone")
}

// This task builds restoid's SSH-to-SFTP bridge for each required Android architecture.
tasks.register<Exec>("buildBundledSsh") {
    group = "ssh"
    description = "Builds ssh-bridge binary from source using bash script"

    inputs.files(
        rootProject.file("scripts/build_dependencies.sh"),
        rootProject.file(".go-version"),
    ).withPropertyName("sshBuildInputs")
        .withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.files(
        rootProject.fileTree("ssh-bridge") {
            exclude("**/*_test.go")
            exclude { !it.file.exists() }
        }
    ).withPropertyName("sshSourceFiles")
        .withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.property("ndkVersion", android.ndkVersion)
    inputs.property("minSdk", android.defaultConfig.minSdk ?: 0)

    outputs.files(
        file("src/main/jniLibs/arm64-v8a/librestoid_ssh.so"),
        file("src/main/jniLibs/x86_64/librestoid_ssh.so"),
    ).withPropertyName("sshBinaries")

    workingDir = rootProject.projectDir
    commandLine = listOf("bash", "scripts/build_dependencies.sh", "ssh")
}

val skipNativeBuilds = providers.gradleProperty("skipNativeBuilds")
    .map { it.toBoolean() }
    .orElse(false)

if (!skipNativeBuilds.get()) {
    tasks.named("preBuild").configure {
        dependsOn(tasks.named("buildBundledRestic"))
        dependsOn(tasks.named("buildBundledRclone"))
        dependsOn(tasks.named("buildBundledSsh"))
    }
}
