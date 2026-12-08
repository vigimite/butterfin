package dev.butterfin.app.ui.mobile

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.butterfin.app.R
import dev.butterfin.app.state.AppEvent
import dev.butterfin.app.state.DetailState
import dev.butterfin.app.state.LanguageSettingsState
import dev.butterfin.app.state.RemoteSubtitleSearchState
import dev.butterfin.app.state.RemoteSubtitleSource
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
import uniffi.butterfin_core.ItemDetail
import uniffi.butterfin_core.MediaCard
import uniffi.butterfin_core.MediaKind
import uniffi.butterfin_core.MediaVersionOption
import uniffi.butterfin_core.PersonCredit

private val DETAIL_POSTER_SHAPE = RoundedCornerShape(10.dp)
private val CAST_CARD_SHAPE = RoundedCornerShape(10.dp)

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
                    Text(
                        text = detail.title,
                        style = MaterialTheme.typography.headlineSmall,
                        color = Color.White,
                    )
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
    val watchedDescription =
        stringResource(
            if (detail.isPlayed) R.string.action_mark_unwatched else R.string.action_mark_watched,
        )
    val favoriteDescription =
        stringResource(
            if (detail.isFavorite) R.string.action_remove_favorite else R.string.action_add_favorite,
        )

    val seriesAction: Pair<String, AppEvent>? =
        when (detail.kind) {
            MediaKind.SERIES,
            MediaKind.SEASON,
            -> {
                stringResource(R.string.action_episodes) to
                    AppEvent.OpenSeries(
                        detail.seriesId ?: detail.id,
                        detail.title,
                    )
            }

            MediaKind.EPISODE -> {
                detail.seriesId?.let { seriesId ->
                    val seriesName = detail.seriesName ?: stringResource(R.string.series_fallback_title)
                    stringResource(R.string.action_go_to_series, seriesName) to AppEvent.OpenSeries(seriesId, detail.seriesName)
                }
            }

            MediaKind.MOVIE,
            MediaKind.COLLECTION,
            MediaKind.OTHER,
            -> {
                null
            }
        }
    val trailerId = detail.localTrailerId

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            when (detail.kind) {
                MediaKind.COLLECTION -> {
                    Button(
                        onClick = { dispatch(AppEvent.OpenCollection(detail.id, detail.title)) },
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            imageVector = ButterfinIcons.Collections,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.action_open_collection),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                MediaKind.MOVIE,
                MediaKind.SERIES,
                MediaKind.SEASON,
                MediaKind.EPISODE,
                MediaKind.OTHER,
                -> {
                    Button(
                        onClick = {
                            dispatch(
                                AppEvent.PlayItem(
                                    itemId = detail.id,
                                    resume = true,
                                    mediaSourceId = selectedMediaSourceId,
                                ),
                            )
                        },
                        enabled = !isOpeningPlayback,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            imageVector = ButterfinIcons.Play,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = playActionLabel(detail.resumePositionMs),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            FilledTonalIconToggleButton(
                checked = detail.isPlayed,
                onCheckedChange = { dispatch(AppEvent.TogglePlayed(detail.id, !detail.isPlayed)) },
                enabled = !isUpdatingPlayed,
                colors =
                    IconButtonDefaults.filledTonalIconToggleButtonColors(
                        containerColor = colors.railSurface,
                        contentColor = Color.White.copy(alpha = 0.88f),
                        checkedContainerColor = colors.accent.copy(alpha = 0.24f),
                        checkedContentColor = colors.accent,
                    ),
            ) {
                Icon(
                    imageVector = ButterfinIcons.Check,
                    contentDescription = watchedDescription,
                    modifier = Modifier.size(20.dp),
                )
            }

            FilledTonalIconToggleButton(
                checked = detail.isFavorite,
                onCheckedChange = { dispatch(AppEvent.ToggleFavorite(detail.id, !detail.isFavorite)) },
                enabled = !isUpdatingFavorite,
                colors =
                    IconButtonDefaults.filledTonalIconToggleButtonColors(
                        containerColor = colors.railSurface,
                        contentColor = Color.White.copy(alpha = 0.88f),
                        checkedContainerColor = FAVORITE_BADGE_TINT.copy(alpha = 0.24f),
                        checkedContentColor = FAVORITE_BADGE_TINT,
                    ),
            ) {
                Icon(
                    imageVector = if (detail.isFavorite) ButterfinIcons.Favorite else ButterfinIcons.FavoriteBorder,
                    contentDescription = favoriteDescription,
                    modifier = Modifier.size(20.dp),
                )
            }
        }

        val showStartOver =
            detail.canStartOver &&
                when (detail.kind) {
                    MediaKind.COLLECTION -> false

                    MediaKind.MOVIE,
                    MediaKind.SERIES,
                    MediaKind.SEASON,
                    MediaKind.EPISODE,
                    MediaKind.OTHER,
                    -> true
                }
        val showDownloadSubtitles =
            when (detail.kind) {
                MediaKind.MOVIE,
                MediaKind.EPISODE,
                -> true

                MediaKind.SERIES,
                MediaKind.SEASON,
                MediaKind.COLLECTION,
                MediaKind.OTHER,
                -> false
            }
        if (showStartOver || trailerId != null || seriesAction != null || showDownloadSubtitles) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (showStartOver) {
                    FilledTonalButton(
                        onClick = {
                            dispatch(
                                AppEvent.PlayItem(
                                    itemId = detail.id,
                                    resume = false,
                                    mediaSourceId = selectedMediaSourceId,
                                ),
                            )
                        },
                        enabled = !isOpeningPlayback,
                    ) {
                        Icon(
                            imageVector = ButterfinIcons.Replay,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.action_start_over),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                if (trailerId != null) {
                    FilledTonalButton(
                        onClick = { dispatch(AppEvent.PlayItem(trailerId, false)) },
                        enabled = !isOpeningPlayback,
                    ) {
                        Icon(
                            imageVector = ButterfinIcons.Trailer,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.action_trailer),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                if (seriesAction != null) {
                    FilledTonalButton(
                        onClick = { dispatch(seriesAction.second) },
                    ) {
                        Icon(
                            imageVector = ButterfinIcons.TvShows,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = seriesAction.first,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                if (showDownloadSubtitles) {
                    FilledTonalButton(
                        onClick = {
                            dispatch(
                                AppEvent.OpenRemoteSubtitleSearch(
                                    itemId = detail.id,
                                    itemTitle = detail.title,
                                    source = RemoteSubtitleSource.Detail,
                                ),
                            )
                        },
                        modifier = Modifier.testTag(DETAIL_SUBTITLES_BUTTON_TEST_TAG),
                    ) {
                        Icon(
                            imageVector = ButterfinIcons.Subtitles,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.action_download_subtitles),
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
