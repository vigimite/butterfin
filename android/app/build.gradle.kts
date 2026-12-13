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
        manifestPlaceholders["appLabel"] = "@string/app_name"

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
        debug {
            applicationIdSuffix = ".debug"
            manifestPlaceholders["appLabel"] = "Butterfin Debug"
        }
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
        create("dev") {
            initWith(getByName("release"))
            applicationIdSuffix = ".dev"
            versionNameSuffix = "-dev"
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
            manifestPlaceholders["appLabel"] = "Butterfin Dev"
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
    if (providers.gradleProperty("butterfinComposeReports").orNull == "true") {
        val reportDir = layout.buildDirectory.dir("compose_compiler")
        reportsDestination.set(reportDir)
        metricsDestination.set(reportDir)
    }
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

val composeStabilityReportDir = layout.buildDirectory.dir("compose_compiler")
val composeReportsEnabled = providers.gradleProperty("butterfinComposeReports").orNull == "true"

tasks.register("verifyComposeStability") {
    group = "verification"
    description = "Verify Compose compiler stability and skippability metrics."
    dependsOn("compileDebugKotlin")
    val reportDirProvider = composeStabilityReportDir
    val enabled = composeReportsEnabled
    doLast {
        check(enabled) {
            "Pass -PbutterfinComposeReports=true so Compose compiler reports are generated."
        }
        val dir = reportDirProvider.get().asFile
        val csvFile = dir.resolve("app-composables.csv")
        val classesFile = dir.resolve("app-classes.txt")
        val composablesFile = dir.resolve("app-composables.txt")
        val moduleJsonFile = dir.resolve("debug/app-module.json")
        check(csvFile.isFile && classesFile.isFile && composablesFile.isFile) {
            "Compose compiler reports missing under ${dir.absolutePath}. Run with --rerun on :app:compileDebugKotlin."
        }

        val rawCsvLines = csvFile.readLines().filter { it.isNotBlank() }
        check(rawCsvLines.size > 1) {
            "Compose composables CSV is empty: ${csvFile.absolutePath}"
        }
        val header = rawCsvLines.first().split(',')
        val packageCol = header.indexOf("package")
        val nameCol = header.indexOf("name")
        val skippableCol = header.indexOf("skippable")
        val restartableCol = header.indexOf("restartable")
        check(packageCol >= 0 && nameCol >= 0 && skippableCol >= 0 && restartableCol >= 0) {
            "Unexpected Compose composables CSV header: ${rawCsvLines.first()}"
        }
        val requiredCols = maxOf(packageCol, nameCol, skippableCol, restartableCol) + 1
        val csvLines = rawCsvLines.drop(1)
        check(csvLines.any { it.startsWith("dev.butterfin.app.ui.tv.TvHomeScreen,") }) {
            "Compose report looks overwritten by unit tests (${csvLines.size} rows). Re-run :app:compileDebugKotlin --rerun without test tasks."
        }
        val nonSkippable =
            csvLines.mapNotNull { line ->
                val cols = line.split(',')
                if (cols.size >= requiredCols && cols[restartableCol] == "1" && cols[skippableCol] == "0") {
                    "${cols[packageCol]}.${cols[nameCol]}"
                } else {
                    null
                }
            }
        check(nonSkippable.isEmpty()) {
            "Restartable non-skippable composables found: ${nonSkippable.joinToString()}"
        }

        val uiStateSuffixes =
            listOf(
                "State",
                "Holder",
                "Chrome",
                "Memory",
                "Flag",
                "Spec",
                "Info",
                "Item",
                "Config",
                "Metrics",
                "Summary",
                "Badge",
                "Option",
            )
        val unstableUiClasses =
            classesFile.readLines().mapNotNull { line ->
                if (!line.startsWith("unstable class dev.butterfin.app.")) return@mapNotNull null
                val className = line.removePrefix("unstable class ").substringBefore(' ').trim()
                val simpleName = className.substringAfterLast('.')
                if (uiStateSuffixes.any { simpleName.endsWith(it) }) className else null
            }
        check(unstableUiClasses.isEmpty()) {
            "Unstable Compose UI state/holder classes found: ${unstableUiClasses.joinToString()}"
        }

        val allowedUnstableParams =
            setOf(
                "unstable keys: Array<out Any?>",
                "unstable stepKey: Any? = @static <expression>",
                "unstable sessionKey: Any?",
                "unstable numberFormatter: NumberFormat",
            )
        val unexpectedUnstableParams = mutableListOf<String>()
        var currentComposable: String? = null
        for (rawLine in composablesFile.readLines()) {
            val trimmed = rawLine.trim()
            if ("fun dev.butterfin.app." in trimmed && trimmed.endsWith("(")) {
                currentComposable = trimmed.substringAfter("fun ").substringBefore("(")
            } else if (trimmed.startsWith(")")) {
                currentComposable = null
            } else if (currentComposable != null && trimmed.startsWith("unstable ") && trimmed !in allowedUnstableParams) {
                unexpectedUnstableParams.add("$currentComposable -> $trimmed")
            }
        }
        check(unexpectedUnstableParams.isEmpty()) {
            "Unexpected unstable composable parameters found:\n${unexpectedUnstableParams.joinToString("\n")}"
        }

        val summary = if (moduleJsonFile.isFile) moduleJsonFile.readText() else ""
        logger.lifecycle("Compose stability OK (${csvLines.size} named composables verified).\n$summary")
    }
}
