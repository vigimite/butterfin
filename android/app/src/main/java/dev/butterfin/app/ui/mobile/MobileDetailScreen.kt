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
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.butterfin.app.state.AppEvent
import dev.butterfin.app.state.DetailState
import dev.butterfin.app.ui.shared.ButterfinTheme
import dev.butterfin.app.ui.shared.MediaArtwork
import uniffi.butterfin_core.MediaKind

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MobileDetailScreen(
    detailState: DetailState,
    isOpeningPlayback: Boolean,
    transientError: String?,
    dispatch: (AppEvent) -> Unit,
) {
    val colors = ButterfinTheme.colors
    val barTitle = detailState.detail?.title ?: detailState.titleHint ?: "Details"

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                navigationIcon = {
                    TextButton(onClick = { dispatch(AppEvent.NavigateBack) }) {
                        Text("Back")
                    }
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
                        text = detailState.error ?: "Unable to load item details.",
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
                            MediaArtwork(
                                url = detail.backdropUrl,
                                contentDescription = detail.title,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(16f / 9f),
                                crossfadeMs = 0,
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
                                    MediaArtwork(
                                        url = detail.posterUrl,
                                        contentDescription = detail.title,
                                        modifier = Modifier
                                            .width(104.dp)
                                            .aspectRatio(2f / 3f)
                                            .clip(RoundedCornerShape(8.dp)),
                                        crossfadeMs = 0,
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
                                    val subtitle = detail.subtitle
                                    if (!subtitle.isNullOrBlank()) {
                                        Text(
                                            text = subtitle,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = colors.accent,
                                        )
                                    }
                                    val metaLine = detail.metaLine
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
                                    Text(detail.primaryActionLabel)
                                }

                                if (detail.canStartOver) {
                                    FilledTonalButton(
                                        onClick = { dispatch(AppEvent.PlayItem(detail.id, false)) },
                                        enabled = !isOpeningPlayback,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Text("Start Over")
                                    }
                                }

                                when (detail.kind) {
                                    MediaKind.SERIES -> {
                                        FilledTonalButton(
                                            onClick = { dispatch(AppEvent.OpenSeries(detail.id, detail.title)) },
                                            modifier = Modifier.fillMaxWidth(),
                                        ) {
                                            Text("Episodes")
                                        }
                                    }

                                    MediaKind.EPISODE -> {
                                        val seriesId = detail.seriesId
                                        if (seriesId != null) {
                                            FilledTonalButton(
                                                onClick = { dispatch(AppEvent.OpenSeries(seriesId, detail.seriesName)) },
                                                modifier = Modifier.fillMaxWidth(),
                                            ) {
                                                Text("Go to ${detail.seriesName ?: "Series"}")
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
                                    Text(if (detail.isPlayed) "Mark Unwatched" else "Mark Watched")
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

            if (isOpeningPlayback || detailState.isUpdatingPlayed) {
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
