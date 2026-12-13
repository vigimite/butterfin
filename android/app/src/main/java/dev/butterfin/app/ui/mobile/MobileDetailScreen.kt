package dev.butterfin.app.ui.mobile

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.butterfin.app.R
import dev.butterfin.app.downloads.formatBytesCompact
import dev.butterfin.app.state.AppEvent
import dev.butterfin.app.state.DetailState
import dev.butterfin.app.state.LanguageSettingsState
import dev.butterfin.app.state.RemoteSubtitleSearchState
import dev.butterfin.app.state.RemoteSubtitleSource
import dev.butterfin.app.state.toSafeLong
import dev.butterfin.app.ui.shared.ButterfinIcons
import dev.butterfin.app.ui.shared.ButterfinTheme
import dev.butterfin.app.ui.shared.DETAIL_SUBTITLES_BUTTON_TEST_TAG
import dev.butterfin.app.ui.shared.DetailSpecBadgesRow
import dev.butterfin.app.ui.shared.FAVORITE_BADGE_TINT
import dev.butterfin.app.ui.shared.GENRE_PILL_SHAPE
import dev.butterfin.app.ui.shared.ItemMetadataLine
import dev.butterfin.app.ui.shared.MediaArtwork
import dev.butterfin.app.ui.shared.MediaStatusOverlay
import dev.butterfin.app.ui.shared.MediaThumbnailBox
import dev.butterfin.app.ui.shared.PersonAvatar
import dev.butterfin.app.ui.shared.RemoteSubtitlesOverlay
import dev.butterfin.app.ui.shared.crewCreditLine
import dev.butterfin.app.ui.shared.itemSubtitleText
import dev.butterfin.app.ui.shared.mediaVersionSpecLine
import dev.butterfin.app.ui.shared.playActionLabel
import uniffi.butterfin_core.CardClickAction
import uniffi.butterfin_core.DownloadDeleteScope
import uniffi.butterfin_core.DownloadItem
import uniffi.butterfin_core.DownloadStatus
import uniffi.butterfin_core.DownloadTarget
import uniffi.butterfin_core.ItemDetail
import uniffi.butterfin_core.MediaCard
import uniffi.butterfin_core.MediaKind
import uniffi.butterfin_core.MediaVersionOption
import uniffi.butterfin_core.PersonCredit
import uniffi.butterfin_core.PlaybackPreference

internal const val MOBILE_DETAIL_DOWNLOAD_BUTTON_TEST_TAG = "mobile-detail-download-button"
internal const val MOBILE_DETAIL_STREAM_ONLINE_BUTTON_TEST_TAG = "mobile-detail-stream-online-button"
internal const val MOBILE_DETAIL_REMOVE_DOWNLOAD_BUTTON_TEST_TAG = "mobile-detail-remove-download-button"
internal const val MOBILE_DETAIL_MORE_BUTTON_TEST_TAG = "mobile-detail-more-button"

private val DETAIL_POSTER_SHAPE = RoundedCornerShape(10.dp)
private val DETAIL_ACTION_ITEM_SHAPE = RoundedCornerShape(12.dp)
private val DETAIL_DOWNLOAD_CARD_SHAPE = RoundedCornerShape(12.dp)
private val CAST_CARD_SHAPE = RoundedCornerShape(10.dp)

@Immutable
private data class DetailDownloadSummary(
    val completedDownload: DownloadItem?,
    val activeDownloadId: String?,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MobileDetailScreen(
    detailState: DetailState,
    isOpeningPlayback: Boolean,
    transientError: String?,
    dispatch: (AppEvent) -> Unit,
    remoteSubtitleSearch: RemoteSubtitleSearchState? = null,
    languageSettings: LanguageSettingsState = LanguageSettingsState(),
) {
    val colors = ButterfinTheme.colors
    val detail = detailState.detail
    val activeRemoteSubtitleSearch =
        remoteSubtitleSearch?.takeIf {
            it.source == RemoteSubtitleSource.Detail && it.itemId == detailState.itemId
        }
    var chosenMediaSourceId by rememberSaveable(detailState.itemId) { mutableStateOf<String?>(null) }
    val selectedMediaSourceId =
        if (detail != null && detail.mediaVersions.size > 1) {
            chosenMediaSourceId?.takeIf { id -> detail.mediaVersions.any { it.id == id } }
                ?: detail.mediaVersions.first().id
        } else {
            null
        }
    val barTitle =
        detail?.title
            ?: detailState.titleHint
            ?: stringResource(R.string.detail_fallback_title)

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = colors.background,
            contentColor = MaterialTheme.colorScheme.onBackground,
            contentWindowInsets = mobileScaffoldWindowInsets(),
            topBar = {
                TopAppBar(
                    windowInsets = mobileTopAppBarWindowInsets(),
                    colors =
                        TopAppBarDefaults.topAppBarColors(
                            containerColor = colors.background,
                            titleContentColor = Color.White,
                            navigationIconContentColor = Color.White,
                        ),
                    navigationIcon = {
                        MobileBackButton(onClick = { dispatch(AppEvent.NavigateBack) })
                    },
                    title = {
                        Text(
                            text = barTitle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                )
            },
        ) { innerPadding ->
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
            ) {
                when {
                    detailState.isLoading && detail == null -> {
                        CircularProgressIndicator(
                            modifier = Modifier.align(Alignment.Center),
                            color = colors.accent,
                        )
                    }

                    detail == null -> {
                        Text(
                            text = detailState.error ?: stringResource(R.string.detail_load_error),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier =
                                Modifier
                                    .align(Alignment.Center)
                                    .padding(24.dp),
                        )
                    }

                    else -> {
                        val error = detailState.error ?: transientError

                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(bottom = 32.dp),
                        ) {
                            item(key = "detail-header", contentType = "header") {
                                MobileDetailHeader(
                                    detail = detail,
                                    selectedMediaSourceId = selectedMediaSourceId,
                                    onSelectVersion = { chosenMediaSourceId = it },
                                    error = error,
                                    isOpeningPlayback = isOpeningPlayback,
                                    isUpdatingPlayed = detailState.isUpdatingPlayed,
                                    isUpdatingFavorite = detailState.isUpdatingFavorite,
                                    dispatch = dispatch,
                                )
                            }

                            if (detail.cast.isNotEmpty()) {
                                item(key = "detail-cast", contentType = "cast") {
                                    MobileDetailCastSection(
                                        actors = detail.cast,
                                        dispatch = dispatch,
                                        modifier =
                                            Modifier
                                                .fillMaxWidth()
                                                .padding(top = 12.dp),
                                    )
                                }
                            }

                            if (detail.extras.isNotEmpty()) {
                                item(key = "detail-extras", contentType = "extras") {
                                    MobileDetailMediaRail(
                                        heading = stringResource(R.string.detail_extras),
                                        items = detail.extras,
                                        forcePoster = false,
                                        onCardClick = { card -> dispatch(AppEvent.CardClick(card)) },
                                        onCardLongClick = { card -> dispatch(AppEvent.CardLongPress(card)) },
                                        modifier =
                                            Modifier
                                                .fillMaxWidth()
                                                .padding(top = 20.dp),
                                    )
                                }
                            }

                            if (detail.similar.isNotEmpty()) {
                                item(key = "detail-similar", contentType = "similar") {
                                    MobileDetailMediaRail(
                                        heading = stringResource(R.string.detail_more_like_this),
                                        items = detail.similar,
                                        forcePoster = true,
                                        onCardClick = { card ->
                                            when (card.clickAction) {
                                                CardClickAction.OPEN_COLLECTION -> {
                                                    dispatch(AppEvent.OpenCollection(card.id, card.title))
                                                }

                                                CardClickAction.PLAY,
                                                CardClickAction.OPEN_SERIES,
                                                -> {
                                                    dispatch(AppEvent.OpenDetail(card.id, card.title))
                                                }
                                            }
                                        },
                                        onCardLongClick = { card -> dispatch(AppEvent.CardLongPress(card)) },
                                        modifier =
                                            Modifier
                                                .fillMaxWidth()
                                                .padding(top = 20.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                if (isOpeningPlayback || detailState.isUpdatingPlayed || detailState.isUpdatingFavorite) {
                    LinearProgressIndicator(
                        modifier =
                            Modifier
                                .align(Alignment.TopCenter)
                                .fillMaxWidth(),
                        color = colors.accent,
                        trackColor = colors.railSurface,
                    )
                }
            }
        }

        if (activeRemoteSubtitleSearch != null) {
            RemoteSubtitlesOverlay(
                state = activeRemoteSubtitleSearch,
                languageSettings = languageSettings,
                isTv = false,
                onSelectLanguage = { dispatch(AppEvent.SearchRemoteSubtitles(it)) },
                onRetrySearch = {
                    dispatch(AppEvent.SearchRemoteSubtitles(activeRemoteSubtitleSearch.languageCode))
                },
                onDownload = { result -> dispatch(AppEvent.DownloadRemoteSubtitle(result.id)) },
                onDismiss = { dispatch(AppEvent.DismissRemoteSubtitleSearch) },
            )
        }
    }
}

@Composable
private fun MobileDetailHeader(
    detail: ItemDetail,
    selectedMediaSourceId: String?,
    onSelectVersion: (String) -> Unit,
    error: String?,
    isOpeningPlayback: Boolean,
    isUpdatingPlayed: Boolean,
    isUpdatingFavorite: Boolean,
    dispatch: (AppEvent) -> Unit,
) {
    val colors = ButterfinTheme.colors
    val hasMultipleVersions = detail.mediaVersions.size > 1

    Column(modifier = Modifier.fillMaxWidth()) {
        if (detail.backdropUrl != null) {
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f),
            ) {
                MediaArtwork(
                    url = detail.backdropUrl,
                    contentDescription = detail.title,
                    showPlaceholder = false,
                    crossfadeMs = 0,
                    modifier = Modifier.fillMaxSize(),
                )
                Spacer(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .drawWithCache {
                                val scrim =
                                    Brush.verticalGradient(
                                        0.0f to Color.Transparent,
                                        0.35f to Color.Transparent,
                                        0.68f to colors.background.copy(alpha = 0.58f),
                                        0.86f to colors.background.copy(alpha = 0.92f),
                                        0.95f to colors.background,
                                        1.0f to colors.background,
                                    )
                                onDrawBehind {
                                    drawRect(brush = scrim)
                                }
                            },
                )
                if (detail.posterUrl == null) {
                    MediaStatusOverlay(
                        isPlayed = detail.isPlayed,
                        isFavorite = detail.isFavorite,
                        progressFraction = detail.progressFraction,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }

        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(
                        start = 16.dp,
                        end = 16.dp,
                        top = if (detail.backdropUrl != null) 0.dp else 12.dp,
                        bottom = 12.dp,
                    ),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.Top,
            ) {
                if (detail.posterUrl != null) {
                    MediaThumbnailBox(
                        imageUrl = detail.posterUrl,
                        contentDescription = detail.title,
                        mediaKind = detail.kind,
                        isPlayed = detail.isPlayed,
                        isFavorite = detail.isFavorite,
                        progressFraction = detail.progressFraction,
                        crossfadeMs = 0,
                        modifier =
                            Modifier
                                .width(96.dp)
                                .aspectRatio(2f / 3f)
                                .clip(DETAIL_POSTER_SHAPE),
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    val episodeSeriesId = detail.seriesId?.takeIf { detail.kind == MediaKind.EPISODE }
                    if (episodeSeriesId != null) {
                        Row(
                            modifier =
                                Modifier
                                    .clip(DETAIL_ACTION_ITEM_SHAPE)
                                    .clickable(role = Role.Button) {
                                        dispatch(AppEvent.OpenSeries(episodeSeriesId, detail.seriesName))
                                    },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = detail.title,
                                style = MaterialTheme.typography.headlineSmall,
                                color = Color.White,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            Icon(
                                imageVector = ButterfinIcons.ChevronRight,
                                contentDescription =
                                    stringResource(
                                        R.string.action_go_to_series,
                                        detail.seriesName ?: stringResource(R.string.series_fallback_title),
                                    ),
                                tint = colors.mutedText,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    } else {
                        Text(
                            text = detail.title,
                            style = MaterialTheme.typography.headlineSmall,
                            color = Color.White,
                        )
                    }
                    val subtitle = itemSubtitleText(detail.subtitle, includeYear = detail.metadata.year == null)
                    if (!subtitle.isNullOrBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.accent,
                        )
                    }
                    val tagline = detail.tagline
                    if (!tagline.isNullOrBlank()) {
                        Text(
                            text = tagline,
                            style = MaterialTheme.typography.bodySmall,
                            fontStyle = FontStyle.Italic,
                            color = colors.mutedText,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    ItemMetadataLine(
                        metadata = detail.metadata,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.mutedText,
                    )
                    DetailSpecBadgesRow(
                        badges = detail.mediaBadges,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }

            if (error != null) {
                Text(
                    text = error,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }

            MobileDetailActionBar(
                detail = detail,
                selectedMediaSourceId = selectedMediaSourceId,
                isOpeningPlayback = isOpeningPlayback,
                isUpdatingPlayed = isUpdatingPlayed,
                isUpdatingFavorite = isUpdatingFavorite,
                dispatch = dispatch,
            )

            val overview = detail.overview
            val crewLine = crewCreditLine(directors = detail.directors, writers = detail.writers)
            if (!overview.isNullOrBlank() || !crewLine.isNullOrBlank() || detail.genres.isNotEmpty()) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (!overview.isNullOrBlank()) {
                        Text(
                            text = overview,
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.92f),
                        )
                    }
                    if (!crewLine.isNullOrBlank()) {
                        Text(
                            text = crewLine,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.mutedText,
                        )
                    }
                    val genres = remember(detail.genres) { detail.genres.distinct() }
                    if (genres.isNotEmpty()) {
                        val genreBorder = remember(colors.subtleBorder) { BorderStroke(1.dp, colors.subtleBorder) }
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(
                                items = genres,
                                key = { it },
                                contentType = { "genre-chip" },
                            ) { genre ->
                                Surface(
                                    onClick = { dispatch(AppEvent.OpenGenre(genre)) },
                                    shape = GENRE_PILL_SHAPE,
                                    color = colors.railSurface.copy(alpha = 0.82f),
                                    contentColor = Color.White.copy(alpha = 0.88f),
                                    border = genreBorder,
                                ) {
                                    Text(
                                        text = genre,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (hasMultipleVersions) {
                MobileDetailVersionSelector(
                    versions = detail.mediaVersions,
                    selectedMediaSourceId = selectedMediaSourceId,
                    onSelectVersion = onSelectVersion,
                )
            }
        }
    }
}

@Composable
private fun MobileDetailVersionSelector(
    versions: List<MediaVersionOption>,
    selectedMediaSourceId: String?,
    onSelectVersion: (String) -> Unit,
) {
    val colors = ButterfinTheme.colors
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = stringResource(R.string.detail_version),
            style = MaterialTheme.typography.labelLarge,
            color = colors.mutedText,
        )
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(
                items = versions,
                key = { it.id },
                contentType = { "version-chip" },
            ) { version ->
                val isSelected = version.id == selectedMediaSourceId
                val specLine = mediaVersionSpecLine(version)
                FilterChip(
                    selected = isSelected,
                    onClick = { onSelectVersion(version.id) },
                    leadingIcon =
                        if (isSelected) {
                            {
                                Icon(
                                    imageVector = ButterfinIcons.Check,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        } else {
                            null
                        },
                    label = {
                        Column(
                            modifier =
                                Modifier
                                    .widthIn(max = 260.dp)
                                    .padding(vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(1.dp),
                        ) {
                            Text(
                                text = version.name,
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (!specLine.isNullOrBlank()) {
                                Text(
                                    text = specLine,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isSelected) colors.accent.copy(alpha = 0.85f) else colors.mutedText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun MobileDetailActionBar(
    detail: ItemDetail,
    selectedMediaSourceId: String?,
    isOpeningPlayback: Boolean,
    isUpdatingPlayed: Boolean,
    isUpdatingFavorite: Boolean,
    dispatch: (AppEvent) -> Unit,
) {
    val colors = ButterfinTheme.colors
    val isDownloadableItem = detail.kind == MediaKind.MOVIE || detail.kind == MediaKind.EPISODE
    val isDownloadableSeries = detail.kind == MediaKind.SERIES
    val downloadSummary by rememberDownloadsSlice(detail.id, isDownloadableItem) { state ->
        if (!isDownloadableItem) {
            DetailDownloadSummary(completedDownload = null, activeDownloadId = null)
        } else {
            val item = state.byItemId[detail.id]
            DetailDownloadSummary(
                completedDownload = item?.takeIf { it.status == DownloadStatus.COMPLETED },
                activeDownloadId = item?.takeIf { it.status != DownloadStatus.COMPLETED }?.downloadId,
            )
        }
    }
    val completedDownload = downloadSummary.completedDownload
    val activeDownloadId = downloadSummary.activeDownloadId
    var showDownloadedMenu by remember(detail.id) { mutableStateOf(false) }
    var showMoreMenu by remember(detail.id) { mutableStateOf(false) }

    val watchedDescription =
        stringResource(if (detail.isPlayed) R.string.action_mark_unwatched else R.string.action_mark_watched)
    val favoriteDescription =
        stringResource(if (detail.isFavorite) R.string.action_remove_favorite else R.string.action_add_favorite)
    val showEpisodesButton = detail.kind == MediaKind.SERIES || detail.kind == MediaKind.SEASON
    val episodeSeriesTarget: Pair<String, AppEvent>? =
        detail.seriesId?.takeIf { detail.kind == MediaKind.EPISODE }?.let { seriesId ->
            val seriesName = detail.seriesName ?: stringResource(R.string.series_fallback_title)
            stringResource(R.string.action_go_to_series, seriesName) to AppEvent.OpenSeries(seriesId, detail.seriesName)
        }
    val showStartOver =
        (detail.canStartOver || (completedDownload?.resumePositionMs ?: 0uL) > 0uL) &&
            when (detail.kind) {
                MediaKind.COLLECTION -> false

                MediaKind.MOVIE,
                MediaKind.SERIES,
                MediaKind.SEASON,
                MediaKind.EPISODE,
                MediaKind.OTHER,
                -> true
            }
    val showDownloadSubtitles = isDownloadableItem
    val trailerId = detail.localTrailerId
    val hasBaseMore = showStartOver || trailerId != null || episodeSeriesTarget != null
    val hasItemDownloadSlot = isDownloadableItem && activeDownloadId == null
    val subtitlesInMore = showDownloadSubtitles && hasItemDownloadSlot && hasBaseMore
    val seriesDownloadInMore = isDownloadableSeries && showEpisodesButton && hasBaseMore
    val hasMoreActions = hasBaseMore || subtitlesInMore || seriesDownloadInMore

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        when (detail.kind) {
            MediaKind.COLLECTION -> {
                Button(
                    onClick = { dispatch(AppEvent.OpenCollection(detail.id, detail.title)) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(ButterfinIcons.Collections, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.action_open_collection), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }

            MediaKind.MOVIE,
            MediaKind.SERIES,
            MediaKind.SEASON,
            MediaKind.EPISODE,
            MediaKind.OTHER,
            -> {
                val primaryPlayLabel =
                    if (completedDownload != null) {
                        val hasResume = detail.resumePositionMs > 0uL || completedDownload.resumePositionMs > 0uL
                        stringResource(
                            if (hasResume) R.string.action_resume_downloaded else R.string.action_play_downloaded,
                        )
                    } else {
                        playActionLabel(detail.resumePositionMs)
                    }
                Button(
                    onClick = { dispatch(AppEvent.PlayItem(detail.id, true, selectedMediaSourceId)) },
                    enabled = !isOpeningPlayback,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(ButterfinIcons.Play, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(primaryPlayLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        if (activeDownloadId != null) {
            MobileDetailActiveDownloadCard(detail.id, activeDownloadId, dispatch)
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.Top,
        ) {
            MobileDetailActionItem(
                icon = ButterfinIcons.Check,
                label = stringResource(R.string.detail_action_watched),
                contentDescription = watchedDescription,
                tint = if (detail.isPlayed) colors.accent else Color.White.copy(alpha = 0.88f),
                enabled = !isUpdatingPlayed,
                onClick = { dispatch(AppEvent.TogglePlayed(detail.id, !detail.isPlayed)) },
                modifier = Modifier.weight(1f),
            )

            MobileDetailActionItem(
                icon = if (detail.isFavorite) ButterfinIcons.Favorite else ButterfinIcons.FavoriteBorder,
                label = stringResource(R.string.detail_action_favorite),
                contentDescription = favoriteDescription,
                tint = if (detail.isFavorite) FAVORITE_BADGE_TINT else Color.White.copy(alpha = 0.88f),
                enabled = !isUpdatingFavorite,
                onClick = { dispatch(AppEvent.ToggleFavorite(detail.id, !detail.isFavorite)) },
                modifier = Modifier.weight(1f),
            )

            if (showEpisodesButton) {
                MobileDetailActionItem(
                    icon = ButterfinIcons.TvShows,
                    label = stringResource(R.string.action_episodes),
                    tint = Color.White.copy(alpha = 0.88f),
                    onClick = { dispatch(AppEvent.OpenSeries(detail.seriesId ?: detail.id, detail.title)) },
                    modifier = Modifier.weight(1f),
                )
            }

            if (hasItemDownloadSlot && completedDownload == null) {
                MobileDetailActionItem(
                    icon = ButterfinIcons.Download,
                    label = stringResource(R.string.action_download),
                    tint = Color.White.copy(alpha = 0.88f),
                    onClick = {
                        dispatch(AppEvent.OpenDownloadSheet(DownloadTarget.SingleItem(detail.id, selectedMediaSourceId)))
                    },
                    modifier = Modifier.weight(1f).testTag(MOBILE_DETAIL_DOWNLOAD_BUTTON_TEST_TAG),
                )
            } else if (completedDownload != null) {
                Box(modifier = Modifier.weight(1f)) {
                    MobileDetailActionItem(
                        icon = ButterfinIcons.Download,
                        label = stringResource(R.string.download_status_downloaded),
                        tint = colors.accent,
                        onClick = { showDownloadedMenu = true },
                        modifier = Modifier.fillMaxWidth().testTag(MOBILE_DETAIL_DOWNLOAD_BUTTON_TEST_TAG),
                    )
                    DropdownMenu(
                        expanded = showDownloadedMenu,
                        onDismissRequest = { showDownloadedMenu = false },
                        containerColor = colors.railSurface,
                    ) {
                        DetailMenuItem(
                            label = stringResource(R.string.action_stream_from_server),
                            icon = ButterfinIcons.Play,
                            enabled = !isOpeningPlayback,
                            modifier = Modifier.testTag(MOBILE_DETAIL_STREAM_ONLINE_BUTTON_TEST_TAG),
                            onClick = {
                                showDownloadedMenu = false
                                dispatch(
                                    AppEvent.PlayItem(
                                        itemId = detail.id,
                                        resume = true,
                                        mediaSourceId = selectedMediaSourceId,
                                        preference = PlaybackPreference.FORCE_ONLINE,
                                    ),
                                )
                            },
                        )
                        DetailMenuItem(
                            label =
                                stringResource(
                                    R.string.action_remove_download_size,
                                    formatBytesCompact(completedDownload.bytesDownloaded.toSafeLong()),
                                ),
                            icon = ButterfinIcons.Delete,
                            destructive = true,
                            modifier = Modifier.testTag(MOBILE_DETAIL_REMOVE_DOWNLOAD_BUTTON_TEST_TAG),
                            onClick = {
                                showDownloadedMenu = false
                                dispatch(
                                    AppEvent.DeleteDownloads(DownloadDeleteScope.Item(completedDownload.downloadId)),
                                )
                            },
                        )
                    }
                }
            } else if (isDownloadableSeries && !seriesDownloadInMore) {
                MobileDetailActionItem(
                    icon = ButterfinIcons.Download,
                    label = stringResource(R.string.action_download),
                    tint = Color.White.copy(alpha = 0.88f),
                    onClick = {
                        dispatch(AppEvent.OpenDownloadSheet(DownloadTarget.SeriesBatch(detail.seriesId ?: detail.id, null)))
                    },
                    modifier = Modifier.weight(1f).testTag(MOBILE_DETAIL_DOWNLOAD_BUTTON_TEST_TAG),
                )
            }

            if (showDownloadSubtitles && !subtitlesInMore) {
                MobileDetailActionItem(
                    icon = ButterfinIcons.Subtitles,
                    label = stringResource(R.string.player_subtitles),
                    contentDescription = stringResource(R.string.action_download_subtitles),
                    tint = Color.White.copy(alpha = 0.88f),
                    onClick = {
                        dispatch(AppEvent.OpenRemoteSubtitleSearch(detail.id, detail.title, RemoteSubtitleSource.Detail))
                    },
                    modifier = Modifier.weight(1f).testTag(DETAIL_SUBTITLES_BUTTON_TEST_TAG),
                )
            }

            if (hasMoreActions) {
                Box(modifier = Modifier.weight(1f)) {
                    MobileDetailActionItem(
                        icon = ButterfinIcons.MoreVert,
                        label = stringResource(R.string.detail_action_more),
                        tint = Color.White.copy(alpha = 0.88f),
                        onClick = { showMoreMenu = true },
                        modifier = Modifier.fillMaxWidth().testTag(MOBILE_DETAIL_MORE_BUTTON_TEST_TAG),
                    )
                    DropdownMenu(
                        expanded = showMoreMenu,
                        onDismissRequest = { showMoreMenu = false },
                        containerColor = colors.railSurface,
                    ) {
                        if (showStartOver) {
                            DetailMenuItem(
                                label = stringResource(R.string.action_start_over),
                                icon = ButterfinIcons.Replay,
                                enabled = !isOpeningPlayback,
                                onClick = {
                                    showMoreMenu = false
                                    dispatch(AppEvent.PlayItem(detail.id, false, selectedMediaSourceId))
                                },
                            )
                        }
                        if (trailerId != null) {
                            DetailMenuItem(
                                label = stringResource(R.string.action_trailer),
                                icon = ButterfinIcons.Trailer,
                                enabled = !isOpeningPlayback,
                                onClick = {
                                    showMoreMenu = false
                                    dispatch(AppEvent.PlayItem(trailerId, false))
                                },
                            )
                        }
                        if (episodeSeriesTarget != null) {
                            DetailMenuItem(
                                label = episodeSeriesTarget.first,
                                icon = ButterfinIcons.TvShows,
                                onClick = {
                                    showMoreMenu = false
                                    dispatch(episodeSeriesTarget.second)
                                },
                            )
                        }
                        if (seriesDownloadInMore) {
                            DetailMenuItem(
                                label = stringResource(R.string.action_download),
                                icon = ButterfinIcons.Download,
                                modifier = Modifier.testTag(MOBILE_DETAIL_DOWNLOAD_BUTTON_TEST_TAG),
                                onClick = {
                                    showMoreMenu = false
                                    dispatch(
                                        AppEvent.OpenDownloadSheet(
                                            DownloadTarget.SeriesBatch(detail.seriesId ?: detail.id, null),
                                        ),
                                    )
                                },
                            )
                        }
                        if (subtitlesInMore) {
                            DetailMenuItem(
                                label = stringResource(R.string.action_download_subtitles),
                                icon = ButterfinIcons.Subtitles,
                                modifier = Modifier.testTag(DETAIL_SUBTITLES_BUTTON_TEST_TAG),
                                onClick = {
                                    showMoreMenu = false
                                    dispatch(
                                        AppEvent.OpenRemoteSubtitleSearch(
                                            detail.id,
                                            detail.title,
                                            RemoteSubtitleSource.Detail,
                                        ),
                                    )
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailMenuItem(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    destructive: Boolean = false,
) {
    val tint = if (destructive) MaterialTheme.colorScheme.error else LocalContentColor.current
    DropdownMenuItem(
        text = { Text(text = label, color = if (destructive) tint else Color.Unspecified) },
        leadingIcon = { Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp)) },
        enabled = enabled,
        onClick = onClick,
        modifier = modifier,
    )
}

@Composable
private fun MobileDetailActiveDownloadCard(
    itemId: String,
    downloadId: String,
    dispatch: (AppEvent) -> Unit,
) {
    val colors = ButterfinTheme.colors
    val activeDownload by rememberDownloadsSlice(itemId) { state ->
        state.byItemId[itemId]?.takeIf { it.status != DownloadStatus.COMPLETED }
    }
    val item = activeDownload ?: return
    val activeMetrics by rememberDownloadsSlice(downloadId) { it.activeMetricsByDownloadId[downloadId] }
    val statusLine = formatDownloadTransferStatusLine(item, activeMetrics)
    val border = remember(colors.subtleBorder) { BorderStroke(1.dp, colors.subtleBorder.copy(alpha = 0.55f)) }
    val isFailed = item.status == DownloadStatus.FAILED
    Surface(
        shape = DETAIL_DOWNLOAD_CARD_SHAPE,
        color = colors.railSurface.copy(alpha = 0.84f),
        border = border,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = ButterfinIcons.Download,
                    contentDescription = null,
                    tint = if (isFailed) MaterialTheme.colorScheme.error else colors.accent,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = statusLine,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isFailed) MaterialTheme.colorScheme.error else Color.White.copy(alpha = 0.92f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                DownloadTransferControls(item = item, dispatch = dispatch, compact = true)
            }
            if (
                item.status == DownloadStatus.DOWNLOADING ||
                (item.status == DownloadStatus.PAUSED && item.progressFraction > 0f)
            ) {
                DownloadProgressBar(
                    progressFraction = item.progressFraction,
                    isPaused = item.status == DownloadStatus.PAUSED,
                    modifier = Modifier.padding(end = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun MobileDetailActionItem(
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    contentDescription: String = label,
    enabled: Boolean = true,
) {
    val alpha = if (enabled) 1f else 0.45f
    val effectiveTint = tint.copy(alpha = tint.alpha * alpha)
    Column(
        modifier =
            modifier
                .heightIn(min = 56.dp)
                .clip(DETAIL_ACTION_ITEM_SHAPE)
                .clickable(enabled = enabled, role = Role.Button, onClickLabel = contentDescription, onClick = onClick)
                .padding(horizontal = 2.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = effectiveTint, modifier = Modifier.size(21.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = effectiveTint,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun MobileDetailCastSection(
    actors: List<PersonCredit>,
    dispatch: (AppEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = ButterfinTheme.colors

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = stringResource(R.string.detail_cast),
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 16.dp),
        )

        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(
                items = actors,
                key = { it.id },
                contentType = { "cast-card" },
            ) { person ->
                Column(
                    modifier =
                        Modifier
                            .width(84.dp)
                            .clip(CAST_CARD_SHAPE)
                            .clickable {
                                dispatch(
                                    AppEvent.SearchByPerson(
                                        personId = person.id,
                                        personName = person.name,
                                    ),
                                )
                            }.padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    PersonAvatar(
                        imageUrl = person.imageUrl,
                        name = person.name,
                        initials = person.initials,
                        size = 64.dp,
                    )
                    Text(
                        text = person.name,
                        style = MaterialTheme.typography.labelMedium,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val role = person.role
                    if (!role.isNullOrBlank()) {
                        Text(
                            text = role,
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.mutedText,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MobileDetailMediaRail(
    heading: String,
    items: List<MediaCard>,
    forcePoster: Boolean,
    onCardClick: (MediaCard) -> Unit,
    onCardLongClick: (MediaCard) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = heading,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 16.dp),
        )

        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(
                items = items,
                key = { it.id },
                contentType = { it.aspect },
            ) { card ->
                MobileMediaCard(
                    card = card,
                    onClick = { onCardClick(card) },
                    onLongClick = { onCardLongClick(card) },
                    forcePoster = forcePoster,
                    fillWidth = false,
                )
            }
        }
    }
}
