package dev.butterfin.app.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import dev.butterfin.app.downloads.DownloadTransferMetrics
import dev.butterfin.app.downloads.DownloadsState
import dev.butterfin.app.testMediaCard
import dev.butterfin.app.ui.mobile.CompactDownloadBadge
import dev.butterfin.app.ui.mobile.DownloadsStateHolder
import dev.butterfin.app.ui.mobile.LocalDownloadsStateHolder
import dev.butterfin.app.ui.mobile.MobileMediaCard
import dev.butterfin.app.ui.mobile.rememberDownloadsSlice
import dev.butterfin.app.ui.mobile.resolveCompactDownloadBadge
import dev.butterfin.app.ui.shared.ButterfinCardChrome
import dev.butterfin.app.ui.shared.ButterfinTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import uniffi.butterfin_core.DownloadItem
import uniffi.butterfin_core.DownloadQuality
import uniffi.butterfin_core.DownloadStatus
import uniffi.butterfin_core.MediaKind

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en-rUS-w960dp-h540dp-land-xhdpi")
class ComposeRecompositionPerfTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun butterfinThemeSharesCardChromeAcrossSiblingConsumersAndRecompositions() {
        var first: ButterfinCardChrome? = null
        var second: ButterfinCardChrome? = null
        var latestInTheme: ButterfinCardChrome? = null
        var themeTick by mutableIntStateOf(0)
        var readerRecompositions = 0
        var lastTickSeen = -1

        composeRule.setContent {
            val currentTick = themeTick
            val onFirst =
                remember {
                    { chrome: ButterfinCardChrome ->
                        first = chrome
                        readerRecompositions += 1
                    }
                }
            val onSecond = remember { { chrome: ButterfinCardChrome -> second = chrome } }
            ButterfinTheme {
                lastTickSeen = currentTick
                latestInTheme = ButterfinTheme.cardChrome
                CardChromeReader(onFirst)
                CardChromeReader(onSecond)
            }
        }
        composeRule.waitForIdle()

        assertNotNull(first)
        assertSame(first, second)
        assertSame(first, latestInTheme)
        val initialChrome = first
        val baselineRecompositions = readerRecompositions

        composeRule.runOnUiThread { themeTick = 1 }
        composeRule.waitForIdle()

        assertEquals(1, lastTickSeen)
        assertSame(initialChrome, latestInTheme)
        assertEquals(baselineRecompositions, readerRecompositions)
    }

    @Test
    fun mobileDownloadProgressTicksDoNotRecomposeUnrelatedBadgeSlices() {
        val activeCard = testMediaCard(id = "mov-active", title = "Active Movie")
        val unrelatedCard = testMediaCard(id = "mov-other", title = "Other Movie")
        val baseDownload =
            DownloadItem(
                downloadId = "dl-active",
                itemId = activeCard.id,
                mediaKind = MediaKind.MOVIE,
                title = activeCard.title,
                subtitle = null,
                seriesId = null,
                seriesName = null,
                seasonNumber = null,
                episodeNumber = null,
                quality = DownloadQuality.HIGH1080P,
                status = DownloadStatus.DOWNLOADING,
                failureReason = null,
                progressFraction = 0.10f,
                bytesDownloaded = 10_000_000uL,
                estimatedTotalBytes = 100_000_000uL,
                posterPath = null,
                resumePositionMs = 0uL,
            )
        val holder = DownloadsStateHolder(DownloadsState(items = listOf(baseDownload)))
        var unrelatedSliceRecompositions = 0
        var activeSliceRecompositions = 0
        var lastUnrelatedBadge: CompactDownloadBadge? = null
        var lastActiveBadge: CompactDownloadBadge? = null

        composeRule.setContent {
            CompositionLocalProvider(LocalDownloadsStateHolder provides holder) {
                ButterfinTheme {
                    Row {
                        MobileMediaCard(card = activeCard, onClick = {}, onLongClick = {})
                        DownloadBadgeSliceProbe(
                            itemId = unrelatedCard.id,
                            mediaKind = unrelatedCard.kind,
                            onCompose = { badge ->
                                lastUnrelatedBadge = badge
                                unrelatedSliceRecompositions += 1
                            },
                        )
                        DownloadBadgeSliceProbe(
                            itemId = activeCard.id,
                            mediaKind = activeCard.kind,
                            onCompose = { badge ->
                                lastActiveBadge = badge
                                activeSliceRecompositions += 1
                            },
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()

        val baselineUnrelated = unrelatedSliceRecompositions
        val baselineActive = activeSliceRecompositions

        repeat(5) { step ->
            val pct = (step + 2) * 10
            val nextItem =
                baseDownload.copy(
                    progressFraction = pct / 100f,
                    bytesDownloaded = (pct * 1_000_000L).toULong(),
                )
            val nextMetrics =
                mapOf(
                    baseDownload.downloadId to DownloadTransferMetrics(bytesPerSecond = 2_000_000L, remainingSeconds = 40L - step * 5L),
                )
            composeRule.runOnUiThread {
                holder.state = holder.state.withUpdated(items = listOf(nextItem), activeMetricsByDownloadId = nextMetrics)
            }
            composeRule.waitForIdle()
        }

        composeRule.onNodeWithContentDescription("Downloading 60%").assertIsDisplayed()
        assertEquals(null, lastUnrelatedBadge)
        assertEquals(60, lastActiveBadge?.progressPercent)
        assertEquals(baselineUnrelated, unrelatedSliceRecompositions)
        assertTrue(activeSliceRecompositions > baselineActive)
    }
}

@Composable
private fun CardChromeReader(onRead: (ButterfinCardChrome) -> Unit) {
    val chrome = ButterfinTheme.cardChrome
    SideEffect { onRead(chrome) }
}

@Composable
private fun DownloadBadgeSliceProbe(
    itemId: String,
    mediaKind: MediaKind,
    onCompose: (CompactDownloadBadge?) -> Unit,
) {
    val badge by rememberDownloadsSlice(itemId, mediaKind) { resolveCompactDownloadBadge(it, itemId, mediaKind) }
    val current = badge
    SideEffect { onCompose(current) }
}
