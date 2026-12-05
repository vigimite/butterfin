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
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.butterfin.app.state.AppEvent
import dev.butterfin.app.state.DetailState
import dev.butterfin.app.ui.shared.ButterfinTheme
import dev.butterfin.app.ui.shared.MediaArtwork
import dev.butterfin.app.ui.shared.requestFocusSafely
import uniffi.butterfin_core.MediaKind

@Composable
internal fun TvDetailScreen(
    state: DetailState,
    dispatch: (AppEvent) -> Unit,
) {
    val colors = ButterfinTheme.colors
    val detail = state.detail
    val primaryFocus = remember(state.itemId) { FocusRequester() }
    val errorBackFocus = remember(state.itemId) { FocusRequester() }

    LaunchedEffect(detail?.id) {
        if (detail != null) {
            primaryFocus.requestFocusSafely()
        }
    }

    LaunchedEffect(state.itemId, state.error, detail == null, state.isLoading) {
        if (detail == null && !state.isLoading) {
            errorBackFocus.requestFocusSafely()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background),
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
                    .padding(horizontal = 58.dp, vertical = 44.dp),
                horizontalArrangement = Arrangement.spacedBy(32.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (detail.posterUrl != null) {
                    MediaArtwork(
                        url = detail.posterUrl,
                        contentDescription = detail.title,
                        crossfadeMs = 200,
                        modifier = Modifier
                            .width(200.dp)
                            .height(300.dp)
                            .clip(RoundedCornerShape(12.dp)),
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
                    val subtitle = detail.subtitle
                    if (!subtitle.isNullOrBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White.copy(alpha = 0.85f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    val metaLine = detail.metaLine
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
                            label = detail.primaryActionLabel,
                            onClick = { dispatch(AppEvent.PlayItem(detail.id, true)) },
                            primary = true,
                            modifier = Modifier.focusRequester(primaryFocus),
                        )

                        if (detail.canStartOver) {
                            TvActionButton(
                                label = "Start Over",
                                onClick = { dispatch(AppEvent.PlayItem(detail.id, false)) },
                            )
                        }

                        when (detail.kind) {
                            MediaKind.SERIES -> {
                                TvActionButton(
                                    label = "Episodes",
                                    onClick = { dispatch(AppEvent.OpenSeries(detail.id, detail.title)) },
                                )
                            }

                            MediaKind.EPISODE -> {
                                val seriesId = detail.seriesId
                                if (seriesId != null) {
                                    TvActionButton(
                                        label = "Go to ${detail.seriesName ?: "Series"}",
                                        onClick = { dispatch(AppEvent.OpenSeries(seriesId, detail.seriesName)) },
                                    )
                                }
                            }

                            MediaKind.MOVIE,
                            MediaKind.OTHER -> Unit
                        }

                        TvActionButton(
                            label = if (detail.isPlayed) "Mark Unwatched" else "Mark Watched",
                            onClick = { dispatch(AppEvent.TogglePlayed(detail.id, !detail.isPlayed)) },
                            enabled = !state.isUpdatingPlayed,
                        )

                        TvActionButton(
                            label = "Back",
                            onClick = { dispatch(AppEvent.NavigateBack) },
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
                            text = "Item details unavailable.",
                            style = MaterialTheme.typography.bodyLarge,
                            color = colors.mutedText,
                        )
                    }
                }
                TvActionButton(
                    label = "Back",
                    onClick = { dispatch(AppEvent.NavigateBack) },
                    modifier = Modifier.focusRequester(errorBackFocus),
                )
            }
        }
    }
}
