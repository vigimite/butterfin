package dev.butterfin.app.ui.tv

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.SelectableSurfaceDefaults
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import dev.butterfin.app.R
import dev.butterfin.app.state.AnchorBounds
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
import dev.butterfin.app.ui.shared.MediaThumbnailBox
import dev.butterfin.app.ui.shared.PersonAvatar
import dev.butterfin.app.ui.shared.RemoteSubtitlesOverlay
import dev.butterfin.app.ui.shared.crewCreditLine
import dev.butterfin.app.ui.shared.itemSubtitleText
import dev.butterfin.app.ui.shared.mediaVersionSpecLine
import dev.butterfin.app.ui.shared.playActionLabel
import dev.butterfin.app.ui.shared.requestFocusSafely
import uniffi.butterfin_core.CardClickAction
import uniffi.butterfin_core.ItemDetail
import uniffi.butterfin_core.MediaCard
import uniffi.butterfin_core.MediaKind
import uniffi.butterfin_core.MediaVersionOption
import uniffi.butterfin_core.PersonCredit

private val DETAIL_POSTER_SHAPE = RoundedCornerShape(12.dp)
private val CAST_CARD_SHAPE = RoundedCornerShape(12.dp)
private val GENRE_FOCUSED_BORDER = Border(BorderStroke(2.dp, Color.White), shape = GENRE_PILL_SHAPE)
private val VERSION_CHIP_SHAPE = RoundedCornerShape(10.dp)
private val VERSION_FOCUSED_BORDER = Border(BorderStroke(2.dp, Color.White), shape = VERSION_CHIP_SHAPE)
private const val DETAIL_PIVOT_FRACTION = 0.22f

@OptIn(ExperimentalFoundationApi::class)
private val DETAIL_CACHE_WINDOW =
    LazyLayoutCacheWindow(
        aheadFraction = 0.25f,
        behindFraction = 0.50f,
    )

private enum class FocusedDetailToggle {
    TRAILER,
    WATCHED,
    FAVORITE,
    SUBTITLES,
}

@Stable
private class FocusedToggleState {
    var focused: FocusedDetailToggle? by mutableStateOf(null)
}

private class DetailSubtitlesFocusFlag {
    var focused: Boolean = false
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun rememberTvDetailListState(itemId: String): LazyListState =
    remember(itemId) {
        LazyListState(cacheWindow = DETAIL_CACHE_WINDOW)
    }

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun TvDetailScreen(
    state: DetailState,
    dispatch: (AppEvent) -> Unit,
    selectedItemId: String? = null,
    listState: LazyListState? = null,
    remoteSubtitleSearch: RemoteSubtitleSearchState? = null,
    languageSettings: LanguageSettingsState = LanguageSettingsState(),
) {
    val colors = ButterfinTheme.colors
    val detail = state.detail
    val activeRemoteSubtitleSearch =
        remoteSubtitleSearch?.takeIf {
            it.source == RemoteSubtitleSource.Detail && it.itemId == state.itemId
        }
    val primaryFocus = remember(state.itemId) { FocusRequester() }
    val subtitlesFocus = remember(state.itemId) { FocusRequester() }
    val subtitlesFocusFlag = remember(state.itemId) { DetailSubtitlesFocusFlag() }
    val genresFocus = remember(state.itemId) { FocusRequester() }
    val firstGenreFocus = remember(state.itemId) { FocusRequester() }
    val versionsFocus = remember(state.itemId) { FocusRequester() }
    val selectedVersionFocus = remember(state.itemId) { FocusRequester() }
    var hasFocusedDetail by remember(state.itemId) { mutableStateOf(false) }
    var hadRemoteSubtitleSearch by remember(state.itemId) { mutableStateOf(false) }
    var chosenMediaSourceId by rememberSaveable(state.itemId) { mutableStateOf<String?>(null) }
    val selectedMediaSourceId =
        if (detail != null && detail.mediaVersions.size > 1) {
            chosenMediaSourceId?.takeIf { id -> detail.mediaVersions.any { it.id == id } }
                ?: detail.mediaVersions.first().id
        } else {
            null
        }

    LaunchedEffect(state.itemId, detail?.id, activeRemoteSubtitleSearch != null) {
        if (detail == null || hasFocusedDetail || activeRemoteSubtitleSearch != null) return@LaunchedEffect
        if (requestFocusWithRetry(primaryFocus)) {
            hasFocusedDetail = true
        }
    }

    LaunchedEffect(activeRemoteSubtitleSearch != null) {
        if (activeRemoteSubtitleSearch != null) {
            hadRemoteSubtitleSearch = true
        } else if (hadRemoteSubtitleSearch) {
            hadRemoteSubtitleSearch = false
            if (!subtitlesFocusFlag.focused) {
                subtitlesFocus.requestFocusSafely()
            }
            repeat(3) {
                if (subtitlesFocusFlag.focused) return@LaunchedEffect
                withFrameNanos {}
                subtitlesFocus.requestFocusSafely()
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        if (detail != null) {
            val columnState = listState ?: rememberTvDetailListState(state.itemId)
            val horizontalBringIntoView = LocalBringIntoViewSpec.current
            val verticalBringIntoView =
                remember(columnState) {
                    object : BringIntoViewSpec {
                        override fun calculateScrollDistance(
                            offset: Float,
                            size: Float,
                            containerSize: Float,
                        ): Float {
                            val layoutInfo = columnState.layoutInfo
                            val heroInfo = layoutInfo.visibleItemsInfo.firstOrNull { it.index == 0 }
                            if (heroInfo != null) {
                                val heroBottom =
                                    heroInfo.offset + layoutInfo.beforeContentPadding + heroInfo.size
                                if (offset < heroBottom) {
                                    return heroInfo.offset.toFloat()
                                }
                            }
                            val target =
                                (containerSize * DETAIL_PIVOT_FRACTION)
                                    .coerceAtMost((containerSize - size).coerceAtLeast(0f))
                            return offset - target
                        }
                    }
                }
            val hasMultipleVersions = detail.mediaVersions.size > 1
            val firstRailBelowHero =
                when {
                    detail.cast.isNotEmpty() -> "cast"
                    detail.extras.isNotEmpty() -> "extras"
                    detail.similar.isNotEmpty() -> "similar"
                    else -> null
                }
            val firstRailUpFocus = if (hasMultipleVersions) versionsFocus else primaryFocus

            TvBackdropScrim(
                backdropUrl = detail.backdropUrl,
                fallbackUrl = detail.posterUrl,
                contentDescription = detail.title,
                fillBackgroundWhenEmpty = false,
                modifier = Modifier.fillMaxSize(),
            )

            CompositionLocalProvider(
                LocalBringIntoViewSpec provides verticalBringIntoView,
            ) {
                LazyColumn(
                    state = columnState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 72.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    item(key = "detail-hero", contentType = "hero") {
                        CompositionLocalProvider(
                            LocalBringIntoViewSpec provides horizontalBringIntoView,
                        ) {
                            TvDetailHeroBlock(
                                detail = detail,
                                selectedMediaSourceId = selectedMediaSourceId,
                                onSelectVersion = { chosenMediaSourceId = it },
                                error = state.error,
                                isUpdatingPlayed = state.isUpdatingPlayed,
                                isUpdatingFavorite = state.isUpdatingFavorite,
                                hasRailsBelowHero = firstRailBelowHero != null,
                                primaryFocus = primaryFocus,
                                subtitlesFocus = subtitlesFocus,
                                onSubtitlesFocusChanged = { subtitlesFocusFlag.focused = it },
                                genresFocus = genresFocus,
                                firstGenreFocus = firstGenreFocus,
                                versionsFocus = versionsFocus,
                                selectedVersionFocus = selectedVersionFocus,
                                dispatch = dispatch,
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(start = 58.dp, end = 58.dp, top = 28.dp),
                            )
                        }
                    }

                    if (detail.cast.isNotEmpty()) {
                        item(key = "detail-cast", contentType = "cast") {
                            CompositionLocalProvider(
                                LocalBringIntoViewSpec provides horizontalBringIntoView,
                            ) {
                                TvDetailCastSection(
                                    itemId = detail.id,
                                    actors = detail.cast,
                                    upFocus = if (firstRailBelowHero == "cast") firstRailUpFocus else null,
                                    dispatch = dispatch,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }

                    if (detail.extras.isNotEmpty()) {
                        item(key = "detail-extras", contentType = "extras") {
                            CompositionLocalProvider(
                                LocalBringIntoViewSpec provides horizontalBringIntoView,
                            ) {
                                TvDetailMediaRail(
                                    sectionKey = "${detail.id}-extras",
                                    heading = stringResource(R.string.detail_extras),
                                    items = detail.extras,
                                    forcePoster = false,
                                    selectedItemId = selectedItemId,
                                    upFocus = if (firstRailBelowHero == "extras") firstRailUpFocus else null,
                                    onCardClick = { card -> dispatch(AppEvent.CardClick(card)) },
                                    onCardLongClick = { card, anchor ->
                                        dispatch(AppEvent.CardLongPress(card, anchor))
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }

                    if (detail.similar.isNotEmpty()) {
                        item(key = "detail-similar", contentType = "similar") {
                            CompositionLocalProvider(
                                LocalBringIntoViewSpec provides horizontalBringIntoView,
                            ) {
                                TvDetailMediaRail(
                                    sectionKey = "${detail.id}-similar",
                                    heading = stringResource(R.string.detail_more_like_this),
                                    items = detail.similar,
                                    forcePoster = true,
                                    selectedItemId = selectedItemId,
                                    upFocus = if (firstRailBelowHero == "similar") firstRailUpFocus else null,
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
                                    onCardLongClick = { card, anchor ->
                                        dispatch(AppEvent.CardLongPress(card, anchor))
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }
            }
        } else {
            Column(
                modifier =
                    Modifier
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

        if (activeRemoteSubtitleSearch != null) {
            RemoteSubtitlesOverlay(
                state = activeRemoteSubtitleSearch,
                languageSettings = languageSettings,
                isTv = true,
                onSelectLanguage = { dispatch(AppEvent.SearchRemoteSubtitles(it)) },
                onRetrySearch = {
                    dispatch(AppEvent.SearchRemoteSubtitles(activeRemoteSubtitleSearch.languageCode))
                },
                onDownload = { result -> dispatch(AppEvent.DownloadRemoteSubtitle(result.id)) },
                onDismiss = {
                    subtitlesFocus.requestFocusSafely()
                    dispatch(AppEvent.DismissRemoteSubtitleSearch)
                },
            )
        }
    }
}

@Composable
private fun TvDetailHeroBlock(
    detail: ItemDetail,
    selectedMediaSourceId: String?,
    onSelectVersion: (String) -> Unit,
    error: String?,
    isUpdatingPlayed: Boolean,
    isUpdatingFavorite: Boolean,
    hasRailsBelowHero: Boolean,
    primaryFocus: FocusRequester,
    subtitlesFocus: FocusRequester,
    onSubtitlesFocusChanged: (Boolean) -> Unit,
    genresFocus: FocusRequester,
    firstGenreFocus: FocusRequester,
    versionsFocus: FocusRequester,
    selectedVersionFocus: FocusRequester,
    dispatch: (AppEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = ButterfinTheme.colors
    val hasMultipleVersions = detail.mediaVersions.size > 1
    val genreShape = ClickableSurfaceDefaults.shape(shape = GENRE_PILL_SHAPE)
    val genreColors =
        ClickableSurfaceDefaults.colors(
            containerColor = colors.railSurface.copy(alpha = 0.82f),
            contentColor = Color.White.copy(alpha = 0.88f),
            focusedContainerColor = colors.accent,
            focusedContentColor = colors.onAccent,
        )
    val genreScale = ClickableSurfaceDefaults.scale(focusedScale = 1.04f)
    val genreDefaultBorder =
        remember(colors.subtleBorder) {
            Border(BorderStroke(1.dp, colors.subtleBorder), shape = GENRE_PILL_SHAPE)
        }
    val genreBorder =
        ClickableSurfaceDefaults.border(
            border = genreDefaultBorder,
            focusedBorder = GENRE_FOCUSED_BORDER,
        )
    val genreGlow = ClickableSurfaceDefaults.glow()
    val genreFocusModifier =
        remember(primaryFocus) {
            Modifier.focusProperties {
                up = FocusRequester.Cancel
                down = primaryFocus
            }
        }

    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(32.dp),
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
                        .width(200.dp)
                        .height(300.dp)
                        .clip(DETAIL_POSTER_SHAPE),
            )
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp),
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
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            ItemMetadataLine(
                metadata = detail.metadata,
                style = MaterialTheme.typography.bodyLarge,
                color = colors.accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            DetailSpecBadgesRow(badges = detail.mediaBadges)

            if (detail.genres.isNotEmpty()) {
                LazyRow(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .horizontalFocusBleed(8.dp)
                            .focusRequester(genresFocus)
                            .focusRestorer(firstGenreFocus)
                            .focusGroup(),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    itemsIndexed(
                        items = detail.genres,
                        key = { _, genre -> genre },
                        contentType = { _, _ -> "genre-chip" },
                    ) { index, genre ->
                        Surface(
                            onClick = { dispatch(AppEvent.OpenGenre(genre)) },
                            shape = genreShape,
                            colors = genreColors,
                            scale = genreScale,
                            border = genreBorder,
                            glow = genreGlow,
                            modifier =
                                if (index == 0) {
                                    Modifier
                                        .focusRequester(firstGenreFocus)
                                        .then(genreFocusModifier)
                                } else {
                                    genreFocusModifier
                                },
                        ) {
                            Text(
                                text = genre,
                                fontSize = 12.sp,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            }

            if (error != null) {
                Text(
                    text = error,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            TvDetailActionRow(
                detail = detail,
                selectedMediaSourceId = selectedMediaSourceId,
                isUpdatingPlayed = isUpdatingPlayed,
                isUpdatingFavorite = isUpdatingFavorite,
                primaryFocus = primaryFocus,
                subtitlesFocus = subtitlesFocus,
                onSubtitlesFocusChanged = onSubtitlesFocusChanged,
                upFocus = if (detail.genres.isNotEmpty()) genresFocus else FocusRequester.Cancel,
                downFocus = if (hasMultipleVersions) versionsFocus else null,
                dispatch = dispatch,
            )

            if (hasMultipleVersions) {
                TvDetailVersionRow(
                    versions = detail.mediaVersions,
                    selectedMediaSourceId = selectedMediaSourceId,
                    hasRailsBelowHero = hasRailsBelowHero,
                    versionsFocus = versionsFocus,
                    selectedVersionFocus = selectedVersionFocus,
                    upFocus = primaryFocus,
                    onSelectVersion = onSelectVersion,
                )
            }

            val overview = detail.overview
            if (!overview.isNullOrBlank()) {
                Text(
                    text = overview,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.86f),
                    maxLines = if (hasMultipleVersions) 3 else 4,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            val crewLine = crewCreditLine(directors = detail.directors, writers = detail.writers)
            if (!crewLine.isNullOrBlank()) {
                Text(
                    text = crewLine,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.mutedText,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun TvDetailVersionRow(
    versions: List<MediaVersionOption>,
    selectedMediaSourceId: String?,
    hasRailsBelowHero: Boolean,
    versionsFocus: FocusRequester,
    selectedVersionFocus: FocusRequester,
    upFocus: FocusRequester,
    onSelectVersion: (String) -> Unit,
) {
    val colors = ButterfinTheme.colors
    val versionShape = SelectableSurfaceDefaults.shape(shape = VERSION_CHIP_SHAPE)
    val versionColors =
        SelectableSurfaceDefaults.colors(
            containerColor = colors.railSurface.copy(alpha = 0.82f),
            contentColor = Color.White.copy(alpha = 0.88f),
            selectedContainerColor = colors.accent.copy(alpha = 0.22f),
            selectedContentColor = colors.accent,
            focusedContainerColor = colors.cardPlaceholder,
            focusedContentColor = Color.White,
            focusedSelectedContainerColor = colors.accent,
            focusedSelectedContentColor = colors.onAccent,
        )
    val versionScale =
        SelectableSurfaceDefaults.scale(
            focusedScale = 1.03f,
            focusedSelectedScale = 1.03f,
        )
    val defaultBorder =
        remember(colors.subtleBorder) {
            Border(BorderStroke(1.dp, colors.subtleBorder), shape = VERSION_CHIP_SHAPE)
        }
    val selectedBorder =
        remember(colors.accent) {
            Border(BorderStroke(1.5.dp, colors.accent.copy(alpha = 0.8f)), shape = VERSION_CHIP_SHAPE)
        }
    val versionBorder =
        SelectableSurfaceDefaults.border(
            border = defaultBorder,
            selectedBorder = selectedBorder,
            focusedBorder = VERSION_FOCUSED_BORDER,
            focusedSelectedBorder = VERSION_FOCUSED_BORDER,
        )
    val versionGlow = SelectableSurfaceDefaults.glow()
    val chipFocusModifier =
        remember(upFocus, hasRailsBelowHero) {
            Modifier.focusProperties {
                up = upFocus
                if (!hasRailsBelowHero) {
                    down = FocusRequester.Cancel
                }
            }
        }
    val selectedChipModifier =
        remember(selectedVersionFocus, chipFocusModifier) {
            Modifier
                .focusRequester(selectedVersionFocus)
                .then(chipFocusModifier)
        }
    val selectedIndex =
        versions
            .indexOfFirst { it.id == selectedMediaSourceId }
            .let { if (it >= 0) it else 0 }

    Column(
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = stringResource(R.string.detail_version),
            style = MaterialTheme.typography.labelLarge,
            color = colors.mutedText,
        )

        LazyRow(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .horizontalFocusBleed(10.dp)
                    .focusRequester(versionsFocus)
                    .focusRestorer(selectedVersionFocus)
                    .focusGroup(),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            itemsIndexed(
                items = versions,
                key = { _, version -> version.id },
                contentType = { _, _ -> "version-chip" },
            ) { index, version ->
                val isSelected = version.id == selectedMediaSourceId
                val specLine = mediaVersionSpecLine(version)
                Surface(
                    selected = isSelected,
                    onClick = { onSelectVersion(version.id) },
                    shape = versionShape,
                    colors = versionColors,
                    scale = versionScale,
                    border = versionBorder,
                    glow = versionGlow,
                    modifier = if (index == selectedIndex) selectedChipModifier else chipFocusModifier,
                ) {
                    Row(
                        modifier =
                            Modifier
                                .widthIn(max = 280.dp)
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (isSelected) {
                            Icon(
                                imageVector = ButterfinIcons.Check,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                        Column(
                            verticalArrangement = Arrangement.spacedBy(2.dp),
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
                                    color = LocalContentColor.current.copy(alpha = 0.78f),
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
}

@Composable
private fun TvDetailActionRow(
    detail: ItemDetail,
    selectedMediaSourceId: String?,
    isUpdatingPlayed: Boolean,
    isUpdatingFavorite: Boolean,
    primaryFocus: FocusRequester,
    subtitlesFocus: FocusRequester,
    onSubtitlesFocusChanged: (Boolean) -> Unit,
    upFocus: FocusRequester,
    downFocus: FocusRequester?,
    dispatch: (AppEvent) -> Unit,
) {
    val toggleState = remember(detail.id) { FocusedToggleState() }
    val actionFocusModifier =
        remember(upFocus, downFocus) {
            Modifier.focusProperties {
                up = upFocus
                if (downFocus != null) {
                    down = downFocus
                }
            }
        }
    val trailerDescription = stringResource(R.string.action_trailer)
    val watchedDescription =
        stringResource(
            if (detail.isPlayed) R.string.action_mark_unwatched else R.string.action_mark_watched,
        )
    val favoriteDescription =
        stringResource(
            if (detail.isFavorite) R.string.action_remove_favorite else R.string.action_add_favorite,
        )
    val subtitlesDescription = stringResource(R.string.action_download_subtitles)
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

    Column(
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        LazyRow(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .horizontalFocusBleed(10.dp)
                    .focusRestorer(primaryFocus)
                    .focusGroup(),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            when (detail.kind) {
                MediaKind.COLLECTION -> {
                    item(key = "primary", contentType = "action-button") {
                        TvActionButton(
                            label = stringResource(R.string.action_open_collection),
                            icon = ButterfinIcons.Collections,
                            onClick = { dispatch(AppEvent.OpenCollection(detail.id, detail.title)) },
                            primary = true,
                            modifier =
                                Modifier
                                    .focusRequester(primaryFocus)
                                    .then(actionFocusModifier),
                        )
                    }
                }

                MediaKind.MOVIE,
                MediaKind.SERIES,
                MediaKind.SEASON,
                MediaKind.EPISODE,
                MediaKind.OTHER,
                -> {
                    item(key = "primary", contentType = "action-button") {
                        TvActionButton(
                            label = playActionLabel(detail.resumePositionMs),
                            icon = ButterfinIcons.Play,
                            onClick = {
                                dispatch(
                                    AppEvent.PlayItem(
                                        itemId = detail.id,
                                        resume = true,
                                        mediaSourceId = selectedMediaSourceId,
                                    ),
                                )
                            },
                            primary = true,
                            modifier =
                                Modifier
                                    .focusRequester(primaryFocus)
                                    .then(actionFocusModifier),
                        )
                    }

                    if (detail.canStartOver) {
                        item(key = "start-over", contentType = "action-button") {
                            TvActionButton(
                                label = stringResource(R.string.action_start_over),
                                icon = ButterfinIcons.Replay,
                                onClick = {
                                    dispatch(
                                        AppEvent.PlayItem(
                                            itemId = detail.id,
                                            resume = false,
                                            mediaSourceId = selectedMediaSourceId,
                                        ),
                                    )
                                },
                                modifier = actionFocusModifier,
                            )
                        }
                    }
                }
            }

            when (detail.kind) {
                MediaKind.SERIES,
                MediaKind.SEASON,
                -> {
                    item(key = "series", contentType = "action-button") {
                        TvActionButton(
                            label = stringResource(R.string.action_episodes),
                            icon = ButterfinIcons.TvShows,
                            onClick = {
                                dispatch(AppEvent.OpenSeries(detail.seriesId ?: detail.id, detail.title))
                            },
                            modifier = actionFocusModifier,
                        )
                    }
                }

                MediaKind.EPISODE -> {
                    val seriesId = detail.seriesId
                    if (seriesId != null) {
                        item(key = "series", contentType = "action-button") {
                            val seriesName = detail.seriesName ?: stringResource(R.string.series_fallback_title)
                            TvActionButton(
                                label = stringResource(R.string.action_go_to_series, seriesName),
                                icon = ButterfinIcons.TvShows,
                                onClick = { dispatch(AppEvent.OpenSeries(seriesId, detail.seriesName)) },
                                modifier = actionFocusModifier.widthIn(max = 280.dp),
                            )
                        }
                    }
                }

                MediaKind.MOVIE,
                MediaKind.COLLECTION,
                MediaKind.OTHER,
                -> Unit
            }

            val trailerId = detail.localTrailerId
            if (trailerId != null) {
                item(key = "trailer", contentType = "icon-button") {
                    TvIconActionButton(
                        icon = ButterfinIcons.Trailer,
                        contentDescription = trailerDescription,
                        active = false,
                        onClick = { dispatch(AppEvent.PlayItem(trailerId, false)) },
                        modifier =
                            actionFocusModifier.onFocusChanged { focusState ->
                                if (focusState.isFocused) {
                                    toggleState.focused = FocusedDetailToggle.TRAILER
                                } else if (toggleState.focused == FocusedDetailToggle.TRAILER) {
                                    toggleState.focused = null
                                }
                            },
                    )
                }
            }

            item(key = "watched", contentType = "icon-button") {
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
                    modifier =
                        actionFocusModifier.onFocusChanged { focusState ->
                            if (focusState.isFocused) {
                                toggleState.focused = FocusedDetailToggle.WATCHED
                            } else if (toggleState.focused == FocusedDetailToggle.WATCHED) {
                                toggleState.focused = null
                            }
                        },
                )
            }

            item(key = "favorite", contentType = "icon-button") {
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
                    modifier =
                        actionFocusModifier.onFocusChanged { focusState ->
                            if (focusState.isFocused) {
                                toggleState.focused = FocusedDetailToggle.FAVORITE
                            } else if (toggleState.focused == FocusedDetailToggle.FAVORITE) {
                                toggleState.focused = null
                            }
                        },
                )
            }

            if (showDownloadSubtitles) {
                item(key = "subtitles", contentType = "icon-button") {
                    TvIconActionButton(
                        icon = ButterfinIcons.Subtitles,
                        contentDescription = subtitlesDescription,
                        active = false,
                        onClick = {
                            dispatch(
                                AppEvent.OpenRemoteSubtitleSearch(
                                    itemId = detail.id,
                                    itemTitle = detail.title,
                                    source = RemoteSubtitleSource.Detail,
                                ),
                            )
                        },
                        modifier =
                            Modifier
                                .focusRequester(subtitlesFocus)
                                .testTag(DETAIL_SUBTITLES_BUTTON_TEST_TAG)
                                .then(actionFocusModifier)
                                .onFocusChanged { focusState ->
                                    onSubtitlesFocusChanged(focusState.isFocused)
                                    if (focusState.isFocused) {
                                        toggleState.focused = FocusedDetailToggle.SUBTITLES
                                    } else if (toggleState.focused == FocusedDetailToggle.SUBTITLES) {
                                        toggleState.focused = null
                                    }
                                },
                    )
                }
            }
        }

        TvFocusedToggleCaption(
            state = toggleState,
            trailerLabel = trailerDescription,
            watchedLabel = watchedDescription,
            favoriteLabel = favoriteDescription,
            subtitlesLabel = subtitlesDescription,
        )
    }
}

@Composable
private fun TvFocusedToggleCaption(
    state: FocusedToggleState,
    trailerLabel: String,
    watchedLabel: String,
    favoriteLabel: String,
    subtitlesLabel: String,
) {
    val colors = ButterfinTheme.colors
    val label =
        when (state.focused) {
            FocusedDetailToggle.TRAILER -> trailerLabel
            FocusedDetailToggle.WATCHED -> watchedLabel
            FocusedDetailToggle.FAVORITE -> favoriteLabel
            FocusedDetailToggle.SUBTITLES -> subtitlesLabel
            null -> null
        }
    Box(
        modifier = Modifier.height(16.dp),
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
    itemId: String,
    actors: List<PersonCredit>,
    upFocus: FocusRequester?,
    dispatch: (AppEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = ButterfinTheme.colors
    val firstCastFocus = remember(itemId) { FocusRequester() }
    val cardShape = ClickableSurfaceDefaults.shape(shape = CAST_CARD_SHAPE)
    val cardColors =
        ClickableSurfaceDefaults.colors(
            containerColor = colors.railSurface.copy(alpha = 0.72f),
            contentColor = Color.White,
            focusedContainerColor = colors.cardPlaceholder,
            focusedContentColor = Color.White,
        )
    val cardScale = ClickableSurfaceDefaults.scale(focusedScale = 1.03f)
    val focusedBorder =
        remember(colors.accent) {
            Border(BorderStroke(2.dp, colors.accent), shape = CAST_CARD_SHAPE)
        }
    val cardBorder = ClickableSurfaceDefaults.border(focusedBorder = focusedBorder)
    val cardGlow = ClickableSurfaceDefaults.glow()
    val cardModifier =
        remember(upFocus) {
            Modifier
                .width(116.dp)
                .then(
                    if (upFocus != null) {
                        Modifier.focusProperties { up = upFocus }
                    } else {
                        Modifier
                    },
                )
        }
    val firstCardModifier =
        remember(firstCastFocus, cardModifier) {
            Modifier
                .focusRequester(firstCastFocus)
                .then(cardModifier)
        }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(R.string.detail_cast),
            style = MaterialTheme.typography.titleMedium,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 58.dp),
        )

        LazyRow(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .focusRestorer(firstCastFocus)
                    .focusGroup(),
            contentPadding = PaddingValues(horizontal = 58.dp, vertical = 4.dp),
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
                        modifier =
                            Modifier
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

@Composable
private fun TvDetailMediaRail(
    sectionKey: String,
    heading: String,
    items: List<MediaCard>,
    forcePoster: Boolean,
    selectedItemId: String?,
    upFocus: FocusRequester?,
    onCardClick: (MediaCard) -> Unit,
    onCardLongClick: (MediaCard, AnchorBounds?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val firstCardFocus = remember(sectionKey) { FocusRequester() }
    val upModifier =
        remember(upFocus) {
            if (upFocus != null) {
                Modifier.focusProperties { up = upFocus }
            } else {
                Modifier
            }
        }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = heading,
            style = MaterialTheme.typography.titleMedium,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 58.dp),
        )

        LazyRow(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .focusRestorer(firstCardFocus)
                    .focusGroup(),
            contentPadding = PaddingValues(horizontal = 58.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            itemsIndexed(
                items = items,
                key = { _, card -> card.id },
                contentType = { _, card -> card.aspect },
            ) { index, card ->
                TvMediaCard(
                    card = card,
                    highlighted = selectedItemId == card.id,
                    onClick = { onCardClick(card) },
                    onLongClick = { anchor -> onCardLongClick(card, anchor) },
                    forcePoster = forcePoster,
                    modifier = upModifier,
                    focusRequester = if (index == 0) firstCardFocus else null,
                )
            }
        }
    }
}
