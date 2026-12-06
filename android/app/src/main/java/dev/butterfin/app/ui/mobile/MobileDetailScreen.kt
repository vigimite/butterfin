package dev.butterfin.app.ui.mobile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.butterfin.app.R
import dev.butterfin.app.state.AppEvent
import dev.butterfin.app.state.DetailState
import dev.butterfin.app.ui.shared.ButterfinTheme
import dev.butterfin.app.ui.shared.MediaThumbnailBox
import dev.butterfin.app.ui.shared.itemSubtitleText
import dev.butterfin.app.ui.shared.metadataLineText
import dev.butterfin.app.ui.shared.playActionLabel
import uniffi.butterfin_core.MediaKind

private val DETAIL_POSTER_SHAPE = RoundedCornerShape(8.dp)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MobileDetailScreen(
    detailState: DetailState,
    isOpeningPlayback: Boolean,
    transientError: String?,
    dispatch: (AppEvent) -> Unit,
) {
    val colors = ButterfinTheme.colors
    val barTitle = detailState.detail?.title
        ?: detailState.titleHint
        ?: stringResource(R.string.detail_fallback_title)

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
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
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            val detail = detailState.detail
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
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(24.dp),
                    )
                }

                else -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(bottom = 32.dp),
                    ) {
                        if (detail.backdropUrl != null) {
                            MediaThumbnailBox(
                                imageUrl = detail.backdropUrl,
                                contentDescription = detail.title,
                                isPlayed = detail.isPlayed,
                                isFavorite = detail.isFavorite,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(16f / 9f),
                            )
                        }

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                if (detail.backdropUrl == null && detail.posterUrl != null) {
                                    MediaThumbnailBox(
                                        imageUrl = detail.posterUrl,
                                        contentDescription = detail.title,
                                        isPlayed = detail.isPlayed,
                                        isFavorite = detail.isFavorite,
                                        modifier = Modifier
                                            .width(104.dp)
                                            .aspectRatio(2f / 3f)
                                            .clip(DETAIL_POSTER_SHAPE),
                                    )
                                }

                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Text(
                                        text = detail.title,
                                        style = MaterialTheme.typography.headlineSmall,
                                    )
                                    val subtitle = itemSubtitleText(detail.subtitle, includeYear = detail.metadata.year == null)
                                    if (!subtitle.isNullOrBlank()) {
                                        Text(
                                            text = subtitle,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = colors.accent,
                                        )
                                    }
                                    val metaLine = metadataLineText(detail.metadata)
                                    if (!metaLine.isNullOrBlank()) {
                                        Text(
                                            text = metaLine,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.mutedText,
                                        )
                                    }
                                }
                            }

                            val error = detailState.error ?: transientError
                            if (error != null) {
                                Text(
                                    text = error,
                                    color = MaterialTheme.colorScheme.error,
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }

                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = { dispatch(AppEvent.PlayItem(detail.id, true)) },
                                    enabled = !isOpeningPlayback,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(playActionLabel(detail.resumePositionMs))
                                }

                                if (detail.canStartOver) {
                                    FilledTonalButton(
                                        onClick = { dispatch(AppEvent.PlayItem(detail.id, false)) },
                                        enabled = !isOpeningPlayback,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Text(stringResource(R.string.action_start_over))
                                    }
                                }

                                when (detail.kind) {
                                    MediaKind.SERIES -> {
                                        FilledTonalButton(
                                            onClick = { dispatch(AppEvent.OpenSeries(detail.id, detail.title)) },
                                            modifier = Modifier.fillMaxWidth(),
                                        ) {
                                            Text(stringResource(R.string.action_episodes))
                                        }
                                    }

                                    MediaKind.EPISODE -> {
                                        val seriesId = detail.seriesId
                                        if (seriesId != null) {
                                            val seriesName = detail.seriesName
                                                ?: stringResource(R.string.series_fallback_title)
                                            FilledTonalButton(
                                                onClick = { dispatch(AppEvent.OpenSeries(seriesId, detail.seriesName)) },
                                                modifier = Modifier.fillMaxWidth(),
                                            ) {
                                                Text(stringResource(R.string.action_go_to_series, seriesName))
                                            }
                                        }
                                    }

                                    MediaKind.MOVIE,
                                    MediaKind.OTHER -> Unit
                                }

                                OutlinedButton(
                                    onClick = { dispatch(AppEvent.TogglePlayed(detail.id, !detail.isPlayed)) },
                                    enabled = !detailState.isUpdatingPlayed,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(
                                        stringResource(
                                            if (detail.isPlayed) {
                                                R.string.action_mark_unwatched
                                            } else {
                                                R.string.action_mark_watched
                                            },
                                        ),
                                    )
                                }

                                OutlinedButton(
                                    onClick = { dispatch(AppEvent.ToggleFavorite(detail.id, !detail.isFavorite)) },
                                    enabled = !detailState.isUpdatingFavorite,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(
                                        stringResource(
                                            if (detail.isFavorite) {
                                                R.string.action_remove_favorite
                                            } else {
                                                R.string.action_add_favorite
                                            },
                                        ),
                                    )
                                }
                            }

                            val overview = detail.overview
                            if (!overview.isNullOrBlank()) {
                                Text(
                                    text = overview,
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                        }
                    }
                }
            }

            if (isOpeningPlayback || detailState.isUpdatingPlayed || detailState.isUpdatingFavorite) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth(),
                    color = colors.accent,
                    trackColor = colors.railSurface,
                )
            }
        }
    }
}
