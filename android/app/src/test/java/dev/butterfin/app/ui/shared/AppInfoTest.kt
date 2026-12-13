package dev.butterfin.app.ui.shared

import org.junit.Assert.assertEquals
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
    fun formatDebugDiagnosticsFormatsOnlineAndOfflineFields() {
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

    private fun sampleAboutInfo(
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
            gitSha = "abc1234",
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
