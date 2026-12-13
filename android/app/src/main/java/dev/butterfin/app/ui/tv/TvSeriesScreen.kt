package dev.butterfin.app.ui.tv

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.butterfin.app.R
import dev.butterfin.app.state.AnchorBounds
import dev.butterfin.app.state.AppEvent
import dev.butterfin.app.state.SeriesState
import dev.butterfin.app.state.hasSavedTracks
import dev.butterfin.app.ui.shared.AnchorBoundsRef
import dev.butterfin.app.ui.shared.ButterfinIcons
import dev.butterfin.app.ui.shared.ButterfinTheme
import dev.butterfin.app.ui.shared.ItemMetadataLine
import dev.butterfin.app.ui.shared.MediaThumbnailBox
import dev.butterfin.app.ui.shared.captureAnchorBounds
import dev.butterfin.app.ui.shared.episodeLabelText
import dev.butterfin.app.ui.shared.episodeProgressStatusText
import dev.butterfin.app.ui.shared.hasItemMetadata
import dev.butterfin.app.ui.shared.remainingMinutesBadgeText
import dev.butterfin.app.ui.shared.requestFocusSafely
import uniffi.butterfin_core.EpisodeItem
import uniffi.butterfin_core.MediaKind

private val EPISODE_THUMBNAIL_SHAPE = RoundedCornerShape(8.dp)

@Composable
internal fun TvSeriesScreen(
    state: SeriesState,
    dispatch: (AppEvent) -> Unit,
    selectedItemId: String? = null,
) {
    val colors = ButterfinTheme.colors
    val overview = state.overview
    val heroTitle = overview?.title ?: state.titleHint ?: stringResource(R.string.series_fallback_title)
    val selectedSeasonIndex =
        overview?.let { ov ->
            ov.seasons.indexOfFirst { it.id == ov.selectedSeasonId }.takeIf { it >= 0 } ?: 0
        } ?: 0
    val targetEpisodeIndex =
        overview?.let { ov ->
            ov.episodes.indexOfFirst { it.id == ov.focusEpisodeId }.takeIf { it >= 0 } ?: 0
        } ?: 0
    val errorHeaderOffset = if (overview != null && state.error != null) 1 else 0
    val seasonListState =
        remember(state.seriesId, overview?.id) {
            LazyListState(firstVisibleItemIndex = selectedSeasonIndex)
        }
    val episodeListState =
        remember(state.seriesId, overview?.id, overview?.selectedSeasonId) {
            LazyListState(firstVisibleItemIndex = targetEpisodeIndex + errorHeaderOffset)
        }
    val initialEpisodeFocus = remember(state.seriesId) { FocusRequester() }
    val selectedSeasonFocus = remember(state.seriesId) { FocusRequester() }
    val seasonRowFocus = remember(state.seriesId) { FocusRequester() }
    val episodeListFocus = remember(state.seriesId) { FocusRequester() }
    val resetTracksFocus = remember(state.seriesId) { FocusRequester() }
    val seasonFocusMemory = remember(state.seriesId) { SeriesFocusTarget() }
    val episodeFocusMemory = remember(state.seriesId, overview?.selectedSeasonId) { SeriesFocusTarget() }
    val hasSavedTracks = overview?.savedTrackPreference.hasSavedTracks()
    val hasSeasons = overview?.seasons?.isNotEmpty() == true
    val hasEpisodes = overview?.episodes?.isNotEmpty() == true
    var resetTracksHadFocus by remember(state.seriesId) { mutableStateOf(false) }
    val currentHasSavedTracks = rememberUpdatedState(hasSavedTracks)
    var hasFocusedInitial by remember(state.seriesId) { mutableStateOf(false) }
    var lastAppliedTargetKey by remember(state.seriesId) {
        mutableStateOf<Triple<String, String?, String?>?>(null)
    }

    LaunchedEffect(hasSavedTracks) {
        if (hasSavedTracks || !resetTracksHadFocus) return@LaunchedEffect
        resetTracksHadFocus = false
        when {
            hasSeasons -> {
                if (seasonFocusMemory.lastFocused?.requestFocusSafely() == true) return@LaunchedEffect
                if (seasonRowFocus.restoreFocusedChildSafely()) return@LaunchedEffect
                withFrameNanos {}
                if (seasonFocusMemory.lastFocused?.requestFocusSafely() == true) return@LaunchedEffect
                if (seasonRowFocus.restoreFocusedChildSafely()) return@LaunchedEffect
                if (seasonRowFocus.requestFocusSafely()) return@LaunchedEffect
                val seasonVisible =
                    seasonListState.layoutInfo.visibleItemsInfo.any { it.index == selectedSeasonIndex }
                if (!seasonVisible) {
                    seasonListState.scrollToItem(selectedSeasonIndex)
                }
                withFrameNanos {}
                if (!seasonRowFocus.requestFocusSafely()) {
                    selectedSeasonFocus.requestFocusSafely()
                }
            }

            hasEpisodes -> {
                if (episodeFocusMemory.lastFocused?.requestFocusSafely() == true) return@LaunchedEffect
                if (episodeListFocus.restoreFocusedChildSafely()) return@LaunchedEffect
                withFrameNanos {}
                if (episodeFocusMemory.lastFocused?.requestFocusSafely() == true) return@LaunchedEffect
                if (episodeListFocus.restoreFocusedChildSafely()) return@LaunchedEffect
                if (episodeListFocus.requestFocusSafely()) return@LaunchedEffect
                val episodeListIndex = targetEpisodeIndex + errorHeaderOffset
                val episodeVisible =
                    episodeListState.layoutInfo.visibleItemsInfo.any { it.index == episodeListIndex }
                if (!episodeVisible) {
                    episodeListState.scrollToItem(episodeListIndex)
                }
                withFrameNanos {}
                if (!episodeListFocus.requestFocusSafely()) {
                    initialEpisodeFocus.requestFocusSafely()
                }
            }
        }
    }

    LaunchedEffect(overview?.id, overview?.selectedSeasonId, overview?.focusEpisodeId) {
        val loaded = overview ?: return@LaunchedEffect
        val targetKey = Triple(loaded.id, loaded.selectedSeasonId, loaded.focusEpisodeId)
        if (targetKey == lastAppliedTargetKey) return@LaunchedEffect
        if (hasFocusedInitial && loaded.focusEpisodeId == null) return@LaunchedEffect
        hasFocusedInitial = true
        lastAppliedTargetKey = targetKey

        val seasonVisible = seasonListState.layoutInfo.visibleItemsInfo.any { it.index == selectedSeasonIndex }
        if (
            loaded.seasons.isNotEmpty() &&
            !seasonVisible &&
            seasonListState.firstVisibleItemIndex != selectedSeasonIndex
        ) {
            seasonListState.scrollToItem(selectedSeasonIndex)
        }
        val episodeListIndex = targetEpisodeIndex + errorHeaderOffset
        if (
            loaded.episodes.isNotEmpty() &&
            !state.isLoadingSeason &&
            episodeListState.firstVisibleItemIndex != episodeListIndex
        ) {
            episodeListState.scrollToItem(episodeListIndex)
        }
        val target =
            when {
                loaded.episodes.isNotEmpty() -> initialEpisodeFocus
                loaded.seasons.isNotEmpty() -> selectedSeasonFocus
                loaded.savedTrackPreference.hasSavedTracks() -> resetTracksFocus
                else -> null
            } ?: return@LaunchedEffect
        if (!target.requestFocusSafely()) {
            withFrameNanos {}
            if (!target.requestFocusSafely()) {
                withFrameNanos {}
                target.requestFocusSafely()
            }
        }
    }

    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .background(colors.background),
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.30f),
        ) {
            TvBackdropScrim(
                backdropUrl = overview?.backdropUrl,
                contentDescription = heroTitle,
                modifier = Modifier.fillMaxSize(),
            )
            Column(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(start = 56.dp, end = 56.dp, top = 24.dp, bottom = 18.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = heroTitle,
                        style = MaterialTheme.typography.headlineMedium,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (hasSavedTracks && overview != null) {
                        val resetTracksModifier =
                            remember(
                                resetTracksFocus,
                                seasonFocusMemory,
                                episodeFocusMemory,
                                seasonRowFocus,
                                episodeListFocus,
                                hasSeasons,
                                hasEpisodes,
                            ) {
                                Modifier
                                    .focusRequester(resetTracksFocus)
                                    .onFocusChanged { focusState ->
                                        if (focusState.hasFocus) {
                                            resetTracksHadFocus = true
                                        } else if (currentHasSavedTracks.value) {
                                            resetTracksHadFocus = false
                                        }
                                    }.focusProperties {
                                        up = FocusRequester.Cancel
                                        left = FocusRequester.Cancel
                                        right = FocusRequester.Cancel
                                        down =
                                            when {
                                                hasSeasons -> {
                                                    val savedKey = seasonFocusMemory.lastFocusedKey
                                                    val savedVisible =
                                                        savedKey != null &&
                                                            seasonListState.layoutInfo.visibleItemsInfo.any {
                                                                it.key == savedKey
                                                            }
                                                    if (savedVisible) {
                                                        seasonFocusMemory.lastFocused ?: seasonRowFocus
                                                    } else {
                                                        seasonRowFocus
                                                    }
                                                }

                                                hasEpisodes -> {
                                                    val savedKey = episodeFocusMemory.lastFocusedKey
                                                    val savedVisible =
                                                        savedKey != null &&
                                                            episodeListState.layoutInfo.visibleItemsInfo.any {
                                                                it.key == savedKey
                                                            }
                                                    if (savedVisible) {
                                                        episodeFocusMemory.lastFocused ?: episodeListFocus
                                                    } else {
                                                        episodeListFocus
                                                    }
                                                }

                                                else -> FocusRequester.Cancel
                                            }
                                    }
                            }
                        TvFilterChip(
                            label = stringResource(R.string.series_reset_saved_tracks),
                            selected = false,
                            leadingIcon = ButterfinIcons.Replay,
                            onClick = {
                                when {
                                    hasSeasons -> {
                                        if (seasonFocusMemory.lastFocused?.requestFocusSafely() != true &&
                                            !seasonRowFocus.restoreFocusedChildSafely()
                                        ) {
                                            seasonRowFocus.requestFocusSafely()
                                        }
                                    }

                                    hasEpisodes -> {
                                        if (episodeFocusMemory.lastFocused?.requestFocusSafely() != true &&
                                            !episodeListFocus.restoreFocusedChildSafely()
                                        ) {
                                            episodeListFocus.requestFocusSafely()
                                        }
                                    }
                                }
                                dispatch(AppEvent.ClearSeriesTrackPreference(overview.id))
                            },
                            modifier = resetTracksModifier,
                        )
                    }
                }
                if (overview != null) {
                    ItemMetadataLine(
                        metadata = overview.metadata,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.accent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val description = overview?.overview
                if (!description.isNullOrBlank()) {
                    Text(
                        text = description,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.82f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        if (overview != null && overview.seasons.isNotEmpty()) {
            val seasonChipModifier =
                remember(hasSavedTracks, resetTracksFocus) {
                    Modifier.focusProperties {
                        up = if (hasSavedTracks) resetTracksFocus else FocusRequester.Cancel
                    }
                }
            val selectedSeasonModifier =
                remember(selectedSeasonFocus, hasSavedTracks, resetTracksFocus) {
                    Modifier
                        .focusRequester(selectedSeasonFocus)
                        .focusProperties {
                            up = if (hasSavedTracks) resetTracksFocus else FocusRequester.Cancel
                        }
                }
            LazyRow(
                state = seasonListState,
                modifier =
                    Modifier
                        .focusRequester(seasonRowFocus)
                        .focusRestorer(selectedSeasonFocus)
                        .focusGroup(),
                contentPadding = PaddingValues(horizontal = 56.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                itemsIndexed(
                    items = overview.seasons,
                    key = { _, season -> season.id },
                    contentType = { _, _ -> "season-chip" },
                ) { index, season ->
                    val itemFocus = remember(season.id) { FocusRequester() }
                    val baseModifier = if (index == selectedSeasonIndex) selectedSeasonModifier else seasonChipModifier
                    val itemModifier =
                        remember(itemFocus, baseModifier, seasonFocusMemory) {
                            baseModifier
                                .focusRequester(itemFocus)
                                .onFocusChanged { focusState ->
                                    if (focusState.isFocused) {
                                        seasonFocusMemory.lastFocusedKey = season.id
                                        seasonFocusMemory.lastFocused = itemFocus
                                    }
                                }
                        }
                    TvFilterChip(
                        label = season.name,
                        selected = season.id == overview.selectedSeasonId,
                        onClick = { dispatch(AppEvent.SelectSeason(overview.id, season.id)) },
                        modifier = itemModifier,
                    )
                }
            }
        }

        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .weight(1f),
        ) {
            when {
                (state.isLoading && overview == null) || state.isLoadingSeason -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = colors.accent)
                    }
                }

                overview == null && state.error != null -> {
                    Box(
                        modifier =
                            Modifier
                                .fillMaxSize()
                                .padding(horizontal = 56.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = state.error,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }

                overview != null && overview.episodes.isEmpty() -> {
                    Box(
                        modifier =
                            Modifier
                                .fillMaxSize()
                                .padding(horizontal = 56.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = state.error ?: stringResource(R.string.series_no_episodes_season),
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (state.error != null) MaterialTheme.colorScheme.error else colors.mutedText,
                        )
                    }
                }

                overview != null -> {
                    val initialEpisodeModifier =
                        remember(initialEpisodeFocus) {
                            Modifier.focusRequester(initialEpisodeFocus)
                        }
                    val firstEpisodeUpModifier =
                        remember(hasSeasons, hasSavedTracks, resetTracksFocus) {
                            if (!hasSeasons) {
                                Modifier.focusProperties {
                                    up = if (hasSavedTracks) resetTracksFocus else FocusRequester.Cancel
                                }
                            } else {
                                Modifier
                            }
                        }
                    val initialFirstEpisodeModifier =
                        remember(initialEpisodeModifier, firstEpisodeUpModifier) {
                            initialEpisodeModifier.then(firstEpisodeUpModifier)
                        }
                    ProvideTvPivotScroll(parentFraction = 0.22f) {
                        LazyColumn(
                            state = episodeListState,
                            modifier =
                                Modifier
                                    .fillMaxSize()
                                    .focusRequester(episodeListFocus)
                                    .focusRestorer()
                                    .focusGroup(),
                            contentPadding =
                                PaddingValues(
                                    start = 56.dp,
                                    end = 56.dp,
                                    top = 8.dp,
                                    bottom = 48.dp,
                                ),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            if (state.error != null) {
                                item(key = "season-error", contentType = "season-error") {
                                    Text(
                                        text = state.error,
                                        color = MaterialTheme.colorScheme.error,
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                }
                            }
                            itemsIndexed(
                                items = overview.episodes,
                                key = { _, ep -> ep.id },
                                contentType = { _, _ -> "episode" },
                            ) { index, ep ->
                                val itemFocus = remember(ep.id) { FocusRequester() }
                                val baseModifier =
                                    when {
                                        index == targetEpisodeIndex && index == 0 -> initialFirstEpisodeModifier
                                        index == targetEpisodeIndex -> initialEpisodeModifier
                                        index == 0 -> firstEpisodeUpModifier
                                        else -> Modifier
                                    }
                                val itemModifier =
                                    remember(itemFocus, baseModifier, episodeFocusMemory) {
                                        baseModifier
                                            .focusRequester(itemFocus)
                                            .onFocusChanged { focusState ->
                                                if (focusState.isFocused) {
                                                    episodeFocusMemory.lastFocusedKey = ep.id
                                                    episodeFocusMemory.lastFocused = itemFocus
                                                }
                                            }
                                    }
                                TvEpisodeRow(
                                    episode = ep,
                                    highlighted = selectedItemId == ep.id,
                                    onClick = { dispatch(AppEvent.PlayItem(ep.id, true)) },
                                    onLongClick = { anchor ->
                                        dispatch(AppEvent.EpisodeLongPress(overview.id, ep, anchor))
                                    },
                                    modifier = itemModifier,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TvEpisodeRow(
    episode: EpisodeItem,
    onClick: () -> Unit,
    onLongClick: (AnchorBounds?) -> Unit,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
) {
    val colors = ButterfinTheme.colors
    val anchorRef = remember { AnchorBoundsRef() }
    val longPressKeyHandler = remember { TvLongPressKeyHandler() }
    val accentBorder =
        remember(colors.accent) {
            Border(BorderStroke(2.dp, colors.accent))
        }
    Card(
        onClick = onClick,
        onLongClick = { onLongClick(anchorRef.snapshot()) },
        colors = CardDefaults.colors(containerColor = colors.railSurface),
        scale = CardDefaults.scale(focusedScale = 1.0f),
        border =
            CardDefaults.border(
                border = if (highlighted) accentBorder else Border.None,
                focusedBorder = accentBorder,
            ),
        glow = CardDefaults.glow(),
        modifier =
            modifier
                .fillMaxWidth()
                .captureAnchorBounds(anchorRef)
                .onPreviewKeyEvent { keyEvent ->
                    longPressKeyHandler.handle(keyEvent) {
                        onLongClick(anchorRef.snapshot())
                    }
                },
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
            verticalAlignment = Alignment.CenterVertically,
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
                        .width(216.dp)
                        .height(122.dp)
                        .clip(EPISODE_THUMBNAIL_SHAPE),
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = episodeLabelText(episode.seasonNumber, episode.episodeNumber),
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.accent,
                    maxLines = 1,
                )
                Text(
                    text = episode.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val hasMeta = hasItemMetadata(episode.metadata)
                val progressStatus = episodeProgressStatusText(episode)
                if (progressStatus != null && hasMeta) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = progressStatus,
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.accent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = stringResource(R.string.metadata_separator),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.mutedText,
                            maxLines = 1,
                        )
                        ItemMetadataLine(
                            metadata = episode.metadata,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.mutedText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                    }
                } else if (progressStatus != null) {
                    Text(
                        text = progressStatus,
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.accent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                } else if (hasMeta) {
                    ItemMetadataLine(
                        metadata = episode.metadata,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.mutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val description = episode.overview
                if (!description.isNullOrBlank()) {
                    Text(
                        text = description,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.78f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

private class SeriesFocusTarget {
    var lastFocusedKey: String? = null
    var lastFocused: FocusRequester? = null
}

private fun FocusRequester.restoreFocusedChildSafely(): Boolean =
    try {
        restoreFocusedChild()
    } catch (_: IllegalStateException) {
        false
    }
