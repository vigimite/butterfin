package dev.butterfin.app.ui.tv

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import dev.butterfin.app.R
import dev.butterfin.app.state.AppEvent
import dev.butterfin.app.state.DetailState
import dev.butterfin.app.ui.shared.ButterfinIcons
import dev.butterfin.app.ui.shared.ButterfinTheme
import dev.butterfin.app.ui.shared.DetailBadgesAndGenresRow
import dev.butterfin.app.ui.shared.FAVORITE_BADGE_TINT
import dev.butterfin.app.ui.shared.MediaThumbnailBox
import dev.butterfin.app.ui.shared.PersonAvatar
import dev.butterfin.app.ui.shared.crewCreditLine
import dev.butterfin.app.ui.shared.itemSubtitleText
import dev.butterfin.app.ui.shared.metadataLineText
import dev.butterfin.app.ui.shared.playActionLabel
import dev.butterfin.app.ui.shared.requestFocusSafely
import kotlinx.coroutines.launch
import uniffi.butterfin_core.ItemDetail
import uniffi.butterfin_core.MediaKind
import uniffi.butterfin_core.PersonCredit

private val DETAIL_POSTER_SHAPE = RoundedCornerShape(12.dp)
private val CAST_CARD_SHAPE = RoundedCornerShape(12.dp)

private enum class FocusedDetailToggle {
    WATCHED,
    FAVORITE,
}

@Stable
private class FocusedToggleState {
    var focused: FocusedDetailToggle? by mutableStateOf(null)
}

@Composable
internal fun TvDetailScreen(
    state: DetailState,
    dispatch: (AppEvent) -> Unit,
) {
    val colors = ButterfinTheme.colors
    val detail = state.detail
    val primaryFocus = remember(state.itemId) { FocusRequester() }
    val backFocus = remember(state.itemId) { FocusRequester() }
    val castFocus = remember(state.itemId) { FocusRequester() }
    val firstCastFocus = remember(state.itemId) { FocusRequester() }
    val confirmKeyGuard = rememberConfirmKeyGuard(state.itemId)

    LaunchedEffect(detail?.id) {
        if (detail != null) {
            if (!primaryFocus.requestFocusSafely()) {
                withFrameNanos {}
                primaryFocus.requestFocusSafely()
            }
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
            .then(if (detail == null) Modifier.background(colors.background) else Modifier)
            .confirmKeyGuard(confirmKeyGuard),
    ) {
        if (detail != null) {
            val listState = remember(state.itemId) { LazyListState() }
            val coroutineScope = rememberCoroutineScope()
            val scrollToHeroTop = remember(listState, coroutineScope) {
                {
                    if (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0) {
                        coroutineScope.launch { listState.animateScrollToItem(0) }
                    }
                }
            }

            TvBackdropScrim(
                backdropUrl = detail.backdropUrl ?: detail.posterUrl,
                contentDescription = detail.title,
                modifier = Modifier.fillMaxSize(),
            )

            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 72.dp),
            ) {
                item(key = "detail-hero", contentType = "hero") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 24.dp),
                    ) {
                        TvBackButton(
                            onClick = { dispatch(AppEvent.NavigateBack) },
                            modifier = Modifier
                                .padding(start = 48.dp)
                                .focusRequester(backFocus)
                                .focusProperties { down = primaryFocus }
                                .onFocusChanged { focusState ->
                                    if (focusState.isFocused) {
                                        scrollToHeroTop()
                                    }
                                },
                        )

                        Spacer(Modifier.height(12.dp))

                        TvDetailHeroBlock(
                            detail = detail,
                            error = state.error,
                            isUpdatingPlayed = state.isUpdatingPlayed,
                            isUpdatingFavorite = state.isUpdatingFavorite,
                            primaryFocus = primaryFocus,
                            backFocus = backFocus,
                            downFocus = if (detail.cast.isNotEmpty()) castFocus else null,
                            onActionRowFocused = scrollToHeroTop,
                            dispatch = dispatch,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 58.dp),
                        )

                        if (detail.cast.isNotEmpty()) {
                            Spacer(Modifier.height(28.dp))
                            TvDetailCastSection(
                                actors = detail.cast,
                                castFocus = castFocus,
                                firstCastFocus = firstCastFocus,
                                upFocus = primaryFocus,
                                dispatch = dispatch,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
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

            TvBackButton(
                onClick = { dispatch(AppEvent.NavigateBack) },
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 48.dp, top = 24.dp)
                    .focusRequester(backFocus),
            )
        }
    }
}

@Composable
private fun TvDetailHeroBlock(
    detail: ItemDetail,
    error: String?,
    isUpdatingPlayed: Boolean,
    isUpdatingFavorite: Boolean,
    primaryFocus: FocusRequester,
    backFocus: FocusRequester,
    downFocus: FocusRequester?,
    onActionRowFocused: () -> Unit,
    dispatch: (AppEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = ButterfinTheme.colors

    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(32.dp),
        verticalAlignment = Alignment.Top,
    ) {
        if (detail.posterUrl != null) {
            MediaThumbnailBox(
                imageUrl = detail.posterUrl,
                contentDescription = detail.title,
                isPlayed = detail.isPlayed,
                isFavorite = detail.isFavorite,
                progressFraction = detail.progressFraction,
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

            val tagline = detail.tagline
            if (!tagline.isNullOrBlank()) {
                Text(
                    text = tagline,
                    style = MaterialTheme.typography.titleSmall,
                    fontStyle = FontStyle.Italic,
                    color = colors.mutedText,
                    maxLines = 2,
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

            DetailBadgesAndGenresRow(
                badges = detail.mediaBadges,
                genres = detail.genres,
            )

            if (error != null) {
                Text(
                    text = error,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            Spacer(Modifier.height(2.dp))

            TvDetailActionRow(
                detail = detail,
                isUpdatingPlayed = isUpdatingPlayed,
                isUpdatingFavorite = isUpdatingFavorite,
                primaryFocus = primaryFocus,
                backFocus = backFocus,
                downFocus = downFocus,
                onActionRowFocused = onActionRowFocused,
                dispatch = dispatch,
            )

            val overview = detail.overview
            if (!overview.isNullOrBlank()) {
                Text(
                    text = overview,
                    style = MaterialTheme.typography.bodyLarge,
                    color = Color.White.copy(alpha = 0.86f),
                )
            }

            val crewLine = crewCreditLine(directors = detail.directors, writers = detail.writers)
            if (!crewLine.isNullOrBlank()) {
                Text(
                    text = crewLine,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.mutedText,
                )
            }
        }
    }
}

@Composable
private fun TvDetailActionRow(
    detail: ItemDetail,
    isUpdatingPlayed: Boolean,
    isUpdatingFavorite: Boolean,
    primaryFocus: FocusRequester,
    backFocus: FocusRequester,
    downFocus: FocusRequester?,
    onActionRowFocused: () -> Unit,
    dispatch: (AppEvent) -> Unit,
) {
    val toggleState = remember(detail.id) { FocusedToggleState() }
    val actionFocusModifier = remember(backFocus, downFocus) {
        Modifier.focusProperties {
            up = backFocus
            if (downFocus != null) {
                down = downFocus
            }
        }
    }
    val watchedDescription = stringResource(
        if (detail.isPlayed) R.string.action_mark_unwatched else R.string.action_mark_watched,
    )
    val favoriteDescription = stringResource(
        if (detail.isFavorite) R.string.action_remove_favorite else R.string.action_add_favorite,
    )

    Column(
        modifier = Modifier.onFocusChanged { focusState ->
            if (focusState.hasFocus) {
                onActionRowFocused()
            }
        },
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            TvActionButton(
                label = playActionLabel(detail.resumePositionMs),
                icon = ButterfinIcons.Play,
                onClick = { dispatch(AppEvent.PlayItem(detail.id, true)) },
                primary = true,
                modifier = Modifier
                    .focusRequester(primaryFocus)
                    .then(actionFocusModifier),
            )

            if (detail.canStartOver) {
                TvActionButton(
                    label = stringResource(R.string.action_start_over),
                    icon = ButterfinIcons.Replay,
                    onClick = { dispatch(AppEvent.PlayItem(detail.id, false)) },
                    modifier = actionFocusModifier,
                )
            }

            when (detail.kind) {
                MediaKind.SERIES,
                MediaKind.SEASON -> {
                    TvActionButton(
                        label = stringResource(R.string.action_episodes),
                        icon = ButterfinIcons.TvShows,
                        onClick = {
                            dispatch(AppEvent.OpenSeries(detail.seriesId ?: detail.id, detail.title))
                        },
                        modifier = actionFocusModifier,
                    )
                }

                MediaKind.EPISODE -> {
                    val seriesId = detail.seriesId
                    if (seriesId != null) {
                        val seriesName = detail.seriesName ?: stringResource(R.string.series_fallback_title)
                        TvActionButton(
                            label = stringResource(R.string.action_go_to_series, seriesName),
                            icon = ButterfinIcons.TvShows,
                            onClick = { dispatch(AppEvent.OpenSeries(seriesId, detail.seriesName)) },
                            modifier = actionFocusModifier,
                        )
                    }
                }

                MediaKind.MOVIE,
                MediaKind.OTHER -> Unit
            }

            TvIconActionButton(
                icon = ButterfinIcons.Check,
                contentDescription = watchedDescription,
                active = detail.isPlayed,
                enabled = !isUpdatingPlayed,
                onClick = {
                    if (!isUpdatingPlayed) {
                        dispatch(AppEvent.TogglePlayed(detail.id, !detail.isPlayed))
                    }
                },
                modifier = actionFocusModifier.onFocusChanged { focusState ->
                    if (focusState.isFocused) {
                        toggleState.focused = FocusedDetailToggle.WATCHED
                    } else if (toggleState.focused == FocusedDetailToggle.WATCHED) {
                        toggleState.focused = null
                    }
                },
            )

            TvIconActionButton(
                icon = if (detail.isFavorite) ButterfinIcons.Favorite else ButterfinIcons.FavoriteBorder,
                contentDescription = favoriteDescription,
                active = detail.isFavorite,
                activeTint = FAVORITE_BADGE_TINT,
                enabled = !isUpdatingFavorite,
                onClick = {
                    if (!isUpdatingFavorite) {
                        dispatch(AppEvent.ToggleFavorite(detail.id, !detail.isFavorite))
                    }
                },
                modifier = actionFocusModifier.onFocusChanged { focusState ->
                    if (focusState.isFocused) {
                        toggleState.focused = FocusedDetailToggle.FAVORITE
                    } else if (toggleState.focused == FocusedDetailToggle.FAVORITE) {
                        toggleState.focused = null
                    }
                },
            )
        }

        TvFocusedToggleCaption(
            state = toggleState,
            watchedLabel = watchedDescription,
            favoriteLabel = favoriteDescription,
        )
    }
}

@Composable
private fun TvFocusedToggleCaption(
    state: FocusedToggleState,
    watchedLabel: String,
    favoriteLabel: String,
) {
    val colors = ButterfinTheme.colors
    val label = when (state.focused) {
        FocusedDetailToggle.WATCHED -> watchedLabel
        FocusedDetailToggle.FAVORITE -> favoriteLabel
        null -> null
    }
    Box(
        modifier = Modifier.height(18.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (label != null) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = colors.mutedText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun TvDetailCastSection(
    actors: List<PersonCredit>,
    castFocus: FocusRequester,
    firstCastFocus: FocusRequester,
    upFocus: FocusRequester,
    dispatch: (AppEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = ButterfinTheme.colors
    val cardShape = ClickableSurfaceDefaults.shape(shape = CAST_CARD_SHAPE)
    val cardColors = ClickableSurfaceDefaults.colors(
        containerColor = colors.railSurface.copy(alpha = 0.72f),
        contentColor = Color.White,
        focusedContainerColor = colors.cardPlaceholder,
        focusedContentColor = Color.White,
    )
    val cardScale = ClickableSurfaceDefaults.scale(focusedScale = 1.03f)
    val focusedBorder = remember(colors.accent) {
        Border(BorderStroke(2.dp, colors.accent), shape = CAST_CARD_SHAPE)
    }
    val cardBorder = ClickableSurfaceDefaults.border(focusedBorder = focusedBorder)
    val cardGlow = ClickableSurfaceDefaults.glow()
    val firstCardModifier = remember(firstCastFocus, upFocus) {
        Modifier
            .width(116.dp)
            .focusRequester(firstCastFocus)
            .focusProperties { up = upFocus }
    }
    val cardModifier = remember(upFocus) {
        Modifier
            .width(116.dp)
            .focusProperties { up = upFocus }
    }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(R.string.detail_cast),
            style = MaterialTheme.typography.titleMedium,
            color = Color.White,
            modifier = Modifier.padding(horizontal = 58.dp),
        )

        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(castFocus)
                .focusRestorer(firstCastFocus)
                .focusGroup(),
            contentPadding = PaddingValues(horizontal = 58.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            itemsIndexed(
                items = actors,
                key = { _, person -> person.id },
                contentType = { _, _ -> "cast-card" },
            ) { index, person ->
                Surface(
                    onClick = {
                        dispatch(
                            AppEvent.SearchByPerson(
                                personId = person.id,
                                personName = person.name,
                            ),
                        )
                    },
                    shape = cardShape,
                    colors = cardColors,
                    scale = cardScale,
                    border = cardBorder,
                    glow = cardGlow,
                    modifier = if (index == 0) firstCardModifier else cardModifier,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        PersonAvatar(
                            imageUrl = person.imageUrl,
                            name = person.name,
                            initials = person.initials,
                            size = 72.dp,
                        )
                        Text(
                            text = person.name,
                            style = MaterialTheme.typography.labelLarge,
                            color = Color.White,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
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
}
