package dev.butterfin.app.ui.tv

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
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
import dev.butterfin.app.ui.shared.AnchorBoundsRef
import dev.butterfin.app.ui.shared.ButterfinTheme
import dev.butterfin.app.ui.shared.MediaThumbnailBox
import dev.butterfin.app.ui.shared.captureAnchorBounds
import dev.butterfin.app.ui.shared.episodeLabelText
import dev.butterfin.app.ui.shared.episodeProgressStatusText
import dev.butterfin.app.ui.shared.metadataLineText
import dev.butterfin.app.ui.shared.remainingMinutesBadgeText
import dev.butterfin.app.ui.shared.requestFocusSafely
import uniffi.butterfin_core.EpisodeItem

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
    val selectedSeasonIndex = overview?.let { ov ->
        ov.seasons.indexOfFirst { it.id == ov.selectedSeasonId }.takeIf { it >= 0 } ?: 0
    } ?: 0
    val targetEpisodeIndex = overview?.let { ov ->
        ov.episodes.indexOfFirst { it.id == ov.focusEpisodeId }.takeIf { it >= 0 } ?: 0
    } ?: 0
    val errorHeaderOffset = if (overview != null && state.error != null) 1 else 0
    val seasonListState = remember(state.seriesId, overview?.id) {
        LazyListState(firstVisibleItemIndex = selectedSeasonIndex)
    }
    val episodeListState = remember(state.seriesId, overview?.id, overview?.selectedSeasonId) {
        LazyListState(firstVisibleItemIndex = targetEpisodeIndex + errorHeaderOffset)
    }
    val initialEpisodeFocus = remember(state.seriesId) { FocusRequester() }
    val selectedSeasonFocus = remember(state.seriesId) { FocusRequester() }
    val backFocus = remember(state.seriesId) { FocusRequester() }
    var hasFocusedInitial by remember(state.seriesId) { mutableStateOf(false) }
    var lastAppliedTargetKey by remember(state.seriesId) {
        mutableStateOf<Triple<String, String?, String?>?>(null)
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
        val target = when {
            loaded.episodes.isNotEmpty() -> initialEpisodeFocus
            loaded.seasons.isNotEmpty() -> selectedSeasonFocus
            else -> backFocus
        }
        if (!target.requestFocusSafely()) {
            withFrameNanos {}
            if (!target.requestFocusSafely()) {
                withFrameNanos {}
                target.requestFocusSafely()
            }
        }
    }

    LaunchedEffect(state.seriesId, overview == null, state.isLoading) {
        if (overview == null && !state.isLoading) {
            backFocus.requestFocusSafely()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.30f),
        ) {
            TvBackdropScrim(
                backdropUrl = overview?.backdropUrl,
                contentDescription = heroTitle,
                modifier = Modifier.fillMaxSize(),
            )
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = 48.dp, end = 56.dp, top = 20.dp, bottom = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.Top,
            ) {
                TvBackButton(
                    onClick = { dispatch(AppEvent.NavigateBack) },
                    modifier = Modifier.focusRequester(backFocus),
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = heroTitle,
                        style = MaterialTheme.typography.headlineMedium,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val metaLine = overview?.let { metadataLineText(it.metadata) }
                    if (!metaLine.isNullOrBlank()) {
                        Text(
                            text = metaLine,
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
        }

        if (overview != null && overview.seasons.isNotEmpty()) {
            val seasonChipModifier = remember(backFocus) {
                Modifier.focusProperties { up = backFocus }
            }
            val selectedSeasonModifier = remember(backFocus, selectedSeasonFocus) {
                Modifier
                    .focusRequester(selectedSeasonFocus)
                    .focusProperties { up = backFocus }
            }
            LazyRow(
                state = seasonListState,
                modifier = Modifier.focusRestorer(selectedSeasonFocus),
                contentPadding = PaddingValues(horizontal = 56.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                itemsIndexed(
                    items = overview.seasons,
                    key = { _, season -> season.id },
                    contentType = { _, _ -> "season-chip" },
                ) { index, season ->
                    TvFilterChip(
                        label = season.name,
                        selected = season.id == overview.selectedSeasonId,
                        onClick = { dispatch(AppEvent.SelectSeason(overview.id, season.id)) },
                        modifier = if (index == selectedSeasonIndex) selectedSeasonModifier else seasonChipModifier,
                    )
                }
            }
        }

        Box(
            modifier = Modifier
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
                        modifier = Modifier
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
                        modifier = Modifier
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
                    val initialEpisodeModifier = remember(initialEpisodeFocus) {
                        Modifier.focusRequester(initialEpisodeFocus)
                    }
                    ProvideTvPivotScroll(parentFraction = 0.22f) {
                        LazyColumn(
                            state = episodeListState,
                            modifier = Modifier
                                .fillMaxSize()
                                .focusRestorer(),
                            contentPadding = PaddingValues(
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
                                TvEpisodeRow(
                                    episode = ep,
                                    highlighted = selectedItemId == ep.id,
                                    onClick = { dispatch(AppEvent.PlayItem(ep.id, true)) },
                                    onLongClick = { anchor ->
                                        dispatch(AppEvent.EpisodeLongPress(overview.id, ep, anchor))
                                    },
                                    modifier = if (index == targetEpisodeIndex) {
                                        initialEpisodeModifier
                                    } else {
                                        Modifier
                                    },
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
    val accentBorder = remember(colors.accent) {
        Border(BorderStroke(2.dp, colors.accent))
    }
    Card(
        onClick = onClick,
        onLongClick = { onLongClick(anchorRef.snapshot()) },
        colors = CardDefaults.colors(containerColor = colors.railSurface),
        scale = CardDefaults.scale(focusedScale = 1.02f),
        border = CardDefaults.border(
            border = if (highlighted) accentBorder else Border.None,
            focusedBorder = accentBorder,
        ),
        glow = CardDefaults.glow(),
        modifier = modifier
            .fillMaxWidth()
            .captureAnchorBounds(anchorRef),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MediaThumbnailBox(
                imageUrl = episode.imageUrl,
                contentDescription = episode.title,
                isPlayed = episode.isPlayed,
                isFavorite = episode.isFavorite,
                remainingBadge = remainingMinutesBadgeText(episode.remainingMinutes),
                progressFraction = episode.progressFraction,
                progressBarHeight = 5.dp,
                modifier = Modifier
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
                val metaLine = metadataLineText(episode.metadata)
                val progressStatus = episodeProgressStatusText(episode)
                if (progressStatus != null && !metaLine.isNullOrBlank()) {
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
                        Text(
                            text = metaLine,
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
                } else if (!metaLine.isNullOrBlank()) {
                    Text(
                        text = metaLine,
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
