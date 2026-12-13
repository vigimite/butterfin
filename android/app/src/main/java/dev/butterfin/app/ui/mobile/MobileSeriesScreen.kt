package dev.butterfin.app.ui.mobile

import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.butterfin.app.R
import dev.butterfin.app.downloads.downloadProgressPercent
import dev.butterfin.app.state.AppEvent
import dev.butterfin.app.state.SeriesState
import dev.butterfin.app.state.hasSavedTracks
import dev.butterfin.app.ui.shared.ButterfinIcons
import dev.butterfin.app.ui.shared.ButterfinTheme
import dev.butterfin.app.ui.shared.ItemMetadataLine
import dev.butterfin.app.ui.shared.MediaArtwork
import dev.butterfin.app.ui.shared.MediaThumbnailBox
import dev.butterfin.app.ui.shared.episodeLabelText
import dev.butterfin.app.ui.shared.episodeProgressStatusText
import dev.butterfin.app.ui.shared.remainingMinutesBadgeText
import uniffi.butterfin_core.DownloadStatus
import uniffi.butterfin_core.DownloadTarget
import uniffi.butterfin_core.EpisodeItem
import uniffi.butterfin_core.MediaKind

internal const val MOBILE_SERIES_DOWNLOAD_BUTTON_TEST_TAG = "mobile-series-download-button"
private val EPISODE_THUMBNAIL_SHAPE = RoundedCornerShape(8.dp)

@Immutable
private data class EpisodeDownloadActionSlice(
    val downloadId: String,
    val status: DownloadStatus,
    val progressPercent: Int,
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun MobileSeriesScreen(
    series: SeriesState,
    isOpeningPlayback: Boolean,
    transientError: String?,
    dispatch: (AppEvent) -> Unit,
) {
    val colors = ButterfinTheme.colors
    val overview = series.overview
    val barTitle =
        overview?.title
            ?: series.titleHint
            ?: stringResource(R.string.series_fallback_title)
    val error = series.error ?: transientError
    val selectedSeasonIndex =
        overview?.let { ov ->
            ov.seasons.indexOfFirst { it.id == ov.selectedSeasonId }.takeIf { it >= 0 } ?: 0
        } ?: 0
    val targetEpisodeIndex =
        overview?.let { ov ->
            ov.episodes.indexOfFirst { it.id == ov.focusEpisodeId }.takeIf { it >= 0 } ?: 0
        } ?: 0
    val seasonsIndex = 1 + if (error != null) 1 else 0
    val episodeListOffset = seasonsIndex + if (overview?.seasons?.isNotEmpty() == true) 1 else 0
    val seasonListState =
        remember(series.seriesId, overview?.id) {
            LazyListState(firstVisibleItemIndex = selectedSeasonIndex)
        }
    val episodeListState =
        remember(series.seriesId, overview?.id) {
            LazyListState(
                firstVisibleItemIndex =
                    if (targetEpisodeIndex > 0) {
                        episodeListOffset + targetEpisodeIndex
                    } else {
                        0
                    },
            )
        }
    var hasAppliedInitial by remember(series.seriesId) { mutableStateOf(false) }
    var lastAppliedTargetKey by remember(series.seriesId) {
        mutableStateOf<Triple<String, String?, String?>?>(null)
    }

    LaunchedEffect(
        overview?.id,
        overview?.selectedSeasonId,
        overview?.focusEpisodeId,
        series.isLoadingSeason,
    ) {
        val loaded = overview ?: return@LaunchedEffect
        val targetKey = Triple(loaded.id, loaded.selectedSeasonId, loaded.focusEpisodeId)
        if (targetKey == lastAppliedTargetKey) return@LaunchedEffect

        if (!hasAppliedInitial || loaded.focusEpisodeId != null) {
            hasAppliedInitial = true
            lastAppliedTargetKey = targetKey
            if (targetEpisodeIndex > 0) {
                val listIndex = episodeListOffset + targetEpisodeIndex
                if (episodeListState.firstVisibleItemIndex != listIndex) {
                    episodeListState.scrollToItem(listIndex)
                }
            }
        } else if (!series.isLoadingSeason) {
            lastAppliedTargetKey = targetKey
            if (loaded.seasons.isNotEmpty() && episodeListState.firstVisibleItemIndex > seasonsIndex) {
                episodeListState.scrollToItem(seasonsIndex)
            }
        }
    }

    LaunchedEffect(overview?.id, overview?.selectedSeasonId, overview?.focusEpisodeId) {
        val loaded = overview ?: return@LaunchedEffect
        if (loaded.seasons.isEmpty()) return@LaunchedEffect
        val seasonVisible = seasonListState.layoutInfo.visibleItemsInfo.any { it.index == selectedSeasonIndex }
        if (!seasonVisible && seasonListState.firstVisibleItemIndex != selectedSeasonIndex) {
            seasonListState.scrollToItem(selectedSeasonIndex)
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        contentWindowInsets = mobileScaffoldWindowInsets(),
        topBar = {
            TopAppBar(
                windowInsets = mobileTopAppBarWindowInsets(),
                navigationIcon = { MobileBackButton(onClick = { dispatch(AppEvent.NavigateBack) }) },
                title = { Text(barTitle, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            )
        },
    ) { innerPadding ->
        Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            when {
                series.isLoading && overview == null -> {
                    CircularProgressIndicator(modifier = Modifier.align(Alignment.Center), color = colors.accent)
                }

                overview == null -> {
                    Text(
                        text = series.error ?: stringResource(R.string.series_load_error),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.align(Alignment.Center).padding(24.dp),
                    )
                }

                else -> {
                    LazyColumn(
                        state = episodeListState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = 28.dp),
                    ) {
                        item(key = "series-header", contentType = "series-header") {
                            if (overview.backdropUrl != null) {
                                MediaArtwork(
                                    url = overview.backdropUrl,
                                    contentDescription = overview.title,
                                    showPlaceholder = false,
                                    modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f),
                                    crossfadeMs = 0,
                                )
                            }

                            Column(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                ItemMetadataLine(
                                    metadata = overview.metadata,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.mutedText,
                                )
                                val synopsis = overview.overview
                                if (!synopsis.isNullOrBlank()) {
                                    Text(text = synopsis, style = MaterialTheme.typography.bodyMedium)
                                }
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    AssistChip(
                                        onClick = {
                                            dispatch(
                                                AppEvent.OpenDownloadSheet(
                                                    DownloadTarget.SeriesBatch(overview.id, overview.selectedSeasonId),
                                                ),
                                            )
                                        },
                                        label = { Text(stringResource(R.string.action_download)) },
                                        leadingIcon = {
                                            Icon(ButterfinIcons.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                        },
                                        modifier = Modifier.testTag(MOBILE_SERIES_DOWNLOAD_BUTTON_TEST_TAG),
                                    )
                                    if (overview.savedTrackPreference.hasSavedTracks()) {
                                        AssistChip(
                                            onClick = { dispatch(AppEvent.ClearSeriesTrackPreference(overview.id)) },
                                            label = { Text(stringResource(R.string.series_reset_saved_tracks)) },
                                            leadingIcon = {
                                                Icon(ButterfinIcons.Replay, contentDescription = null, modifier = Modifier.size(18.dp))
                                            },
                                        )
                                    }
                                }
                            }
                        }

                        if (error != null) {
                            item(key = "series-error", contentType = "series-error") {
                                Text(
                                    text = error,
                                    color = MaterialTheme.colorScheme.error,
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                                )
                            }
                        }

                        if (overview.seasons.isNotEmpty()) {
                            item(key = "series-seasons", contentType = "series-seasons") {
                                LazyRow(
                                    state = seasonListState,
                                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    items(
                                        items = overview.seasons,
                                        key = { it.id },
                                        contentType = { "season-chip" },
                                    ) { season ->
                                        val seasonLabel =
                                            season.name.takeIf { it.isNotBlank() }
                                                ?: season.indexNumber?.let {
                                                    stringResource(R.string.season_number_label, it.toInt())
                                                }
                                                ?: stringResource(R.string.series_fallback_title)
                                        FilterChip(
                                            selected = season.id == overview.selectedSeasonId,
                                            onClick = { dispatch(AppEvent.SelectSeason(overview.id, season.id)) },
                                            label = { Text(seasonLabel) },
                                        )
                                    }
                                }
                            }
                        }

                        when {
                            series.isLoadingSeason && overview.episodes.isEmpty() -> {
                                item(key = "episodes-loading", contentType = "episodes-loading") {
                                    Box(
                                        modifier =
                                            Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 32.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        CircularProgressIndicator(color = colors.accent)
                                    }
                                }
                            }

                            overview.episodes.isEmpty() -> {
                                item(key = "episodes-empty", contentType = "episodes-empty") {
                                    Text(
                                        text = stringResource(R.string.series_no_episodes),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colors.mutedText,
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                                    )
                                }
                            }

                            else -> {
                                items(
                                    items = overview.episodes,
                                    key = { it.id },
                                    contentType = { "episode" },
                                ) { episode ->
                                    MobileEpisodeRow(
                                        episode = episode,
                                        onClick = { dispatch(AppEvent.PlayItem(episode.id, true)) },
                                        onLongClick = { dispatch(AppEvent.EpisodeLongPress(overview.id, episode)) },
                                        dispatch = dispatch,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (isOpeningPlayback || series.isLoadingSeason) {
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
}

@Composable
private fun MobileEpisodeRow(
    episode: EpisodeItem,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    dispatch: (AppEvent) -> Unit,
) {
    val colors = ButterfinTheme.colors
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .combinedClickable(onClick = onClick, onLongClick = onLongClick)
                .padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        MediaThumbnailBox(
            imageUrl = episode.imageUrl,
            contentDescription = episode.title,
            mediaKind = MediaKind.EPISODE,
            isPlayed = episode.isPlayed,
            isFavorite = episode.isFavorite,
            remainingBadge = remainingMinutesBadgeText(episode.remainingMinutes),
            progressFraction = episode.progressFraction,
            progressBarHeight = 4.dp,
            modifier =
                Modifier
                    .width(136.dp)
                    .aspectRatio(16f / 9f)
                    .clip(EPISODE_THUMBNAIL_SHAPE),
        )

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = episodeLabelText(episode.seasonNumber, episode.episodeNumber),
                style = MaterialTheme.typography.labelMedium,
                color = colors.accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = episode.title,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val progressStatus = episodeProgressStatusText(episode)
            if (progressStatus != null) {
                Text(
                    text = progressStatus,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            ItemMetadataLine(
                metadata = episode.metadata,
                style = MaterialTheme.typography.bodySmall,
                color = colors.mutedText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val overview = episode.overview
            if (!overview.isNullOrBlank()) {
                Text(
                    text = overview,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.mutedText,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        MobileEpisodeDownloadAction(
            episodeId = episode.id,
            episodeTitle = episode.title,
            dispatch = dispatch,
        )
    }
}

@Composable
private fun MobileEpisodeDownloadAction(
    episodeId: String,
    episodeTitle: String,
    dispatch: (AppEvent) -> Unit,
) {
    val colors = ButterfinTheme.colors
    val download by rememberDownloadsSlice(episodeId) { state ->
        state.byItemId[episodeId]?.let { item ->
            EpisodeDownloadActionSlice(
                downloadId = item.downloadId,
                status = item.status,
                progressPercent = if (item.status == DownloadStatus.DOWNLOADING) downloadProgressPercent(item) else 0,
            )
        }
    }
    val current = download
    when (current?.status) {
        null -> {
            IconButton(onClick = { dispatch(AppEvent.OpenDownloadSheet(DownloadTarget.SingleItem(episodeId, null))) }) {
                Icon(ButterfinIcons.Download, stringResource(R.string.action_download), Modifier.size(20.dp), colors.mutedText)
            }
        }

        DownloadStatus.COMPLETED -> {
            IconButton(onClick = { dispatch(AppEvent.OpenDetail(episodeId, episodeTitle)) }) {
                Icon(ButterfinIcons.Download, stringResource(R.string.download_status_downloaded), Modifier.size(20.dp), colors.accent)
            }
        }

        DownloadStatus.QUEUED -> {
            val action = downloadPauseOrRetryUi(DownloadStatus.QUEUED) ?: return
            val stateDesc = action.stateDescriptionRes?.let { stringResource(it) }
            IconButton(
                onClick = { dispatch(AppEvent.SetDownloadPaused(current.downloadId, paused = action.pauseTarget)) },
                modifier = Modifier.semantics { if (stateDesc != null) stateDescription = stateDesc },
            ) {
                Box(
                    modifier = Modifier.size(22.dp).border(1.5.dp, colors.subtleBorder, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(ButterfinIcons.Download, stringResource(action.labelRes), Modifier.size(13.dp), colors.mutedText)
                }
            }
        }

        DownloadStatus.DOWNLOADING -> {
            val action = downloadPauseOrRetryUi(DownloadStatus.DOWNLOADING) ?: return
            val downloadingDesc = stringResource(R.string.download_status_downloading_percent, current.progressPercent)
            IconButton(
                onClick = { dispatch(AppEvent.SetDownloadPaused(current.downloadId, paused = action.pauseTarget)) },
                modifier = Modifier.semantics { stateDescription = downloadingDesc },
            ) {
                Box(modifier = Modifier.size(22.dp), contentAlignment = Alignment.Center) {
                    DownloadProgressRing(current.progressPercent, isIndeterminate = current.progressPercent <= 0, size = 20.dp)
                    Icon(action.icon, stringResource(action.labelRes), Modifier.size(11.dp), colors.accent)
                }
            }
        }

        DownloadStatus.PAUSED,
        DownloadStatus.FAILED,
        -> {
            val action = downloadPauseOrRetryUi(current.status) ?: return
            val stateDesc = action.stateDescriptionRes?.let { stringResource(it) }
            val tint = if (current.status == DownloadStatus.FAILED) MaterialTheme.colorScheme.error else colors.accent
            IconButton(
                onClick = { dispatch(AppEvent.SetDownloadPaused(current.downloadId, paused = action.pauseTarget)) },
                modifier = Modifier.semantics { if (stateDesc != null) stateDescription = stateDesc },
            ) {
                Icon(action.icon, stringResource(action.labelRes), Modifier.size(20.dp), tint)
            }
        }
    }
}
