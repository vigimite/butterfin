package dev.butterfin.app.ui.shared

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.butterfin_core.HdrCapabilities

class AppInfoTest {
    private val labels =
        DebugDiagnosticsLabels(
            appVersion = "App version",
            coreVersion = "Core version",
            serverVersion = "Server version",
            device = "Device",
            android = "Android",
            abi = "ABI",
            hdr = "HDR",
            debugTag = "Debug",
            unavailable = "Unavailable",
            sdr = "SDR",
        )

    @Test
    fun formatDeviceModelDeduplicatesManufacturerPrefix() {
        assertEquals("Google Pixel 8", formatDeviceModel("Google", "Pixel 8"))
        assertEquals("Google TV Streamer", formatDeviceModel("Google", "Google TV Streamer"))
        assertEquals("Google Pixel 8", formatDeviceModel("google", "Google Pixel 8"))
        assertEquals("NVIDIA SHIELD Android TV", formatDeviceModel("NVIDIA", "SHIELD Android TV"))
        assertEquals("Pixel 8", formatDeviceModel("", "Pixel 8"))
        assertEquals("Google", formatDeviceModel("Google", "   "))
        assertEquals("", formatDeviceModel(null, null))
    }

    @Test
    fun formatAppVersionIncludesCommitAndOptionalDebugTag() {
        val releaseInfo = sampleAboutInfo(isDebug = false)
        assertEquals("0.1.0 (1) • abc1234", formatAppVersion(releaseInfo, "Debug"))

        val debugInfo = sampleAboutInfo(isDebug = true)
        assertEquals("0.1.0 (1) • abc1234 • Debug", formatAppVersion(debugInfo, "Debug"))

        val noShaInfo = sampleAboutInfo(gitSha = "  ", isDebug = false)
        assertEquals("0.1.0 (1)", formatAppVersion(noShaInfo, "Debug"))
    }

    @Test
    fun formatServerVersionHandlesOnlinePartialAndOfflineStates() {
        assertEquals(
            "Jellyfin Server 10.10.7",
            formatServerVersion(sampleAboutInfo(), "Unavailable"),
        )
        assertEquals(
            "10.10.7",
            formatServerVersion(sampleAboutInfo(serverProductName = null), "Unavailable"),
        )
        assertEquals(
            "Jellyfin Server",
            formatServerVersion(sampleAboutInfo(serverVersion = "  "), "Unavailable"),
        )
        assertEquals(
            "Unavailable",
            formatServerVersion(
                sampleAboutInfo(serverProductName = null, serverVersion = null),
                "Unavailable",
            ),
        )
    }

    @Test
    fun formatHdrSummaryListsSupportedFormatsOrFallsBackToSdr() {
        val allHdr =
            HdrCapabilities(
                hdr10 = true,
                hdr10Plus = true,
                hlg = true,
                dolbyVision = true,
            )
        assertEquals("HDR10, HDR10+, HLG, Dolby Vision", formatHdrSummary(allHdr, "SDR"))

        val partialHdr =
            HdrCapabilities(
                hdr10 = true,
                hdr10Plus = false,
                hlg = true,
                dolbyVision = false,
            )
        assertEquals("HDR10, HLG", formatHdrSummary(partialHdr, "SDR"))

        val sdrOnly =
            HdrCapabilities(
                hdr10 = false,
                hdr10Plus = false,
                hlg = false,
                dolbyVision = false,
            )
        assertEquals("SDR", formatHdrSummary(sdrOnly, "SDR"))
    }

    @Test
    fun formatDebugDiagnosticsFormatsAllFieldsOfflineGracefullyAndExcludesSecrets() {
        val online = formatDebugDiagnostics(sampleAboutInfo(isDebug = true), labels)
        assertEquals(
            listOf(
                "App version: 0.1.0 (1) • abc1234 • Debug",
                "Core version: 0.1.0",
                "Server version: Jellyfin Server 10.10.7",
                "Device: NVIDIA SHIELD Android TV",
                "Android: 11 (API 30)",
                "ABI: arm64-v8a",
                "HDR: HDR10, Dolby Vision",
            ).joinToString("\n"),
            online,
        )
        assertFalse(online.contains("http://", ignoreCase = true))
        assertFalse(online.contains("https://", ignoreCase = true))
        assertFalse(online.contains("token", ignoreCase = true))
        assertFalse(online.contains("username", ignoreCase = true))
        assertFalse(online.contains("userId", ignoreCase = true))

        val offline =
            formatDebugDiagnostics(
                sampleAboutInfo(
                    isDebug = false,
                    serverProductName = null,
                    serverVersion = null,
                    primaryAbi = null,
                    androidVersion = "",
                    hdrCapabilities =
                        HdrCapabilities(
                            hdr10 = false,
                            hdr10Plus = false,
                            hlg = false,
                            dolbyVision = false,
                        ),
                ),
                labels,
            )
        assertEquals(
            listOf(
                "App version: 0.1.0 (1) • abc1234",
                "Core version: 0.1.0",
                "Server version: Unavailable",
                "Device: NVIDIA SHIELD Android TV",
                "Android: API 30",
                "ABI: Unavailable",
                "HDR: SDR",
            ).joinToString("\n"),
            offline,
        )
    }

    @Test
    fun projectLinksAndOpenSourceAttributionsMatchExpectedMetadata() {
        assertEquals("GPL-3.0-only", BUTTERFIN_LICENSE)
        assertEquals(
            listOf(
                "https://butterfin.dev",
                "https://github.com/vigimite/butterfin",
                "https://butterfin.dev/privacy",
                "https://butterfin.dev/support",
            ),
            BUTTERFIN_PROJECT_LINKS.map { it.url },
        )
        assertEquals(
            listOf(
                "butterfin.dev",
                "github.com/vigimite/butterfin",
                "butterfin.dev/privacy",
                "butterfin.dev/support",
            ),
            BUTTERFIN_PROJECT_LINKS.map { it.displayHost },
        )
        assertEquals(
            listOf(
                "Rust",
                "UniFFI",
                "Rusqlite",
                "Reqwest",
                "AndroidX / Jetpack Compose",
                "Media3 / ExoPlayer",
                "Coil",
            ),
            OPEN_SOURCE_ATTRIBUTIONS.map { it.name },
        )
        assertTrue(OPEN_SOURCE_ATTRIBUTIONS.all { it.license.isNotBlank() })
    }

    private fun sampleAboutInfo(
        gitSha: String = "abc1234",
        isDebug: Boolean = false,
        serverProductName: String? = "Jellyfin Server",
        serverVersion: String? = "10.10.7",
        androidVersion: String = "11",
        primaryAbi: String? = "arm64-v8a",
        hdrCapabilities: HdrCapabilities =
            HdrCapabilities(
                hdr10 = true,
                hdr10Plus = false,
                hlg = false,
                dolbyVision = true,
            ),
    ): AppAboutInfo =
        AppAboutInfo(
            appVersionName = "0.1.0",
            appVersionCode = 1,
            gitSha = gitSha,
            isDebug = isDebug,
            coreVersion = "0.1.0",
            serverProductName = serverProductName,
            serverVersion = serverVersion,
            deviceModel = "NVIDIA SHIELD Android TV",
            androidVersion = androidVersion,
            apiLevel = 30,
            primaryAbi = primaryAbi,
            hdrCapabilities = hdrCapabilities,
        )
}
