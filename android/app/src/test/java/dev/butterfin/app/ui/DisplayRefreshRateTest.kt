package dev.butterfin.app.ui

import dev.butterfin.app.ui.player.DisplayModeCandidate
import dev.butterfin.app.ui.player.DisplayModeHost
import dev.butterfin.app.ui.player.DisplayRefreshRateController
import dev.butterfin.app.ui.player.selectBestDisplayMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import uniffi.butterfin_core.MatchFrameRateMode

class DisplayRefreshRateTest {
    private val mode4k60 = DisplayModeCandidate(modeId = 1, physicalWidth = 3840, physicalHeight = 2160, refreshRateHz = 60.0f)
    private val mode4k5994 = DisplayModeCandidate(modeId = 2, physicalWidth = 3840, physicalHeight = 2160, refreshRateHz = 59.94f)
    private val mode4k50 = DisplayModeCandidate(modeId = 3, physicalWidth = 3840, physicalHeight = 2160, refreshRateHz = 50.0f)
    private val mode4k24 = DisplayModeCandidate(modeId = 4, physicalWidth = 3840, physicalHeight = 2160, refreshRateHz = 24.0f)
    private val mode4k23976 = DisplayModeCandidate(modeId = 5, physicalWidth = 3840, physicalHeight = 2160, refreshRateHz = 23.976f)
    private val mode4k48 = DisplayModeCandidate(modeId = 6, physicalWidth = 3840, physicalHeight = 2160, refreshRateHz = 48.0f)
    private val mode4k100 = DisplayModeCandidate(modeId = 7, physicalWidth = 3840, physicalHeight = 2160, refreshRateHz = 100.0f)
    private val mode4k11988 = DisplayModeCandidate(modeId = 8, physicalWidth = 3840, physicalHeight = 2160, refreshRateHz = 119.88f)
    private val mode4k120 = DisplayModeCandidate(modeId = 9, physicalWidth = 3840, physicalHeight = 2160, refreshRateHz = 120.0f)
    private val mode1080p24 = DisplayModeCandidate(modeId = 20, physicalWidth = 1920, physicalHeight = 1080, refreshRateHz = 24.0f)
    private val mode1080p23976 = DisplayModeCandidate(modeId = 21, physicalWidth = 1920, physicalHeight = 1080, refreshRateHz = 23.976f)

    @Test
    fun exactMatchDistinguishesFractionalAndIntegerRates() {
        val supported = listOf(mode4k60, mode4k5994, mode4k50, mode4k24, mode4k23976)

        assertEquals(mode4k23976, selectBestDisplayMode(mode4k60, supported, 23.976f))
        assertEquals(mode4k23976, selectBestDisplayMode(mode4k60, supported, 24_000f / 1_001f))
        assertEquals(mode4k24, selectBestDisplayMode(mode4k60, supported, 24.0f))
        assertEquals(mode4k5994, selectBestDisplayMode(mode4k60, supported, 59.94f))
        assertEquals(mode4k60, selectBestDisplayMode(mode4k5994, supported, 60.0f))
        assertEquals(mode4k50, selectBestDisplayMode(mode4k60, supported, 50.0f))
    }

    @Test
    fun integerMultiplesPreferCleanFractionalAndLowestMultiple() {
        val highRefreshSupported = listOf(mode4k60, mode4k5994, mode4k11988, mode4k120)
        assertEquals(mode4k120, selectBestDisplayMode(mode4k60, highRefreshSupported, 24.0f))
        assertEquals(mode4k11988, selectBestDisplayMode(mode4k60, highRefreshSupported, 23.976f))
        assertEquals(mode4k11988, selectBestDisplayMode(mode4k120, highRefreshSupported, 23.976f))
        assertEquals(mode4k120, selectBestDisplayMode(mode4k11988, highRefreshSupported, 24.0f))

        val palMultiples = listOf(mode4k60, mode4k100, mode4k50)
        assertEquals(mode4k50, selectBestDisplayMode(mode4k60, palMultiples, 25.0f))

        val ntscMultiples = listOf(mode4k60, mode4k5994)
        assertEquals(mode4k5994, selectBestDisplayMode(mode4k60, ntscMultiples, 29.97f))
        assertEquals(mode4k5994, selectBestDisplayMode(mode4k60, ntscMultiples, 30_000f / 1_001f))

        val filmMultiples = listOf(mode4k60, mode4k120, mode4k48)
        assertEquals(mode4k48, selectBestDisplayMode(mode4k60, filmMultiples, 24.0f))
        assertEquals(mode4k120, selectBestDisplayMode(mode4k120, filmMultiples, 24.0f))
    }

    @Test
    fun rejectsNonIntegerRatiosAndPreservesPhysicalResolution() {
        val sixtyOnly = listOf(mode4k60, mode4k5994)
        assertNull(selectBestDisplayMode(mode4k60, sixtyOnly, 24.0f))
        assertNull(selectBestDisplayMode(mode4k60, sixtyOnly, 23.976f))
        assertNull(selectBestDisplayMode(mode4k60, sixtyOnly, 25.0f))

        val fourKCurrentWith1080p24 = listOf(mode4k60, mode1080p24, mode1080p23976)
        assertNull(selectBestDisplayMode(mode4k60, fourKCurrentWith1080p24, 24.0f))
        assertNull(selectBestDisplayMode(mode4k60, fourKCurrentWith1080p24, 23.976f))

        val mixedResolutions = listOf(mode1080p24, mode4k24, mode4k60)
        assertEquals(mode4k24, selectBestDisplayMode(mode4k60, mixedResolutions, 24.0f))
    }

    @Test
    fun rejectsInvalidZeroNegativeAndNonFiniteFrameRates() {
        val supported = listOf(mode4k60, mode4k24, mode4k23976)

        assertNull(selectBestDisplayMode(mode4k60, supported, 0f))
        assertNull(selectBestDisplayMode(mode4k60, supported, -1f))
        assertNull(selectBestDisplayMode(mode4k60, supported, Float.NaN))
        assertNull(selectBestDisplayMode(mode4k60, supported, Float.POSITIVE_INFINITY))
        assertNull(selectBestDisplayMode(mode4k60, supported, Float.NEGATIVE_INFINITY))
        assertNull(selectBestDisplayMode(mode4k60, emptyList(), 24.0f))
    }

    @Test
    fun controllerAppliesOnlyInAlwaysModeAvoidsRedundantWritesAndRestoresIdempotently() {
        val host =
            FakeDisplayModeHost(
                current = mode4k60,
                supported = listOf(mode4k60, mode4k5994, mode4k24, mode4k23976),
            )
        val controller = DisplayRefreshRateController(host)

        controller.applyForVideoFrameRate(MatchFrameRateMode.OFF, 23.976f)
        controller.applyForVideoFrameRate(MatchFrameRateMode.SEAMLESS_ONLY, 23.976f)
        controller.restore()
        assertEquals(emptyList<Int>(), host.writes)

        controller.applyForVideoFrameRate(MatchFrameRateMode.ALWAYS, 60.0f)
        assertEquals(emptyList<Int>(), host.writes)

        controller.applyForVideoFrameRate(MatchFrameRateMode.ALWAYS, 23.976f)
        assertEquals(listOf(mode4k23976.modeId), host.writes)
        assertEquals(mode4k23976.modeId, host.preferredModeId)

        controller.applyForVideoFrameRate(MatchFrameRateMode.ALWAYS, 23.976f)
        assertEquals(listOf(mode4k23976.modeId), host.writes)

        controller.applyForVideoFrameRate(MatchFrameRateMode.ALWAYS, 25.0f)
        assertEquals(listOf(mode4k23976.modeId, 0), host.writes)
        assertEquals(0, host.preferredModeId)

        controller.applyForVideoFrameRate(MatchFrameRateMode.ALWAYS, 24.0f)
        assertEquals(listOf(mode4k23976.modeId, 0, mode4k24.modeId), host.writes)

        controller.applyForVideoFrameRate(MatchFrameRateMode.SEAMLESS_ONLY, 24.0f)
        assertEquals(listOf(mode4k23976.modeId, 0, mode4k24.modeId, 0), host.writes)
        assertEquals(0, host.preferredModeId)

        controller.applyForVideoFrameRate(MatchFrameRateMode.ALWAYS, 24.0f)
        controller.restore()
        controller.restore()
        assertEquals(
            listOf(mode4k23976.modeId, 0, mode4k24.modeId, 0, mode4k24.modeId, 0),
            host.writes,
        )
        assertEquals(0, host.preferredModeId)
    }

    @Test
    fun controllerSwitchesAppliedModeToNativeRateAndRestoresOnInvalidFrameRate() {
        val host =
            FakeDisplayModeHost(
                current = mode4k60,
                supported = listOf(mode4k60, mode4k24),
            )
        val controller = DisplayRefreshRateController(host)

        controller.applyForVideoFrameRate(MatchFrameRateMode.ALWAYS, 24.0f)
        assertEquals(listOf(mode4k24.modeId), host.writes)

        controller.applyForVideoFrameRate(MatchFrameRateMode.ALWAYS, 60.0f)
        assertEquals(listOf(mode4k24.modeId, mode4k60.modeId), host.writes)
        assertEquals(mode4k60.modeId, host.preferredModeId)

        controller.restore()
        assertEquals(listOf(mode4k24.modeId, mode4k60.modeId, 0), host.writes)
        assertEquals(0, host.preferredModeId)

        controller.applyForVideoFrameRate(MatchFrameRateMode.ALWAYS, 24.0f)
        controller.applyForVideoFrameRate(MatchFrameRateMode.ALWAYS, -1f)
        assertEquals(0, host.preferredModeId)

        controller.applyForVideoFrameRate(MatchFrameRateMode.ALWAYS, 24.0f)
        controller.applyForVideoFrameRate(MatchFrameRateMode.ALWAYS, 0f)
        assertEquals(0, host.preferredModeId)
    }

    @Test
    fun controllerSkipsWritesWhenExternallyAtTargetRateUnlessForceAppliedOrPendingRestore() {
        val externalHost =
            FakeDisplayModeHost(
                current = mode4k24,
                supported = listOf(mode4k60, mode4k24),
            )
        val externalController = DisplayRefreshRateController(externalHost)

        externalController.applyForVideoFrameRate(MatchFrameRateMode.ALWAYS, 24.0f)
        externalController.restore()
        assertEquals(emptyList<Int>(), externalHost.writes)

        externalController.applyForVideoFrameRate(MatchFrameRateMode.ALWAYS, 24.0f, forceApply = true)
        assertEquals(listOf(mode4k24.modeId), externalHost.writes)
        externalController.restore()
        assertEquals(listOf(mode4k24.modeId, 0), externalHost.writes)

        externalController.applyForVideoFrameRate(MatchFrameRateMode.ALWAYS, 24.0f)
        assertEquals(listOf(mode4k24.modeId, 0, mode4k24.modeId), externalHost.writes)

        externalController.restore()
        externalHost.current = mode4k60
        externalController.applyForVideoFrameRate(MatchFrameRateMode.ALWAYS, 60.0f)
        assertEquals(listOf(mode4k24.modeId, 0, mode4k24.modeId, 0), externalHost.writes)
    }

    @Test
    fun controllerHandlesMissingDisplayGracefully() {
        val host = FakeDisplayModeHost(current = null, supported = emptyList())
        val controller = DisplayRefreshRateController(host)

        controller.applyForVideoFrameRate(MatchFrameRateMode.ALWAYS, 24.0f)
        controller.restore()
        assertEquals(emptyList<Int>(), host.writes)
    }

    private class FakeDisplayModeHost(
        var current: DisplayModeCandidate?,
        private val supported: List<DisplayModeCandidate>,
    ) : DisplayModeHost {
        var preferredModeId: Int = 0
        val writes = mutableListOf<Int>()

        override fun currentMode(): DisplayModeCandidate? = current

        override fun supportedModes(): List<DisplayModeCandidate> = supported

        override fun preferredDisplayModeId(): Int = preferredModeId

        override fun setPreferredDisplayModeId(modeId: Int) {
            preferredModeId = modeId
            writes.add(modeId)
            if (modeId != 0) {
                current = supported.firstOrNull { it.modeId == modeId } ?: current
            }
        }
    }
}
