package dev.butterfin.app.ui

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isFocusable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import coil3.Uri
import coil3.asImage
import coil3.decode.DataSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.ImageFetchResult
import coil3.intercept.Interceptor
import coil3.memory.MemoryCache
import coil3.request.ImageRequest
import coil3.request.ImageResult
import coil3.request.Options
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.request.crossfadeMillis
import coil3.size.Precision
import coil3.size.Scale
import coil3.size.Size
import coil3.size.SizeResolver
import dev.butterfin.app.state.HomeState
import dev.butterfin.app.ui.shared.ButterfinTheme
import dev.butterfin.app.ui.tv.HOME_BACKDROP_DEBOUNCE_MS
import dev.butterfin.app.ui.tv.IDLE_CLOCK_TEST_TAG
import dev.butterfin.app.ui.tv.IDLE_DATE_TEST_TAG
import dev.butterfin.app.ui.tv.IDLE_SLIDE_FALLBACK_TEST_TAG
import dev.butterfin.app.ui.tv.IDLE_SLIDE_IMAGE_TEST_TAG
import dev.butterfin.app.ui.tv.LoadedBackdrop
import dev.butterfin.app.ui.tv.TV_BACKDROP_IMAGE_TEST_TAG
import dev.butterfin.app.ui.tv.TV_BACKDROP_SCRIM_TEST_TAG
import dev.butterfin.app.ui.tv.TvBackdropScrim
import dev.butterfin.app.ui.tv.TvHomeScreen
import dev.butterfin.app.ui.tv.TvIdleScreen
import dev.butterfin.app.ui.tv.buildSizedBackdropRequest
import dev.butterfin.app.ui.tv.buildSizedLogoRequest
import dev.butterfin.app.ui.tv.loadBackdropPainter
import dev.butterfin.app.ui.tv.resolveBackdrop
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import uniffi.butterfin_core.CardAspect
import uniffi.butterfin_core.CardClickAction
import uniffi.butterfin_core.IdleBackdropItem
import uniffi.butterfin_core.ItemMetadata
import uniffi.butterfin_core.MediaCard
import uniffi.butterfin_core.MediaKind
import uniffi.butterfin_core.MediaRail
import uniffi.butterfin_core.RailKind
import java.io.IOException
import kotlin.math.roundToInt

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en-rUS-w960dp-h540dp-land-television-xhdpi")
class TvBackdropCrossfadeTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun resolveBackdropHandlesPrimaryFallbackEmptyCancellationAndIdentitySemantics() {
        runBlocking {
            val primaryPainter = ColorPainter(Color.Red)
            val fallbackPainter = ColorPainter(Color.Blue)
            val calls = mutableListOf<Triple<String, Int, Int>>()

            val primary =
                resolveBackdrop(
                    backdropUrl = "https://example.test/primary.webp",
                    fallbackUrl = "https://example.test/fallback.webp",
                    contentDescription = "Arrival",
                    widthPx = 1280,
                    heightPx = 720,
                    loadPainter = { url, w, h ->
                        calls.add(Triple(url, w, h))
                        if (url == "https://example.test/primary.webp") primaryPainter else fallbackPainter
                    },
                )
            assertNotNull(primary)
            assertEquals("https://example.test/primary.webp", primary!!.url)
            assertSame(primaryPainter, primary.painter)
            assertEquals(IntSize(1280, 720), primary.sizePx)
            assertEquals(listOf(Triple("https://example.test/primary.webp", 1280, 720)), calls)

            calls.clear()
            val unchanged =
                resolveBackdrop(
                    backdropUrl = "https://example.test/primary.webp",
                    fallbackUrl = "https://example.test/other-fallback.webp",
                    contentDescription = "Arrival Ep 2",
                    widthPx = 1280,
                    heightPx = 720,
                    currentDisplayed = primary,
                    loadPainter = { url, w, h ->
                        calls.add(Triple(url, w, h))
                        fallbackPainter
                    },
                )
            assertSame(primary, unchanged)
            assertTrue(calls.isEmpty())

            val fallbackOnNullResult =
                resolveBackdrop(
                    backdropUrl = "https://example.test/broken.webp",
                    fallbackUrl = "https://example.test/fallback.webp",
                    contentDescription = "Blade Runner",
                    widthPx = 1280,
                    heightPx = 720,
                    loadPainter = { url, w, h ->
                        calls.add(Triple(url, w, h))
                        if (url == "https://example.test/fallback.webp") fallbackPainter else null
                    },
                )
            assertNotNull(fallbackOnNullResult)
            assertEquals("https://example.test/fallback.webp", fallbackOnNullResult!!.url)
            assertEquals(
                listOf(
                    Triple("https://example.test/broken.webp", 1280, 720),
                    Triple("https://example.test/fallback.webp", 1280, 720),
                ),
                calls,
            )

            calls.clear()
            val fallbackOnException =
                resolveBackdrop(
                    backdropUrl = "https://example.test/throws.webp",
                    fallbackUrl = "https://example.test/fallback.webp",
                    contentDescription = "Dune",
                    widthPx = 1280,
                    heightPx = 720,
                    loadPainter = { url, w, h ->
                        calls.add(Triple(url, w, h))
                        if (url == "https://example.test/throws.webp") {
                            throw IllegalStateException("decode failed")
                        }
                        fallbackPainter
                    },
                )
            assertEquals("https://example.test/fallback.webp", fallbackOnException?.url)

            calls.clear()
            val duplicateFailing =
                resolveBackdrop(
                    backdropUrl = "https://example.test/same-broken.webp",
                    fallbackUrl = "https://example.test/same-broken.webp",
                    contentDescription = "Broken",
                    widthPx = 1280,
                    heightPx = 720,
                    loadPainter = { url, w, h ->
                        calls.add(Triple(url, w, h))
                        null
                    },
                )
            assertNull(duplicateFailing)
            assertEquals(1, calls.size)

            calls.clear()
            val emptyUrls =
                resolveBackdrop(
                    backdropUrl = "   ",
                    fallbackUrl = null,
                    contentDescription = "Empty",
                    widthPx = 1280,
                    heightPx = 720,
                    currentDisplayed = primary,
                    loadPainter = { url, w, h ->
                        calls.add(Triple(url, w, h))
                        fallbackPainter
                    },
                )
            assertNull(emptyUrls)
            assertTrue(calls.isEmpty())

            val zeroBounds =
                resolveBackdrop(
                    backdropUrl = "https://example.test/new.webp",
                    fallbackUrl = null,
                    contentDescription = "Zero",
                    widthPx = 0,
                    heightPx = 720,
                    currentDisplayed = primary,
                    loadPainter = { url, w, h ->
                        calls.add(Triple(url, w, h))
                        fallbackPainter
                    },
                )
            assertSame(primary, zeroBounds)
            assertTrue(calls.isEmpty())

            var cancellationRethrown = false
            try {
                resolveBackdrop(
                    backdropUrl = "https://example.test/cancel.webp",
                    fallbackUrl = "https://example.test/fallback.webp",
                    contentDescription = "Cancel",
                    widthPx = 1280,
                    heightPx = 720,
                    loadPainter = { _, _, _ -> throw CancellationException("cancelled") },
                )
            } catch (_: CancellationException) {
                cancellationRethrown = true
            }
            assertTrue(cancellationRethrown)

            val sharedPainter = ColorPainter(Color.Cyan)
            val a1 = LoadedBackdrop("https://example.test/a.webp", sharedPainter, "A1", IntSize(1280, 720))
            val a2 = LoadedBackdrop("https://example.test/a.webp", fallbackPainter, "A2", IntSize(1280, 720))
            val b1 = LoadedBackdrop("https://example.test/b.webp", sharedPainter, "B1", IntSize(1280, 720))
            assertEquals(a1, a2)
            assertEquals(a1.hashCode(), a2.hashCode())
            assertNotEquals(a1, b1)
            assertNotEquals(b1, a1)
        }
    }

    @Test
    fun tvBackdropScrimKeepsPreviousInFlightCancelsSupersededAndCrossfadesOnRevisit() {
        val urlA = "https://example.test/a.webp"
        val urlB = "https://example.test/b.webp"
        val urlC = "https://example.test/c.webp"
        val urlBroken = "https://example.test/broken.webp"
        val urlFallback = "https://example.test/fallback.webp"
        val painterA = ColorPainter(Color.Red)
        val painterC = ColorPainter(Color.Blue)
        val painterFallback = ColorPainter(Color.Green)

        val pending = HashMap<String, CompletableDeferred<Painter?>>()
        val instantPainters = HashMap<String, Painter?>()
        val requestedSizes = HashMap<String, IntSize>()
        val loadCounts = HashMap<String, Int>()
        val cancelledUrls = mutableSetOf<String>()

        var primaryUrl by mutableStateOf<String?>(urlA)
        var fallbackUrl by mutableStateOf<String?>(null)
        var title by mutableStateOf("Movie A")

        composeRule.mainClock.autoAdvance = false
        try {
            composeRule.setContent {
                ButterfinTheme {
                    TvBackdropScrim(
                        backdropUrl = primaryUrl,
                        fallbackUrl = fallbackUrl,
                        contentDescription = title,
                        crossfadeMs = 220,
                        loadBackdrop = { url, widthPx, heightPx ->
                            requestedSizes[url] = IntSize(widthPx, heightPx)
                            loadCounts[url] = (loadCounts[url] ?: 0) + 1
                            if (instantPainters.containsKey(url)) {
                                instantPainters[url]
                            } else {
                                val deferred = CompletableDeferred<Painter?>()
                                pending[url] = deferred
                                try {
                                    deferred.await()
                                } catch (cancelled: CancellationException) {
                                    cancelledUrls.add(url)
                                    throw cancelled
                                }
                            }
                        },
                        modifier = Modifier.size(width = 640.dp, height = 360.dp),
                    )
                }
            }

            composeRule.mainClock.advanceTimeBy(50L)
            composeRule.waitForIdle()
            assertEquals(IntSize(1280, 720), requestedSizes[urlA])
            assertTrue(pending.containsKey(urlA))
            composeRule.onNodeWithTag(TV_BACKDROP_SCRIM_TEST_TAG).assertDoesNotExist()

            applyState { pending.getValue(urlA).complete(painterA) }
            composeRule.mainClock.advanceTimeBy(300L)
            composeRule.waitForIdle()
            composeRule
                .onNode(hasTestTag(TV_BACKDROP_IMAGE_TEST_TAG) and hasContentDescription("Movie A"))
                .assertIsDisplayed()
            composeRule.onNodeWithTag(TV_BACKDROP_SCRIM_TEST_TAG).assertIsDisplayed()

            applyState {
                primaryUrl = urlB
                title = "Movie B"
            }
            composeRule.mainClock.advanceTimeBy(50L)
            composeRule.waitForIdle()
            assertTrue(pending.containsKey(urlB))
            composeRule
                .onNode(hasTestTag(TV_BACKDROP_IMAGE_TEST_TAG) and hasContentDescription("Movie A"))
                .assertIsDisplayed()
            composeRule
                .onNode(hasTestTag(TV_BACKDROP_IMAGE_TEST_TAG) and hasContentDescription("Movie B"))
                .assertDoesNotExist()

            applyState {
                primaryUrl = urlC
                title = "Movie C"
            }
            composeRule.mainClock.advanceTimeBy(50L)
            composeRule.waitForIdle()
            assertTrue(urlB in cancelledUrls)
            assertTrue(pending.containsKey(urlC))
            composeRule
                .onNode(hasTestTag(TV_BACKDROP_IMAGE_TEST_TAG) and hasContentDescription("Movie A"))
                .assertIsDisplayed()
            composeRule
                .onNode(hasTestTag(TV_BACKDROP_IMAGE_TEST_TAG) and hasContentDescription("Movie B"))
                .assertDoesNotExist()

            applyState { pending.getValue(urlC).complete(painterC) }
            composeRule.mainClock.advanceTimeBy(100L)
            composeRule.waitForIdle()
            composeRule
                .onNode(hasTestTag(TV_BACKDROP_IMAGE_TEST_TAG) and hasContentDescription("Movie A"))
                .assertIsDisplayed()
            composeRule
                .onNode(hasTestTag(TV_BACKDROP_IMAGE_TEST_TAG) and hasContentDescription("Movie C"))
                .assertIsDisplayed()
            composeRule
                .onNode(hasTestTag(TV_BACKDROP_IMAGE_TEST_TAG) and hasContentDescription("Movie B"))
                .assertDoesNotExist()

            composeRule.mainClock.advanceTimeBy(250L)
            composeRule.waitForIdle()
            composeRule
                .onNode(hasTestTag(TV_BACKDROP_IMAGE_TEST_TAG) and hasContentDescription("Movie C"))
                .assertIsDisplayed()
            composeRule
                .onNode(hasTestTag(TV_BACKDROP_IMAGE_TEST_TAG) and hasContentDescription("Movie A"))
                .assertDoesNotExist()

            instantPainters[urlA] = painterA
            applyState {
                primaryUrl = urlA
                title = "Movie A"
            }
            composeRule.mainClock.advanceTimeBy(100L)
            composeRule.waitForIdle()
            composeRule
                .onNode(hasTestTag(TV_BACKDROP_IMAGE_TEST_TAG) and hasContentDescription("Movie C"))
                .assertIsDisplayed()
            composeRule
                .onNode(hasTestTag(TV_BACKDROP_IMAGE_TEST_TAG) and hasContentDescription("Movie A"))
                .assertIsDisplayed()

            composeRule.mainClock.advanceTimeBy(250L)
            composeRule.waitForIdle()
            composeRule
                .onNode(hasTestTag(TV_BACKDROP_IMAGE_TEST_TAG) and hasContentDescription("Movie A"))
                .assertIsDisplayed()
            composeRule
                .onNode(hasTestTag(TV_BACKDROP_IMAGE_TEST_TAG) and hasContentDescription("Movie C"))
                .assertDoesNotExist()

            val loadsBeforeSameUrl = loadCounts.getValue(urlA)
            applyState {
                fallbackUrl = urlFallback
                title = "Movie A Episode 2"
            }
            composeRule.mainClock.advanceTimeBy(300L)
            composeRule.waitForIdle()
            assertEquals(loadsBeforeSameUrl, loadCounts.getValue(urlA))
            composeRule
                .onNode(hasTestTag(TV_BACKDROP_IMAGE_TEST_TAG) and hasContentDescription("Movie A"))
                .assertIsDisplayed()

            instantPainters[urlBroken] = null
            instantPainters[urlFallback] = painterFallback
            applyState {
                primaryUrl = urlBroken
                fallbackUrl = urlFallback
                title = "Fallback Movie"
            }
            composeRule.mainClock.advanceTimeBy(300L)
            composeRule.waitForIdle()
            assertEquals(1, loadCounts[urlBroken])
            assertEquals(1, loadCounts[urlFallback])
            composeRule
                .onNode(hasTestTag(TV_BACKDROP_IMAGE_TEST_TAG) and hasContentDescription("Fallback Movie"))
                .assertIsDisplayed()

            applyState {
                primaryUrl = null
                fallbackUrl = null
                title = ""
            }
            composeRule.mainClock.advanceTimeBy(100L)
            composeRule.waitForIdle()
            composeRule.onNodeWithTag(TV_BACKDROP_SCRIM_TEST_TAG).assertIsDisplayed()

            composeRule.mainClock.advanceTimeBy(250L)
            composeRule.waitForIdle()
            composeRule.onAllNodes(hasTestTag(TV_BACKDROP_IMAGE_TEST_TAG)).assertCountEquals(0)
            composeRule.onNodeWithTag(TV_BACKDROP_SCRIM_TEST_TAG).assertDoesNotExist()
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
    }

    @Test
    fun tvBackdropScrimRealCoilBridgeSupportsSuccessFallbackAndMemoryCacheRevisit() {
        val urlDirect = "https://example.test/coil-direct.webp"
        val urlA = "https://example.test/coil-a.webp"
        val urlB = "https://example.test/coil-b.webp"
        val urlBroken = "https://example.test/coil-broken.webp"
        val harness = createRecordingImageLoader(brokenUrls = setOf(urlBroken))

        try {
            runBlocking {
                val directPainter =
                    loadBackdropPainter(
                        context = composeRule.activity,
                        url = urlDirect,
                        widthPx = 1280,
                        heightPx = 720,
                        imageLoader = harness.imageLoader,
                    )
                assertNotNull(directPainter)
                val firstDirect = harness.recorded.last { it.url == urlDirect }
                assertEquals(Size(1280, 720), firstDirect.resolvedSize)
                assertEquals(Scale.FILL, firstDirect.request.scale)
                assertEquals(Precision.INEXACT, firstDirect.request.precision)
                assertTrue(firstDirect.request.allowHardware)
                assertEquals(0, firstDirect.request.crossfadeMillis)
                assertEquals(DataSource.NETWORK, firstDirect.dataSource)

                val brokenPainter =
                    loadBackdropPainter(
                        context = composeRule.activity,
                        url = urlBroken,
                        widthPx = 1280,
                        heightPx = 720,
                        imageLoader = harness.imageLoader,
                    )
                assertNull(brokenPainter)

                val cachedPainter =
                    loadBackdropPainter(
                        context = composeRule.activity,
                        url = urlDirect,
                        widthPx = 1280,
                        heightPx = 720,
                        imageLoader = harness.imageLoader,
                    )
                assertNotNull(cachedPainter)
                assertEquals(1, harness.fetchCounts[urlDirect])
                assertEquals(DataSource.MEMORY_CACHE, harness.recorded.last { it.url == urlDirect }.dataSource)
            }

            var primaryUrl by mutableStateOf<String?>(urlA)
            var fallbackUrl by mutableStateOf<String?>(null)
            var title by mutableStateOf("Coil A")

            composeRule.mainClock.autoAdvance = false
            try {
                composeRule.setContent {
                    ButterfinTheme {
                        TvBackdropScrim(
                            backdropUrl = primaryUrl,
                            fallbackUrl = fallbackUrl,
                            contentDescription = title,
                            crossfadeMs = 220,
                            imageLoader = harness.imageLoader,
                            modifier = Modifier.size(width = 640.dp, height = 360.dp),
                        )
                    }
                }

                composeRule.mainClock.advanceTimeBy(300L)
                composeRule.waitForIdle()
                composeRule
                    .onNode(hasTestTag(TV_BACKDROP_IMAGE_TEST_TAG) and hasContentDescription("Coil A"))
                    .assertIsDisplayed()
                assertEquals(1, harness.fetchCounts[urlA])
                assertEquals(DataSource.NETWORK, harness.recorded.last { it.url == urlA }.dataSource)

                applyState {
                    primaryUrl = urlBroken
                    fallbackUrl = urlB
                    title = "Coil Fallback B"
                }
                composeRule.mainClock.advanceTimeBy(300L)
                composeRule.waitForIdle()
                composeRule
                    .onNode(hasTestTag(TV_BACKDROP_IMAGE_TEST_TAG) and hasContentDescription("Coil Fallback B"))
                    .assertIsDisplayed()
                assertEquals(1, harness.fetchCounts[urlB])

                applyState {
                    primaryUrl = urlA
                    fallbackUrl = null
                    title = "Coil A"
                }
                composeRule.mainClock.advanceTimeBy(100L)
                composeRule.waitForIdle()
                composeRule
                    .onNode(hasTestTag(TV_BACKDROP_IMAGE_TEST_TAG) and hasContentDescription("Coil Fallback B"))
                    .assertIsDisplayed()
                composeRule
                    .onNode(hasTestTag(TV_BACKDROP_IMAGE_TEST_TAG) and hasContentDescription("Coil A"))
                    .assertIsDisplayed()

                composeRule.mainClock.advanceTimeBy(250L)
                composeRule.waitForIdle()
                composeRule
                    .onNode(hasTestTag(TV_BACKDROP_IMAGE_TEST_TAG) and hasContentDescription("Coil A"))
                    .assertIsDisplayed()
                composeRule
                    .onNode(hasTestTag(TV_BACKDROP_IMAGE_TEST_TAG) and hasContentDescription("Coil Fallback B"))
                    .assertDoesNotExist()
                assertEquals(1, harness.fetchCounts[urlA])
                assertEquals(DataSource.MEMORY_CACHE, harness.recorded.last { it.url == urlA }.dataSource)
            } finally {
                composeRule.mainClock.autoAdvance = true
            }
        } finally {
            harness.imageLoader.shutdown()
        }
    }

    @Test
    fun tvBackdropScrimWithZeroCrossfadeSnapsImmediatelyAndSupportsFallback() {
        val urlA = "https://example.test/snap-a.webp"
        val urlBroken = "https://example.test/snap-broken.webp"
        val urlFallback = "https://example.test/snap-fallback.webp"
        val requestedUrls = mutableListOf<String>()
        var primaryUrl by mutableStateOf<String?>(urlA)
        var fallbackUrl by mutableStateOf<String?>(null)
        var title by mutableStateOf("Static A")

        composeRule.mainClock.autoAdvance = false
        try {
            composeRule.setContent {
                ButterfinTheme {
                    TvBackdropScrim(
                        backdropUrl = primaryUrl,
                        fallbackUrl = fallbackUrl,
                        contentDescription = title,
                        crossfadeMs = 0,
                        loadBackdrop = { url, _, _ ->
                            requestedUrls.add(url)
                            if (url == urlBroken) null else ColorPainter(Color.Gray)
                        },
                        modifier = Modifier.size(width = 320.dp, height = 180.dp),
                    )
                }
            }

            composeRule.mainClock.advanceTimeBy(50L)
            composeRule.waitForIdle()
            composeRule
                .onNode(hasTestTag(TV_BACKDROP_IMAGE_TEST_TAG) and hasContentDescription("Static A"))
                .assertIsDisplayed()

            applyState {
                primaryUrl = urlBroken
                fallbackUrl = urlFallback
                title = "Static Fallback"
            }
            composeRule.mainClock.advanceTimeBy(50L)
            composeRule.waitForIdle()
            assertEquals(listOf(urlA, urlBroken, urlFallback), requestedUrls)
            composeRule
                .onNode(hasTestTag(TV_BACKDROP_IMAGE_TEST_TAG) and hasContentDescription("Static Fallback"))
                .assertIsDisplayed()
            composeRule
                .onNode(hasTestTag(TV_BACKDROP_IMAGE_TEST_TAG) and hasContentDescription("Static A"))
                .assertDoesNotExist()
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
    }

    @Test
    fun tvHomeScreenDebouncesRapidFocusChangesAndFallsBackToCardImageUrl() {
        val urlA = "https://example.test/home-a-bd.webp"
        val imgA = "https://example.test/home-a-img.webp"
        val urlBroken = "https://example.test/home-b-bd-broken.webp"
        val imgB = "https://example.test/home-b-img.webp"
        val urlC = "https://example.test/home-c-bd.webp"
        val imgC = "https://example.test/home-c-img.webp"
        val requestedUrls = mutableListOf<String>()

        val homeState =
            HomeState(
                rails =
                    listOf(
                        MediaRail(
                            id = "latest-movies",
                            kind = RailKind.Latest(libraryId = "lib-movies", libraryName = "Movies"),
                            items =
                                listOf(
                                    sampleCard("m-a", "Arrival", backdropUrl = urlA, imageUrl = imgA),
                                    sampleCard("m-b", "Blade Runner", backdropUrl = urlBroken, imageUrl = imgB),
                                    sampleCard("m-c", "Contact", backdropUrl = urlC, imageUrl = imgC),
                                ),
                        ),
                    ),
            )

        composeRule.mainClock.autoAdvance = false
        try {
            composeRule.setContent {
                ButterfinTheme {
                    val railFocus = remember { FocusRequester() }
                    val initialFocus = remember { FocusRequester() }
                    TvHomeScreen(
                        home = homeState,
                        dispatch = {},
                        railFocus = railFocus,
                        initialFocus = initialFocus,
                        loadBackdrop = { url, _, _ ->
                            requestedUrls.add(url)
                            if (url == urlBroken) null else ColorPainter(Color.DarkGray)
                        },
                    )
                }
            }

            composeRule.mainClock.advanceTimeBy(100L)
            composeRule.waitForIdle()
            assertEquals(listOf(urlA), requestedUrls)

            composeRule.mainClock.advanceTimeBy(250L)
            composeRule.waitForIdle()
            composeRule
                .onNode(hasTestTag(TV_BACKDROP_IMAGE_TEST_TAG) and hasContentDescription("Arrival"))
                .assertIsDisplayed()

            composeRule.onNode(hasContentDescription("Blade Runner") and isFocusable()).requestFocus()
            composeRule.mainClock.advanceTimeBy(50L)
            composeRule.waitForIdle()

            composeRule.onNode(hasContentDescription("Contact") and isFocusable()).requestFocus()
            composeRule.mainClock.advanceTimeBy(50L)
            composeRule.waitForIdle()

            assertFalse(urlBroken in requestedUrls)
            assertFalse(imgB in requestedUrls)
            composeRule
                .onNode(hasTestTag(TV_BACKDROP_IMAGE_TEST_TAG) and hasContentDescription("Arrival"))
                .assertIsDisplayed()

            composeRule.mainClock.advanceTimeBy(HOME_BACKDROP_DEBOUNCE_MS + 300L)
            composeRule.waitForIdle()
            assertTrue(urlC in requestedUrls)
            assertFalse(urlBroken in requestedUrls)
            composeRule
                .onNode(hasTestTag(TV_BACKDROP_IMAGE_TEST_TAG) and hasContentDescription("Contact"))
                .assertIsDisplayed()

            composeRule.onNode(hasContentDescription("Blade Runner") and isFocusable()).requestFocus()
            composeRule.mainClock.advanceTimeBy(HOME_BACKDROP_DEBOUNCE_MS + 300L)
            composeRule.waitForIdle()
            val brokenIndex = requestedUrls.indexOf(urlBroken)
            val fallbackIndex = requestedUrls.indexOf(imgB)
            assertTrue(brokenIndex >= 0)
            assertTrue(fallbackIndex > brokenIndex)
            composeRule
                .onNode(hasTestTag(TV_BACKDROP_IMAGE_TEST_TAG) and hasContentDescription("Blade Runner"))
                .assertIsDisplayed()
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
    }

    @Test
    fun tvIdleScreenPreloadsNextSlideWaitsForSlowDecodeHandlesBrokenSlideAndAlignsLogoRequest() {
        val displayMetrics = composeRule.activity.resources.displayMetrics
        val expectedWidthPx = displayMetrics.widthPixels.coerceAtLeast(1)
        val expectedHeightPx = displayMetrics.heightPixels.coerceAtLeast(1)
        val expectedBackdropSize = Size(expectedWidthPx, expectedHeightPx)
        val expectedLogoWidthPx = (320f * displayMetrics.density).roundToInt().coerceAtLeast(1)
        val expectedLogoHeightPx = (64f * displayMetrics.density).roundToInt().coerceAtLeast(1)
        val expectedLogoSize = Size(expectedLogoWidthPx, expectedLogoHeightPx)

        val backdropRequest =
            buildSizedBackdropRequest(
                context = composeRule.activity,
                url = "https://example.test/idle-direct.webp",
                widthPx = expectedWidthPx,
                heightPx = expectedHeightPx,
            )
        assertEquals("https://example.test/idle-direct.webp", backdropRequest.data)
        assertEquals(SizeResolver(expectedBackdropSize), backdropRequest.sizeResolver)
        assertEquals(SizeResolver(expectedBackdropSize), backdropRequest.defined.sizeResolver)
        assertEquals(Scale.FILL, backdropRequest.scale)
        assertEquals(Precision.INEXACT, backdropRequest.precision)
        assertTrue(backdropRequest.allowHardware)
        assertEquals(0, backdropRequest.crossfadeMillis)

        val logoRequest =
            buildSizedLogoRequest(
                context = composeRule.activity,
                url = "https://example.test/idle-logo.webp",
                maxWidthPx = expectedLogoWidthPx,
                maxHeightPx = expectedLogoHeightPx,
            )
        assertEquals("https://example.test/idle-logo.webp", logoRequest.data)
        assertEquals(SizeResolver(expectedLogoSize), logoRequest.sizeResolver)
        assertEquals(SizeResolver(expectedLogoSize), logoRequest.defined.sizeResolver)
        assertEquals(Scale.FIT, logoRequest.scale)
        assertEquals(Precision.INEXACT, logoRequest.precision)
        assertTrue(logoRequest.allowHardware)
        assertEquals(0, logoRequest.crossfadeMillis)

        val urlDune = "https://example.test/idle-dune.webp"
        val urlSlow = "https://example.test/idle-slow.webp"
        val urlSlowLogo = "https://example.test/idle-slow-logo.webp"
        val urlBroken = "https://example.test/idle-broken.webp"
        val slowGate = CompletableDeferred<Unit>()
        val slowStarted = CompletableDeferred<Unit>()
        val harness =
            createRecordingImageLoader(
                brokenUrls = setOf(urlBroken),
                gatedUrls = mapOf(urlSlow to (slowStarted to slowGate)),
            )

        val slides =
            listOf(
                IdleBackdropItem(
                    id = "idle-1",
                    title = "Dune",
                    year = 2021u,
                    backdropUrl = urlDune,
                    logoUrl = null,
                ),
                IdleBackdropItem(
                    id = "idle-2",
                    title = "Slow Slide",
                    year = 2024u,
                    backdropUrl = urlSlow,
                    logoUrl = urlSlowLogo,
                ),
                IdleBackdropItem(
                    id = "idle-3",
                    title = "Broken Slide",
                    year = 2025u,
                    backdropUrl = urlBroken,
                    logoUrl = null,
                ),
            )

        composeRule.mainClock.autoAdvance = false
        try {
            composeRule.setContent {
                ButterfinTheme {
                    TvIdleScreen(
                        homeRails = emptyList(),
                        loadIdleBackdrops = { slides },
                        slideDurationMs = 1_500L,
                        imageLoader = harness.imageLoader,
                    )
                }
            }

            composeRule.mainClock.advanceTimeBy(100L)
            composeRule.waitForIdle()

            assertTrue(slowStarted.isCompleted)
            assertEquals(1, harness.recorded.count { it.url == urlDune })
            val duneRecord = harness.recorded.firstOrNull { it.url == urlDune }
            assertNotNull(duneRecord)
            assertEquals(expectedBackdropSize, duneRecord!!.resolvedSize)
            assertEquals(Scale.FILL, duneRecord.request.scale)
            assertEquals(Precision.INEXACT, duneRecord.request.precision)
            composeRule
                .onNode(hasTestTag(IDLE_SLIDE_IMAGE_TEST_TAG) and hasContentDescription("Dune"))
                .assertIsDisplayed()

            val logoPrefetchRecord = harness.recorded.firstOrNull { it.url == urlSlowLogo }
            assertNotNull(logoPrefetchRecord)
            assertEquals(expectedLogoSize, logoPrefetchRecord!!.resolvedSize)
            assertEquals(Scale.FIT, logoPrefetchRecord.request.scale)
            assertEquals(Precision.INEXACT, logoPrefetchRecord.request.precision)
            assertEquals(DataSource.NETWORK, logoPrefetchRecord.dataSource)

            composeRule.mainClock.advanceTimeBy(1_600L)
            composeRule.waitForIdle()
            composeRule
                .onNode(hasTestTag(IDLE_SLIDE_IMAGE_TEST_TAG) and hasContentDescription("Dune"))
                .assertIsDisplayed()
            composeRule
                .onNode(hasTestTag(IDLE_SLIDE_IMAGE_TEST_TAG) and hasContentDescription("Slow Slide"))
                .assertDoesNotExist()
            assertEquals(1, harness.fetchCounts[urlSlow])

            applyState { slowGate.complete(Unit) }
            composeRule.mainClock.advanceTimeBy(1_200L)
            composeRule.waitForIdle()
            composeRule
                .onNode(hasTestTag(IDLE_SLIDE_IMAGE_TEST_TAG) and hasContentDescription("Slow Slide"))
                .assertIsDisplayed()
            composeRule
                .onNode(hasTestTag(IDLE_SLIDE_IMAGE_TEST_TAG) and hasContentDescription("Dune"))
                .assertDoesNotExist()
            assertEquals(1, harness.fetchCounts[urlSlow])

            val logoRecords = harness.recorded.filter { it.url == urlSlowLogo }
            assertTrue(logoRecords.size >= 2)
            val logoDisplayRecord = logoRecords.last()
            assertEquals(logoPrefetchRecord.resolvedSize, logoDisplayRecord.resolvedSize)
            assertEquals(logoPrefetchRecord.request.sizeResolver, logoDisplayRecord.request.sizeResolver)
            assertEquals(Scale.FIT, logoDisplayRecord.request.scale)
            assertEquals(DataSource.MEMORY_CACHE, logoDisplayRecord.dataSource)
            assertEquals(1, harness.fetchCounts[urlSlowLogo])

            composeRule.mainClock.advanceTimeBy(1_400L)
            composeRule.waitForIdle()
            composeRule.onNodeWithTag(IDLE_SLIDE_FALLBACK_TEST_TAG).assertIsDisplayed()
            composeRule.onNodeWithText("Broken Slide").assertIsDisplayed()
            composeRule.onNodeWithTag(IDLE_CLOCK_TEST_TAG).assertIsDisplayed()
            composeRule.onNodeWithTag(IDLE_DATE_TEST_TAG).assertIsDisplayed()
            assertEquals(1, harness.fetchCounts[urlBroken])

            composeRule.mainClock.advanceTimeBy(1_500L)
            composeRule.waitForIdle()
            composeRule
                .onNode(hasTestTag(IDLE_SLIDE_IMAGE_TEST_TAG) and hasContentDescription("Dune"))
                .assertIsDisplayed()
            assertEquals(1, harness.fetchCounts[urlDune])
            assertEquals(DataSource.MEMORY_CACHE, harness.recorded.last { it.url == urlDune }.dataSource)
        } finally {
            composeRule.mainClock.autoAdvance = true
            harness.imageLoader.shutdown()
        }
    }

    private fun applyState(update: () -> Unit) {
        composeRule.runOnIdle {
            update()
            Snapshot.sendApplyNotifications()
        }
    }

    private fun createRecordingImageLoader(
        brokenUrls: Set<String> = emptySet(),
        gatedUrls: Map<String, Pair<CompletableDeferred<Unit>, CompletableDeferred<Unit>>> = emptyMap(),
    ): RecordingImageLoaderHarness {
        val recorded = mutableListOf<RecordedImageRequest>()
        val fetchCounts = HashMap<String, Int>()
        val bitmap = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)

        val recordingInterceptor =
            object : Interceptor {
                override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
                    val result = chain.proceed()
                    recorded.add(
                        RecordedImageRequest(
                            url = chain.request.data.toString(),
                            request = chain.request,
                            resolvedSize = chain.size,
                            dataSource = (result as? SuccessResult)?.dataSource,
                        ),
                    )
                    return result
                }
            }

        val fakeFetcherFactory =
            object : Fetcher.Factory<Uri> {
                override fun create(
                    data: Uri,
                    options: Options,
                    imageLoader: ImageLoader,
                ): Fetcher =
                    object : Fetcher {
                        override suspend fun fetch(): FetchResult {
                            val url = data.toString()
                            fetchCounts[url] = (fetchCounts[url] ?: 0) + 1
                            gatedUrls[url]?.let { (started, gate) ->
                                started.complete(Unit)
                                gate.await()
                            }
                            if (url in brokenUrls) {
                                throw IOException("simulated decode error for $url")
                            }
                            return ImageFetchResult(
                                image = bitmap.asImage(),
                                isSampled = false,
                                dataSource = DataSource.NETWORK,
                            )
                        }
                    }
            }

        val imageLoader =
            ImageLoader
                .Builder(composeRule.activity)
                .coroutineContext(Dispatchers.Main.immediate)
                .memoryCache {
                    MemoryCache
                        .Builder()
                        .maxSizeBytes(4L * 1024L * 1024L)
                        .build()
                }.components {
                    add(recordingInterceptor)
                    add(fakeFetcherFactory, Uri::class)
                }.build()

        return RecordingImageLoaderHarness(
            imageLoader = imageLoader,
            recorded = recorded,
            fetchCounts = fetchCounts,
        )
    }

    private data class RecordedImageRequest(
        val url: String,
        val request: ImageRequest,
        val resolvedSize: Size,
        val dataSource: DataSource?,
    )

    private class RecordingImageLoaderHarness(
        val imageLoader: ImageLoader,
        val recorded: MutableList<RecordedImageRequest>,
        val fetchCounts: MutableMap<String, Int>,
    )

    private fun sampleCard(
        id: String,
        title: String,
        backdropUrl: String?,
        imageUrl: String?,
    ): MediaCard =
        MediaCard(
            id = id,
            title = title,
            subtitle = null,
            metadata = ItemMetadata(year = 2024u, runtimeMinutes = null, communityRating = null, officialRating = null),
            overview = null,
            badge = null,
            kind = MediaKind.MOVIE,
            aspect = CardAspect.POSTER,
            clickAction = CardClickAction.PLAY,
            seriesId = null,
            seriesName = null,
            imageUrl = imageUrl,
            backdropUrl = backdropUrl,
            progressFraction = null,
            canResume = false,
            isPlayed = false,
            isFavorite = false,
        )
}
