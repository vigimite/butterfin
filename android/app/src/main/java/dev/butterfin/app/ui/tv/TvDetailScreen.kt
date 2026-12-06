package dev.butterfin.app.ui.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.butterfin.app.R
import dev.butterfin.app.state.AppEvent
import dev.butterfin.app.state.DetailState
import dev.butterfin.app.ui.shared.ButterfinTheme
import dev.butterfin.app.ui.shared.MediaThumbnailBox
import dev.butterfin.app.ui.shared.itemSubtitleText
import dev.butterfin.app.ui.shared.metadataLineText
import dev.butterfin.app.ui.shared.playActionLabel
import dev.butterfin.app.ui.shared.requestFocusSafely
import uniffi.butterfin_core.MediaKind

private val DETAIL_POSTER_SHAPE = RoundedCornerShape(12.dp)

@Composable
internal fun TvDetailScreen(
    state: DetailState,
    dispatch: (AppEvent) -> Unit,
) {
    val colors = ButterfinTheme.colors
    val detail = state.detail
    val primaryFocus = remember(state.itemId) { FocusRequester() }
    val backFocus = remember(state.itemId) { FocusRequester() }
    val confirmKeyGuard = rememberConfirmKeyGuard(state.itemId)

    LaunchedEffect(detail?.id) {
        if (detail != null) {
            primaryFocus.requestFocusSafely()
        }
    }

    LaunchedEffect(state.itemId, detail == null, state.isLoading) {
        if (detail == null && !state.isLoading) {
            backFocus.requestFocusSafely()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .confirmKeyGuard(confirmKeyGuard),
    ) {
        if (detail != null) {
            TvBackdropScrim(
                backdropUrl = detail.backdropUrl ?: detail.posterUrl,
                contentDescription = detail.title,
                modifier = Modifier.fillMaxSize(),
            )

            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = 58.dp, end = 58.dp, top = 76.dp, bottom = 44.dp),
                horizontalArrangement = Arrangement.spacedBy(32.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (detail.posterUrl != null) {
                    MediaThumbnailBox(
                        imageUrl = detail.posterUrl,
                        contentDescription = detail.title,
                        isPlayed = detail.isPlayed,
                        isFavorite = detail.isFavorite,
                        crossfadeMs = 200,
                        modifier = Modifier
                            .width(200.dp)
                            .height(300.dp)
                            .clip(DETAIL_POSTER_SHAPE),
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = detail.title,
                        style = MaterialTheme.typography.headlineLarge,
                        color = Color.White,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val subtitle = itemSubtitleText(detail.subtitle, includeYear = detail.metadata.year == null)
                    if (!subtitle.isNullOrBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White.copy(alpha = 0.85f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    val metaLine = metadataLineText(detail.metadata)
                    if (!metaLine.isNullOrBlank()) {
                        Text(
                            text = metaLine,
                            style = MaterialTheme.typography.bodyLarge,
                            color = colors.accent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    val overview = detail.overview
                    if (!overview.isNullOrBlank()) {
                        Text(
                            text = overview,
                            style = MaterialTheme.typography.bodyLarge,
                            color = Color.White.copy(alpha = 0.84f),
                            maxLines = 6,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (state.error != null) {
                        Text(
                            text = state.error,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }

                    Spacer(Modifier.height(6.dp))

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        TvActionButton(
                            label = playActionLabel(detail.resumePositionMs),
                            onClick = { dispatch(AppEvent.PlayItem(detail.id, true)) },
                            primary = true,
                            modifier = Modifier
                                .focusRequester(primaryFocus)
                                .focusProperties { up = backFocus },
                        )

                        if (detail.canStartOver) {
                            TvActionButton(
                                label = stringResource(R.string.action_start_over),
                                onClick = { dispatch(AppEvent.PlayItem(detail.id, false)) },
                            )
                        }

                        when (detail.kind) {
                            MediaKind.SERIES -> {
                                TvActionButton(
                                    label = stringResource(R.string.action_episodes),
                                    onClick = { dispatch(AppEvent.OpenSeries(detail.id, detail.title)) },
                                )
                            }

                            MediaKind.EPISODE -> {
                                val seriesId = detail.seriesId
                                if (seriesId != null) {
                                    val seriesName = detail.seriesName ?: stringResource(R.string.series_fallback_title)
                                    TvActionButton(
                                        label = stringResource(R.string.action_go_to_series, seriesName),
                                        onClick = { dispatch(AppEvent.OpenSeries(seriesId, detail.seriesName)) },
                                    )
                                }
                            }

                            MediaKind.MOVIE,
                            MediaKind.OTHER -> Unit
                        }

                        TvActionButton(
                            label = stringResource(
                                if (detail.isPlayed) R.string.action_mark_unwatched else R.string.action_mark_watched,
                            ),
                            onClick = { dispatch(AppEvent.TogglePlayed(detail.id, !detail.isPlayed)) },
                            enabled = !state.isUpdatingPlayed,
                        )

                        TvActionButton(
                            label = stringResource(
                                if (detail.isFavorite) R.string.action_remove_favorite else R.string.action_add_favorite,
                            ),
                            onClick = { dispatch(AppEvent.ToggleFavorite(detail.id, !detail.isFavorite)) },
                            enabled = !state.isUpdatingFavorite,
                        )
                    }
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 58.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                val hint = state.titleHint
                if (!hint.isNullOrBlank()) {
                    Text(
                        text = hint,
                        style = MaterialTheme.typography.headlineMedium,
                        color = Color.White,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                when {
                    state.isLoading -> {
                        CircularProgressIndicator(color = colors.accent)
                    }

                    state.error != null -> {
                        Text(
                            text = state.error,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }

                    else -> {
                        Text(
                            text = stringResource(R.string.detail_unavailable),
                            style = MaterialTheme.typography.bodyLarge,
                            color = colors.mutedText,
                        )
                    }
                }
            }
        }

        TvBackButton(
            onClick = { dispatch(AppEvent.NavigateBack) },
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = 48.dp, top = 24.dp)
                .focusRequester(backFocus)
                .focusProperties {
                    if (detail != null) {
                        down = primaryFocus
                    }
                },
        )
    }
}
