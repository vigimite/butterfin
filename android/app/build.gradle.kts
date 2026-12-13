plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

val gitSha =
    try {
        val exec =
            providers.exec {
                commandLine("git", "rev-parse", "--short", "HEAD")
                isIgnoreExitValue = true
            }
        if (exec.result.get().exitValue == 0) {
            exec.standardOutput.asText
                .get()
                .trim()
                .filter { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
        } else {
            ""
        }
    } catch (_: Exception) {
        ""
    }

val releaseVersionName =
    providers
        .gradleProperty("butterfinVersionName")
        .orNull
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
        ?: "0.2.0"

val releaseVersionCode =
    providers
        .gradleProperty("butterfinVersionCode")
        .orNull
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
        ?.let { raw ->
            raw.toIntOrNull()?.takeIf { it > 0 }
                ?: error("Invalid butterfinVersionCode: $raw")
        }
        ?: 200

val requireReleaseSigning =
    providers
        .gradleProperty("butterfinRequireReleaseSigning")
        .orNull
        ?.equals("true", ignoreCase = true)
        ?: false

val releaseKeystorePath =
    providers
        .environmentVariable("BUTTERFIN_KEYSTORE_PATH")
        .orNull
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
val releaseKeystorePassword =
    providers
        .environmentVariable("BUTTERFIN_KEYSTORE_PASSWORD")
        .orNull
        ?.takeIf { it.isNotEmpty() }
val releaseKeyAlias =
    providers
        .environmentVariable("BUTTERFIN_KEY_ALIAS")
        .orNull
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
val releaseKeyPassword =
    providers
        .environmentVariable("BUTTERFIN_KEY_PASSWORD")
        .orNull
        ?.takeIf { it.isNotEmpty() }

val releaseKeystoreFile =
    releaseKeystorePath?.let { path ->
        if (releaseKeystorePassword == null || releaseKeyAlias == null || releaseKeyPassword == null) {
            error(
                "Incomplete release signing config: set BUTTERFIN_KEYSTORE_PATH, " +
                    "BUTTERFIN_KEYSTORE_PASSWORD, BUTTERFIN_KEY_ALIAS, and BUTTERFIN_KEY_PASSWORD.",
            )
        }
        file(path).also { keystore ->
            if (!keystore.isFile) {
                error("Release keystore not found at: $path")
            }
        }
    } ?: if (requireReleaseSigning) {
        error("Release signing is required: set BUTTERFIN_KEYSTORE_PATH and related env vars.")
    } else {
        null
    }

android {
    namespace = "dev.butterfin.app"
    compileSdk = 37
    buildToolsVersion = "37.0.0"
    ndkVersion = "30.0.16248370"

    defaultConfig {
        applicationId = "dev.butterfin.app"
        minSdk = 26
        targetSdk = 37
        versionCode = releaseVersionCode
        versionName = releaseVersionName
        buildConfigField("String", "GIT_SHA", "\"$gitSha\"")

        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64")
        }
    }

    signingConfigs {
        if (releaseKeystoreFile != null) {
            create("release") {
                storeFile = releaseKeystoreFile
                storePassword = releaseKeystorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        release {
            signingConfig =
                if (releaseKeystoreFile != null) {
                    signingConfigs.getByName("release")
                } else {
                    signingConfigs.getByName("debug")
                }
            isMinifyEnabled = true
            isShrinkResources = true
            ndk {
                debugSymbolLevel = "SYMBOL_TABLE"
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    androidResources {
        generateLocaleConfig = true
    }

    bundle {
        language {
            enableSplit = false
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        jniLibs {
            useLegacyPackaging = false
        }
    }

    lint {
        warningsAsErrors = true
        abortOnError = true
        disable +=
            setOf(
                "AndroidGradlePluginVersion",
                "GradleDependency",
                "IconMissingDensityFolder",
                "MissingTranslation",
            )
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
        }
    }
}

kotlin {
    compilerOptions {
        allWarningsAsErrors.set(true)
    }
}

composeCompiler {
    stabilityConfigurationFiles.add(
        layout.projectDirectory.file("compose_stability.conf"),
    )
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.tv.material)
    implementation(libs.androidx.profileinstaller)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.exoplayer.hls)
    implementation(libs.media3.session)
    implementation(libs.media3.ui.compose)
    implementation(libs.jna) {
        artifact { type = "aar" }
    }

    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.compose.ui.test.junit4)
}
