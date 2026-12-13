package dev.butterfin.app.ui.mobile

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.butterfin.app.R
import dev.butterfin.app.state.AppEvent
import dev.butterfin.app.state.HomeState
import dev.butterfin.app.state.NavDestination
import dev.butterfin.app.ui.shared.ButterfinIcons
import dev.butterfin.app.ui.shared.ButterfinTheme
import dev.butterfin.app.ui.shared.ItemMetadataLine
import dev.butterfin.app.ui.shared.MediaArtwork
import dev.butterfin.app.ui.shared.itemSubtitleText
import dev.butterfin.app.ui.shared.railTitle
import uniffi.butterfin_core.DownloadStatus
import uniffi.butterfin_core.LibrarySummary
import uniffi.butterfin_core.MediaCard
import uniffi.butterfin_core.MediaKind
import uniffi.butterfin_core.MediaRail
import uniffi.butterfin_core.RailKind

internal const val MOBILE_HOME_PULL_REFRESH_TEST_TAG = "mobile-home-pull-refresh"
internal const val MOBILE_HOME_PULL_REFRESH_INDICATOR_TEST_TAG = "mobile-home-pull-refresh-indicator"
internal const val MOBILE_HOME_LIST_TEST_TAG = "mobile-home-list"
internal const val MOBILE_HOME_HERO_TEST_TAG = "mobile-home-hero"
internal const val MOBILE_HOME_HERO_PAGER_TEST_TAG = "mobile-home-hero-pager"
internal const val MOBILE_HOME_HERO_INDICATOR_TEST_TAG = "mobile-home-hero-indicator"
internal const val MOBILE_HOME_RAIL_HEADER_TAG_PREFIX = "mobile-home-rail-header-"
internal const val MOBILE_HOME_RAIL_CHEVRON_TAG_PREFIX = "mobile-home-rail-chevron-"
internal const val MOBILE_HOME_CARD_TAG_PREFIX = "mobile-home-card-"
internal const val MOBILE_HOME_EMPTY_TEST_TAG = "mobile-home-empty"
internal const val MOBILE_HOME_OFFLINE_BANNER_TEST_TAG = "mobile-home-offline-banner"
internal const val MOBILE_HOME_DOWNLOADS_MANAGE_TEST_TAG = "mobile-home-downloads-manage"
internal const val MOBILE_HOME_HERO_DOWNLOADED_BADGE_TEST_TAG = "mobile-home-hero-downloaded-badge"
private val OFFLINE_BANNER_SHAPE = RoundedCornerShape(12.dp)

private const val MOBILE_HOME_HERO_KEY = "home-hero"
private const val MOBILE_HOME_HERO_MAX_ITEMS = 5
private const val HERO_PORTRAIT_HEIGHT_FRACTION = 0.50f
private const val HERO_LANDSCAPE_HEIGHT_FRACTION = 0.65f
private val HERO_PORTRAIT_MIN_HEIGHT = 380.dp
private val HERO_PORTRAIT_MAX_HEIGHT = 480.dp
private val HERO_LANDSCAPE_MIN_HEIGHT = 220.dp
private val HERO_LANDSCAPE_MAX_HEIGHT = 270.dp
private val HERO_LANDSCAPE_CONTENT_MIN_CLEARANCE = 132.dp
private val HERO_ACTION_PILL_SHAPE = RoundedCornerShape(999.dp)
private val HERO_PRIMARY_BUTTON_PADDING = PaddingValues(horizontal = 18.dp, vertical = 10.dp)
private val HERO_SECONDARY_BUTTON_PADDING = PaddingValues(horizontal = 16.dp, vertical = 10.dp)
private val HERO_INDICATOR_ACTIVE_WIDTH = 18.dp
private val HERO_INDICATOR_INACTIVE_WIDTH = 6.dp
private val HERO_INDICATOR_HEIGHT = 6.dp

@Immutable
internal data class MobileHomeHeroMetrics(
    val height: Dp,
    val isCompactLandscape: Boolean,
)

private data class HeroPrimaryAction(
    val label: String,
    val icon: ImageVector,
    val enabled: Boolean,
    val event: AppEvent,
)

@Immutable
private data class HeroDownloadStatus(
    val isItemDownloaded: Boolean = false,
    val offlineResumePositionMs: ULong = 0uL,
    val downloadedSeriesCount: Int = 0,
)

internal fun computeMobileHomeHeroMetrics(
    viewportWidth: Dp,
    viewportHeight: Dp,
    topBarInset: Dp = 0.dp,
): MobileHomeHeroMetrics {
    val isLandscape = viewportWidth > viewportHeight
    val height =
        if (isLandscape) {
            val minHeight = maxOf(HERO_LANDSCAPE_MIN_HEIGHT, topBarInset + HERO_LANDSCAPE_CONTENT_MIN_CLEARANCE)
            val maxHeight = maxOf(HERO_LANDSCAPE_MAX_HEIGHT, minHeight)
            (viewportHeight * HERO_LANDSCAPE_HEIGHT_FRACTION)
                .coerceIn(minHeight, maxHeight)
        } else {
            (viewportHeight * HERO_PORTRAIT_HEIGHT_FRACTION)
                .coerceIn(HERO_PORTRAIT_MIN_HEIGHT, HERO_PORTRAIT_MAX_HEIGHT)
        }
    return MobileHomeHeroMetrics(
        height = height,
        isCompactLandscape = isLandscape,
    )
}

internal fun buildMobileHomeHeroItems(
    rails: List<MediaRail>,
    maxItems: Int = MOBILE_HOME_HERO_MAX_ITEMS,
    isOffline: Boolean = false,
): List<MediaCard> {
    if (rails.isEmpty() || maxItems <= 0) return emptyList()
    val latestRails = mutableListOf<List<MediaCard>>()
    val favoritesRails = mutableListOf<List<MediaCard>>()
    val continueWatchingRails = mutableListOf<List<MediaCard>>()
    val downloadsRails = mutableListOf<List<MediaCard>>()
    for (rail in rails) {
        if (rail.items.isEmpty()) continue
        when (rail.kind) {
            is RailKind.Latest -> latestRails.add(rail.items)
            RailKind.Favorites -> favoritesRails.add(rail.items)
            RailKind.ContinueWatching -> continueWatchingRails.add(rail.items)
            RailKind.Downloads -> downloadsRails.add(rail.items)
            RailKind.Collections -> Unit
        }
    }
    val sourceRails =
        when {
            latestRails.isNotEmpty() -> latestRails
            favoritesRails.isNotEmpty() -> favoritesRails
            continueWatchingRails.isNotEmpty() -> continueWatchingRails
            isOffline && downloadsRails.isNotEmpty() -> downloadsRails
            else -> return emptyList()
        }
    return selectInterleavedHeroCards(sourceRails, maxItems)
}

private fun selectInterleavedHeroCards(
    rails: List<List<MediaCard>>,
    maxItems: Int,
): List<MediaCard> {
    val result = ArrayList<MediaCard>(maxItems)
    val seenIds = HashSet<String>(maxItems * 2)

    fun collectRoundRobin(predicate: (MediaCard) -> Boolean) {
        if (result.size >= maxItems) return
        val cursors = IntArray(rails.size)
        while (result.size < maxItems) {
            var addedAny = false
            for (railIndex in rails.indices) {
                if (result.size >= maxItems) break
                val items = rails[railIndex]
                var cursor = cursors[railIndex]
                while (cursor < items.size) {
                    val candidate = items[cursor]
                    cursor++
                    if (predicate(candidate) && seenIds.add(candidate.id)) {
                        result.add(candidate)
                        addedAny = true
                        break
                    }
                }
                cursors[railIndex] = cursor
            }
            if (!addedAny) break
        }
    }

    collectRoundRobin { !it.backdropUrl.isNullOrBlank() || !it.imageUrl.isNullOrBlank() }
    collectRoundRobin { it.backdropUrl.isNullOrBlank() && it.imageUrl.isNullOrBlank() }
    return result
}

internal fun resolveRailHeaderDestination(
    kind: RailKind,
    libraries: List<LibrarySummary>,
): NavDestination? =
    when (kind) {
        is RailKind.Latest -> {
            val trimmedId = kind.libraryId.trim()
            val matchedLibrary =
                if (trimmedId.isNotEmpty()) {
                    libraries.firstOrNull { it.id.trim() == trimmedId }
                } else {
                    libraries.firstOrNull { it.name.equals(kind.libraryName, ignoreCase = true) }
                }
            val resolvedLibraryId = trimmedId.ifEmpty { matchedLibrary?.id?.trim().orEmpty() }
            if (resolvedLibraryId.isNotEmpty()) {
                val resolvedName = matchedLibrary?.name?.takeIf { it.isNotBlank() } ?: kind.libraryName
                NavDestination.Library(resolvedLibraryId, resolvedName)
            } else {
                null
            }
        }

        RailKind.Favorites -> {
            NavDestination.Favorites
        }

        RailKind.ContinueWatching,
        RailKind.Downloads,
        RailKind.Collections,
        -> {
            null
        }
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MobileHomeScreen(
    home: HomeState,
    dispatch: (AppEvent) -> Unit,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
    topBarInset: Dp = 0.dp,
    isOpeningPlayback: Boolean = false,
    heroItems: List<MediaCard> =
        remember(home.rails, home.isOffline) {
            buildMobileHomeHeroItems(home.rails, isOffline = home.isOffline)
        },
) {
    val colors = ButterfinTheme.colors
    val pullState = rememberPullToRefreshState()
    val hasHero = heroItems.isNotEmpty()
    val onNavigateHeader =
        remember(dispatch) {
            { destination: NavDestination -> dispatch(AppEvent.SelectNav(destination)) }
        }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val heroMetrics =
            remember(maxWidth, maxHeight, topBarInset) {
                computeMobileHomeHeroMetrics(maxWidth, maxHeight, topBarInset)
            }
        PullToRefreshBox(
            isRefreshing = home.isRefreshing,
            onRefresh = { dispatch(AppEvent.RefreshHome) },
            state = pullState,
            modifier =
                Modifier
                    .fillMaxSize()
                    .testTag(MOBILE_HOME_PULL_REFRESH_TEST_TAG),
            indicator = {
                PullToRefreshDefaults.Indicator(
                    state = pullState,
                    isRefreshing = home.isRefreshing,
                    modifier =
                        Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = topBarInset)
                            .testTag(MOBILE_HOME_PULL_REFRESH_INDICATOR_TEST_TAG),
                    containerColor = colors.railSurface,
                    color = colors.accent,
                )
            },
        ) {
            LazyColumn(
                state = listState,
                modifier =
                    Modifier
                        .fillMaxSize()
                        .testTag(MOBILE_HOME_LIST_TEST_TAG),
                contentPadding =
                    PaddingValues(
                        top = if (hasHero) 0.dp else topBarInset + 16.dp,
                        bottom = 24.dp,
                    ),
                verticalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                if (hasHero) {
                    item(key = MOBILE_HOME_HERO_KEY, contentType = "home-hero") {
                        MobileHomeHeroCarousel(
                            items = heroItems,
                            metrics = heroMetrics,
                            topBarInset = topBarInset,
                            isOpeningPlayback = isOpeningPlayback,
                            dispatch = dispatch,
                        )
                    }
                }

                if (home.isOffline) {
                    item(key = "home-offline", contentType = "home-offline") {
                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp)
                                    .clip(OFFLINE_BANNER_SHAPE)
                                    .background(colors.railSurface)
                                    .border(1.dp, colors.subtleBorder.copy(alpha = 0.65f), OFFLINE_BANNER_SHAPE)
                                    .padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp)
                                    .testTag(MOBILE_HOME_OFFLINE_BANNER_TEST_TAG),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(
                                    imageVector = ButterfinIcons.Download,
                                    contentDescription = null,
                                    tint = colors.accent,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = stringResource(R.string.home_offline_mode_pill),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            TextButton(onClick = { dispatch(AppEvent.RefreshHome) }) {
                                Text(stringResource(R.string.action_retry))
                            }
                        }
                    }
                }

                if (home.error != null) {
                    item(key = "home-error", contentType = "home-error") {
                        Text(
                            text = home.error,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(horizontal = 16.dp),
                        )
                    }
                }

                if (home.rails.isEmpty() && !home.isRefreshing) {
                    item(key = "home-empty", contentType = "home-empty") {
                        Text(
                            text =
                                stringResource(
                                    when {
                                        home.isOffline -> R.string.downloads_empty
                                        home.libraries.isEmpty() -> R.string.home_no_libraries
                                        else -> R.string.home_all_rows_hidden
                                    },
                                ),
                            style = MaterialTheme.typography.bodyLarge,
                            color = colors.mutedText,
                            modifier =
                                Modifier
                                    .padding(horizontal = 16.dp)
                                    .testTag(MOBILE_HOME_EMPTY_TEST_TAG),
                        )
                    }
                }

                items(
                    items = home.rails,
                    key = { it.id },
                    contentType = { rail ->
                        when (rail.kind) {
                            RailKind.ContinueWatching -> "continue-watching-rail"
                            RailKind.Downloads -> "downloads-rail"
                            RailKind.Favorites -> "favorites-rail"
                            RailKind.Collections -> "collections-rail"
                            is RailKind.Latest -> "latest-rail"
                        }
                    },
                ) { rail ->
                    MobileHomeRail(
                        rail = rail,
                        libraries = home.libraries,
                        onNavigateHeader = onNavigateHeader,
                        dispatch = dispatch,
                    )
                }
            }
        }
    }
}

@Composable
private fun MobileHomeHeroCarousel(
    items: List<MediaCard>,
    metrics: MobileHomeHeroMetrics,
    topBarInset: Dp,
    isOpeningPlayback: Boolean,
    dispatch: (AppEvent) -> Unit,
) {
    val pagerState =
        rememberPagerState(
            initialPage = 0,
            pageCount = { items.size },
        )
    val showIndicator = items.size > 1

    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(metrics.height)
                .testTag(MOBILE_HOME_HERO_TEST_TAG),
    ) {
        HorizontalPager(
            state = pagerState,
            beyondViewportPageCount = 0,
            key = { page -> items.getOrNull(page)?.id ?: page },
            modifier =
                Modifier
                    .fillMaxSize()
                    .testTag(MOBILE_HOME_HERO_PAGER_TEST_TAG),
        ) { page ->
            val card = items.getOrNull(page) ?: return@HorizontalPager
            MobileHomeHeroPage(
                card = card,
                isCompactLandscape = metrics.isCompactLandscape,
                topBarInset = topBarInset,
                showIndicator = showIndicator,
                isOpeningPlayback = isOpeningPlayback,
                dispatch = dispatch,
            )
        }

        if (showIndicator) {
            MobileHomeHeroPageIndicator(
                pagerState = pagerState,
                pageCount = items.size,
                modifier =
                    Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 8.dp),
            )
        }
    }
}

@Composable
private fun MobileHomeHeroPage(
    card: MediaCard,
    isCompactLandscape: Boolean,
    topBarInset: Dp,
    showIndicator: Boolean,
    isOpeningPlayback: Boolean,
    dispatch: (AppEvent) -> Unit,
) {
    val colors = ButterfinTheme.colors
    val heroDownload by rememberDownloadsSlice(card.id, card.seriesId, card.kind) { state ->
        if (card.kind == MediaKind.SERIES) {
            val count = state.bySeriesId[card.seriesId ?: card.id]?.completedCount ?: 0
            HeroDownloadStatus(downloadedSeriesCount = count)
        } else {
            val completed = state.byItemId[card.id]?.takeIf { it.status == DownloadStatus.COMPLETED }
            HeroDownloadStatus(
                isItemDownloaded = completed != null,
                offlineResumePositionMs = completed?.resumePositionMs ?: 0uL,
            )
        }
    }
    val isItemDownloaded = heroDownload.isItemDownloaded
    val downloadedSeriesCount = heroDownload.downloadedSeriesCount
    val canResumeHero = card.canResume || heroDownload.offlineResumePositionMs > 0uL
    val primaryAction = resolveHeroPrimaryAction(card, isOpeningPlayback, isItemDownloaded, canResumeHero)
    val secondaryBorder =
        remember(colors.subtleBorder) {
            BorderStroke(1.dp, colors.subtleBorder)
        }
    val openHeroEvent =
        when (card.kind) {
            MediaKind.COLLECTION -> AppEvent.CardClick(card)

            MediaKind.MOVIE,
            MediaKind.SERIES,
            MediaKind.SEASON,
            MediaKind.EPISODE,
            MediaKind.OTHER,
            -> AppEvent.OpenDetail(card.id, card.title)
        }
    val openHeroLabel =
        when (card.kind) {
            MediaKind.COLLECTION -> stringResource(R.string.action_open_collection)

            MediaKind.MOVIE,
            MediaKind.SERIES,
            MediaKind.SEASON,
            MediaKind.EPISODE,
            MediaKind.OTHER,
            -> stringResource(R.string.home_hero_open_details, card.title)
        }
    val fallbackSubtitle = itemSubtitleText(card.subtitle)

    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .combinedClickable(
                    onClickLabel = openHeroLabel,
                    onClick = { dispatch(openHeroEvent) },
                    onLongClick = { dispatch(AppEvent.CardLongPress(card)) },
                ),
    ) {
        MediaArtwork(
            url = card.backdropUrl ?: card.imageUrl,
            contentDescription = "",
            mediaKind = card.kind,
            placeholderTitle = null,
            showPlaceholder = true,
            crossfadeMs = 0,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        Spacer(
            modifier =
                Modifier
                    .fillMaxSize()
                    .drawWithCache {
                        val bottomScrim =
                            Brush.verticalGradient(
                                0.0f to Color.Transparent,
                                0.26f to Color.Transparent,
                                0.48f to colors.background.copy(alpha = 0.26f),
                                0.66f to colors.background.copy(alpha = 0.66f),
                                0.82f to colors.background.copy(alpha = 0.92f),
                                0.93f to colors.background,
                                1.0f to colors.background,
                            )
                        onDrawBehind {
                            drawRect(brush = bottomScrim)
                        }
                    },
        )
        Column(
            modifier =
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(
                        start = 16.dp,
                        end = 16.dp,
                        top = topBarInset + if (isCompactLandscape) 4.dp else 8.dp,
                        bottom =
                            if (isCompactLandscape) {
                                if (showIndicator) 22.dp else 12.dp
                            } else {
                                if (showIndicator) 26.dp else 16.dp
                            },
                    ),
            verticalArrangement = Arrangement.spacedBy(if (isCompactLandscape) 4.dp else 8.dp),
        ) {
            if (isItemDownloaded || downloadedSeriesCount > 0) {
                Row(
                    modifier =
                        Modifier
                            .clip(HERO_ACTION_PILL_SHAPE)
                            .background(colors.accent.copy(alpha = 0.2f))
                            .border(1.dp, colors.accent.copy(alpha = 0.55f), HERO_ACTION_PILL_SHAPE)
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                            .testTag(MOBILE_HOME_HERO_DOWNLOADED_BADGE_TEST_TAG),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(
                        imageVector = ButterfinIcons.Download,
                        contentDescription = null,
                        tint = colors.accent,
                        modifier = Modifier.size(13.dp),
                    )
                    Text(
                        text =
                            if (downloadedSeriesCount > 0) {
                                pluralStringResource(
                                    R.plurals.download_batch_episode_count,
                                    downloadedSeriesCount,
                                    downloadedSeriesCount,
                                )
                            } else {
                                stringResource(R.string.download_status_downloaded)
                            },
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.accent,
                        maxLines = 1,
                    )
                }
            }
            Text(
                text = card.title,
                style =
                    if (isCompactLandscape) {
                        MaterialTheme.typography.titleLarge
                    } else {
                        MaterialTheme.typography.headlineSmall
                    },
                fontWeight = FontWeight.Bold,
                color = Color.White,
                maxLines = if (isCompactLandscape) 1 else 2,
                overflow = TextOverflow.Ellipsis,
            )
            ItemMetadataLine(
                metadata = card.metadata,
                style = MaterialTheme.typography.labelLarge,
                color = colors.accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fallbackText = fallbackSubtitle,
            )
            val overview = card.overview
            if (!isCompactLandscape && !overview.isNullOrBlank()) {
                Text(
                    text = overview,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.84f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            val actionButtons: @Composable () -> Unit = {
                Button(
                    onClick = { dispatch(primaryAction.event) },
                    enabled = primaryAction.enabled,
                    shape = HERO_ACTION_PILL_SHAPE,
                    colors =
                        ButtonDefaults.buttonColors(
                            containerColor = colors.accent,
                            contentColor = colors.onAccent,
                        ),
                    contentPadding = HERO_PRIMARY_BUTTON_PADDING,
                ) {
                    Icon(
                        imageVector = primaryAction.icon,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = primaryAction.label,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Button(
                    onClick = { dispatch(AppEvent.OpenDetail(card.id, card.title)) },
                    shape = HERO_ACTION_PILL_SHAPE,
                    colors =
                        ButtonDefaults.buttonColors(
                            containerColor = colors.railSurface.copy(alpha = 0.84f),
                            contentColor = Color.White,
                        ),
                    border = secondaryBorder,
                    contentPadding = HERO_SECONDARY_BUTTON_PADDING,
                ) {
                    Icon(
                        imageVector = ButterfinIcons.Info,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.action_details),
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (isCompactLandscape) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    actionButtons()
                }
            } else {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    actionButtons()
                }
            }
        }
    }
}

@Composable
private fun resolveHeroPrimaryAction(
    card: MediaCard,
    isOpeningPlayback: Boolean,
    isDownloaded: Boolean = false,
    canResume: Boolean = card.canResume,
): HeroPrimaryAction =
    when (card.kind) {
        MediaKind.MOVIE,
        MediaKind.EPISODE,
        MediaKind.OTHER,
        -> {
            HeroPrimaryAction(
                label =
                    stringResource(
                        when {
                            isDownloaded && canResume -> R.string.action_resume_downloaded
                            isDownloaded -> R.string.action_play_downloaded
                            canResume -> R.string.action_resume_plain
                            else -> R.string.action_play
                        },
                    ),
                icon = ButterfinIcons.Play,
                enabled = !isOpeningPlayback,
                event = AppEvent.PlayItem(card.id, resume = canResume),
            )
        }

        MediaKind.SERIES,
        MediaKind.SEASON,
        -> {
            HeroPrimaryAction(
                label = stringResource(R.string.action_episodes),
                icon = ButterfinIcons.TvShows,
                enabled = true,
                event = AppEvent.OpenSeries(card.seriesId ?: card.id, card.title),
            )
        }

        MediaKind.COLLECTION -> {
            HeroPrimaryAction(
                label = stringResource(R.string.action_open),
                icon = ButterfinIcons.Collections,
                enabled = true,
                event = AppEvent.CardClick(card),
            )
        }
    }

@Composable
private fun MobileHomeHeroPageIndicator(
    pagerState: PagerState,
    pageCount: Int,
    modifier: Modifier = Modifier,
) {
    val colors = ButterfinTheme.colors
    val activePage = pagerState.currentPage.coerceIn(0, (pageCount - 1).coerceAtLeast(0))
    val indicatorDescription = stringResource(R.string.home_hero_page_indicator, activePage + 1, pageCount)

    Row(
        modifier =
            modifier
                .testTag(MOBILE_HOME_HERO_INDICATOR_TEST_TAG)
                .semantics { contentDescription = indicatorDescription },
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (index in 0 until pageCount) {
            val isActive = index == activePage
            Box(
                modifier =
                    Modifier
                        .width(if (isActive) HERO_INDICATOR_ACTIVE_WIDTH else HERO_INDICATOR_INACTIVE_WIDTH)
                        .height(HERO_INDICATOR_HEIGHT)
                        .clip(CircleShape)
                        .background(
                            if (isActive) colors.accent else Color.White.copy(alpha = 0.36f),
                        ),
            )
        }
    }
}

@Composable
private fun MobileHomeRail(
    rail: MediaRail,
    libraries: List<LibrarySummary>,
    onNavigateHeader: (NavDestination) -> Unit,
    dispatch: (AppEvent) -> Unit,
) {
    val captionMode =
        when (rail.kind) {
            RailKind.ContinueWatching -> MobileCardCaptionMode.Overlay

            RailKind.Downloads,
            RailKind.Favorites,
            RailKind.Collections,
            is RailKind.Latest,
            -> MobileCardCaptionMode.Standard
        }
    val headerDestination =
        remember(rail.kind, libraries) {
            resolveRailHeaderDestination(rail.kind, libraries)
        }

    val isDownloadsRail = rail.kind == RailKind.Downloads
    Column(verticalArrangement = Arrangement.spacedBy(if (headerDestination != null || isDownloadsRail) 4.dp else 10.dp)) {
        MobileHomeRailHeader(
            railId = rail.id,
            title = railTitle(rail.kind),
            destination = headerDestination,
            onNavigate = onNavigateHeader,
            manageLabel = if (isDownloadsRail) stringResource(R.string.home_rail_downloads_manage) else null,
            onManage = if (isDownloadsRail) ({ dispatch(AppEvent.OpenDownloads) }) else null,
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(
                items = rail.items,
                key = { it.id },
                contentType = { it.aspect },
            ) { card ->
                MobileMediaCard(
                    card = card,
                    onClick = { dispatch(AppEvent.CardClick(card)) },
                    onLongClick = { dispatch(AppEvent.CardLongPress(card)) },
                    captionMode = captionMode,
                    posterWidth = MOBILE_HOME_POSTER_CARD_WIDTH,
                    modifier = Modifier.testTag("$MOBILE_HOME_CARD_TAG_PREFIX${rail.id}-${card.id}"),
                )
            }
        }
    }
}

@Composable
private fun MobileHomeRailHeader(
    railId: String,
    title: String,
    destination: NavDestination?,
    onNavigate: (NavDestination) -> Unit,
    manageLabel: String? = null,
    onManage: (() -> Unit)? = null,
) {
    val colors = ButterfinTheme.colors
    val navigableDestination = if (manageLabel == null || onManage == null) destination else null
    val hasAction = (manageLabel != null && onManage != null) || navigableDestination != null
    val openLabel =
        navigableDestination?.let { dest ->
            when (dest) {
                is NavDestination.Library -> stringResource(R.string.home_rail_open_library, dest.name)

                NavDestination.Favorites -> stringResource(R.string.home_rail_open_favorites)

                NavDestination.Home,
                NavDestination.Settings,
                -> null
            }
        }

    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .then(if (hasAction) Modifier.heightIn(min = 48.dp) else Modifier)
                .testTag("$MOBILE_HOME_RAIL_HEADER_TAG_PREFIX$railId")
                .then(
                    if (navigableDestination != null) {
                        Modifier.clickable(
                            role = Role.Button,
                            onClickLabel = openLabel,
                            onClick = { onNavigate(navigableDestination) },
                        )
                    } else {
                        Modifier
                    },
                ).padding(
                    start = 16.dp,
                    end = if (manageLabel != null && onManage != null) 8.dp else 16.dp,
                    top = if (hasAction) 4.dp else 0.dp,
                    bottom = if (hasAction) 4.dp else 0.dp,
                ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (manageLabel != null && onManage != null) {
            TextButton(
                onClick = onManage,
                modifier = Modifier.testTag(MOBILE_HOME_DOWNLOADS_MANAGE_TEST_TAG),
            ) {
                Text(manageLabel)
            }
        } else if (navigableDestination != null) {
            Icon(
                imageVector = ButterfinIcons.ChevronRight,
                contentDescription = null,
                tint = colors.mutedText,
                modifier =
                    Modifier
                        .size(20.dp)
                        .testTag("$MOBILE_HOME_RAIL_CHEVRON_TAG_PREFIX$railId"),
            )
        }
    }
}
