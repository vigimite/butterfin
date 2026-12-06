package dev.butterfin.app.ui.shared

import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.res.stringResource
import dev.butterfin.app.BuildConfig
import dev.butterfin.app.R
import uniffi.butterfin_core.HdrCapabilities

internal const val BUTTERFIN_LICENSE = "GPL-3.0-only"
internal const val BUTTERFIN_WEBSITE_URL = "https://butterfin.dev"
internal const val BUTTERFIN_SOURCE_URL = "https://github.com/vigimite/butterfin"
internal const val BUTTERFIN_PRIVACY_URL = "https://butterfin.dev/privacy"
internal const val BUTTERFIN_SUPPORT_URL = "https://butterfin.dev/support"

@Immutable
data class AppAboutInfo(
    val appVersionName: String,
    val appVersionCode: Int,
    val gitSha: String,
    val isDebug: Boolean,
    val coreVersion: String,
    val serverProductName: String? = null,
    val serverVersion: String? = null,
    val deviceModel: String,
    val androidVersion: String,
    val apiLevel: Int,
    val primaryAbi: String?,
    val hdrCapabilities: HdrCapabilities,
)

@Immutable
data class DebugDiagnosticsLabels(
    val appVersion: String,
    val coreVersion: String,
    val serverVersion: String,
    val device: String,
    val android: String,
    val abi: String,
    val hdr: String,
    val debugTag: String,
    val unavailable: String,
    val sdr: String,
)

internal enum class ProjectLinkKind {
    Website,
    SourceCode,
    PrivacyPolicy,
    Support,
}

@Immutable
internal data class ProjectLink(
    val kind: ProjectLinkKind,
    val url: String,
    val displayHost: String,
)

@Immutable
data class OpenSourceAttribution(
    val id: String,
    val name: String,
    val license: String,
)

internal val BUTTERFIN_PROJECT_LINKS: List<ProjectLink> =
    listOf(
        ProjectLink(
            kind = ProjectLinkKind.Website,
            url = BUTTERFIN_WEBSITE_URL,
            displayHost = "butterfin.dev",
        ),
        ProjectLink(
            kind = ProjectLinkKind.SourceCode,
            url = BUTTERFIN_SOURCE_URL,
            displayHost = "github.com/vigimite/butterfin",
        ),
        ProjectLink(
            kind = ProjectLinkKind.PrivacyPolicy,
            url = BUTTERFIN_PRIVACY_URL,
            displayHost = "butterfin.dev/privacy",
        ),
        ProjectLink(
            kind = ProjectLinkKind.Support,
            url = BUTTERFIN_SUPPORT_URL,
            displayHost = "butterfin.dev/support",
        ),
    )

internal val OPEN_SOURCE_ATTRIBUTIONS: List<OpenSourceAttribution> =
    listOf(
        OpenSourceAttribution(id = "rust", name = "Rust", license = "MIT / Apache-2.0"),
        OpenSourceAttribution(id = "uniffi", name = "UniFFI", license = "MPL-2.0"),
        OpenSourceAttribution(id = "rusqlite", name = "Rusqlite", license = "MIT"),
        OpenSourceAttribution(id = "reqwest", name = "Reqwest", license = "MIT / Apache-2.0"),
        OpenSourceAttribution(id = "androidx", name = "AndroidX / Jetpack Compose", license = "Apache-2.0"),
        OpenSourceAttribution(id = "media3", name = "Media3 / ExoPlayer", license = "Apache-2.0"),
        OpenSourceAttribution(id = "coil", name = "Coil", license = "Apache-2.0"),
    )

internal fun currentAppAboutInfo(
    coreVersion: String,
    hdrCapabilities: HdrCapabilities,
    serverProductName: String? = null,
    serverVersion: String? = null,
): AppAboutInfo =
    AppAboutInfo(
        appVersionName = BuildConfig.VERSION_NAME,
        appVersionCode = BuildConfig.VERSION_CODE,
        gitSha = BuildConfig.GIT_SHA,
        isDebug = BuildConfig.DEBUG,
        coreVersion = coreVersion,
        serverProductName = serverProductName,
        serverVersion = serverVersion,
        deviceModel = formatDeviceModel(Build.MANUFACTURER, Build.MODEL),
        androidVersion = Build.VERSION.RELEASE.orEmpty(),
        apiLevel = Build.VERSION.SDK_INT,
        primaryAbi = Build.SUPPORTED_ABIS.firstOrNull()?.takeIf { it.isNotBlank() },
        hdrCapabilities = hdrCapabilities,
    )

internal fun formatDeviceModel(
    manufacturer: String?,
    model: String?,
): String {
    val cleanManufacturer = manufacturer?.trim().orEmpty()
    val cleanModel = model?.trim().orEmpty()
    return when {
        cleanManufacturer.isEmpty() -> cleanModel
        cleanModel.isEmpty() -> cleanManufacturer
        cleanModel.startsWith(cleanManufacturer, ignoreCase = true) -> cleanModel
        else -> "$cleanManufacturer $cleanModel"
    }
}

internal fun formatAppVersion(
    info: AppAboutInfo,
    debugSuffix: String,
): String {
    val parts =
        buildList {
            add("${info.appVersionName} (${info.appVersionCode})")
            val sha = info.gitSha.trim()
            if (sha.isNotEmpty()) add(sha)
            if (info.isDebug && debugSuffix.isNotBlank()) add(debugSuffix)
        }
    return parts.joinToString(" • ")
}

internal fun formatServerVersion(
    info: AppAboutInfo,
    unavailableLabel: String,
): String {
    val product = info.serverProductName?.trim().orEmpty()
    val version = info.serverVersion?.trim().orEmpty()
    return when {
        product.isNotEmpty() && version.isNotEmpty() -> "$product $version"
        version.isNotEmpty() -> version
        product.isNotEmpty() -> product
        else -> unavailableLabel
    }
}

internal fun formatAndroidVersion(
    androidVersion: String,
    apiLevel: Int,
): String {
    val release = androidVersion.trim()
    return if (release.isNotEmpty()) {
        "$release (API $apiLevel)"
    } else {
        "API $apiLevel"
    }
}

internal fun formatHdrSummary(
    hdr: HdrCapabilities,
    sdrLabel: String,
): String {
    val formats =
        buildList {
            if (hdr.hdr10) add("HDR10")
            if (hdr.hdr10Plus) add("HDR10+")
            if (hdr.hlg) add("HLG")
            if (hdr.dolbyVision) add("Dolby Vision")
        }
    return if (formats.isEmpty()) sdrLabel else formats.joinToString(", ")
}

internal fun formatDebugDiagnostics(
    info: AppAboutInfo,
    labels: DebugDiagnosticsLabels,
): String =
    listOf(
        "${labels.appVersion}: ${formatAppVersion(info, labels.debugTag)}",
        "${labels.coreVersion}: ${info.coreVersion.trim().ifEmpty { labels.unavailable }}",
        "${labels.serverVersion}: ${formatServerVersion(info, labels.unavailable)}",
        "${labels.device}: ${info.deviceModel.trim().ifEmpty { labels.unavailable }}",
        "${labels.android}: ${formatAndroidVersion(info.androidVersion, info.apiLevel)}",
        "${labels.abi}: ${info.primaryAbi?.trim().orEmpty().ifEmpty { labels.unavailable }}",
        "${labels.hdr}: ${formatHdrSummary(info.hdrCapabilities, labels.sdr)}",
    ).joinToString("\n")

@Composable
internal fun projectLinkLabel(kind: ProjectLinkKind): String =
    stringResource(
        when (kind) {
            ProjectLinkKind.Website -> R.string.settings_about_link_website
            ProjectLinkKind.SourceCode -> R.string.settings_about_link_source
            ProjectLinkKind.PrivacyPolicy -> R.string.settings_about_link_privacy
            ProjectLinkKind.Support -> R.string.settings_about_link_support
        },
    )
