package dev.butterfin.app.ui.tv

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.butterfin.app.state.AppEvent
import dev.butterfin.app.state.HomeState
import dev.butterfin.app.ui.shared.ButterfinTheme
import dev.butterfin.app.ui.shared.requestFocusSafely
import kotlinx.coroutines.delay
import uniffi.butterfin_core.CardClickAction
import uniffi.butterfin_core.MediaCard
import uniffi.butterfin_core.MediaRail

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun TvHomeScreen(
    home: HomeState,
    dispatch: (AppEvent) -> Unit,
) {
    val colors = ButterfinTheme.colors
    var focusedCardId by remember { mutableStateOf<String?>(null) }
    val firstNonEmptyRailIndex = home.rails.indexOfFirst { it.items.isNotEmpty() }
    val firstCardFocus = remember { FocusRequester() }
    var hasRequestedInitialFocus by remember { mutableStateOf(false) }

    LaunchedEffect(firstNonEmptyRailIndex) {
        if (!hasRequestedInitialFocus && firstNonEmptyRailIndex >= 0) {
            hasRequestedInitialFocus = true
            firstCardFocus.requestFocusSafely()
        }
    }

    val focusedCard = home.rails.firstNotNullOfOrNull { rail ->
        rail.items.firstOrNull { it.id == focusedCardId }
    } ?: home.rails.firstOrNull { it.items.isNotEmpty() }?.items?.firstOrNull()

    val targetBackdrop = focusedCard?.backdropUrl ?: focusedCard?.imageUrl
    var settledBackdrop by remember { mutableStateOf(targetBackdrop) }

    LaunchedEffect(focusedCard?.id, targetBackdrop) {
        if (settledBackdrop == null) {
            settledBackdrop = targetBackdrop
        } else if (settledBackdrop != targetBackdrop) {
            delay(150)
            settledBackdrop = targetBackdrop
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background),
    ) {
        TvHomeHero(
            card = focusedCard,
            backdropUrl = settledBackdrop,
            isRefreshing = home.isRefreshing,
            error = home.error,
            modifier = Modifier
                .fillMaxWidth()
                .weight(0.37f),
        )

        val horizontalBringIntoView = LocalBringIntoViewSpec.current
        ProvideTvPivotScroll(parentFraction = 0.14f) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(0.63f),
                contentPadding = PaddingValues(top = 8.dp, bottom = 48.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                if (home.rails.isEmpty()) {
                    item(key = "home-empty") {
                        Column(
                            modifier = Modifier.padding(horizontal = 32.dp, vertical = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(
                                text = if (home.isRefreshing) {
                                    "Loading your libraries..."
                                } else {
                                    "No video libraries found for this user."
                                },
                                style = MaterialTheme.typography.bodyLarge,
                                color = colors.mutedText,
                            )
                            if (!home.isRefreshing) {
                                TvActionButton(
                                    label = "Refresh",
                                    onClick = { dispatch(AppEvent.RefreshHome) },
                                )
                            }
                        }
                    }
                }

                itemsIndexed(
                    items = home.rails,
                    key = { _, rail -> rail.id },
                ) { index, rail ->
                    TvHomeRail(
                        rail = rail,
                        onCardClick = { card -> dispatch(AppEvent.CardClick(card)) },
                        onCardLongClick = { card -> dispatch(AppEvent.CardLongPress(card)) },
                        onCardFocused = { card -> focusedCardId = card.id },
                        horizontalBringIntoView = horizontalBringIntoView,
                        firstCardFocus = if (index == firstNonEmptyRailIndex) firstCardFocus else null,
                    )
                }
            }
        }
    }
}

@Composable
private fun TvHomeHero(
    card: MediaCard?,
    backdropUrl: String?,
    isRefreshing: Boolean,
    error: String?,
    modifier: Modifier = Modifier,
) {
    val colors = ButterfinTheme.colors
    Box(modifier = modifier) {
        TvBackdropScrim(
            backdropUrl = backdropUrl,
            contentDescription = card?.title.orEmpty(),
            crossfadeMs = 220,
            modifier = Modifier.fillMaxSize(),
        )

        if (isRefreshing || error != null) {
            val statusText = error ?: "Refreshing..."
            val statusColor = if (error != null) MaterialTheme.colorScheme.error else colors.accent
            Text(
                text = statusText,
                style = MaterialTheme.typography.labelMedium,
                color = statusColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 18.dp, end = 32.dp)
                    .widthIn(max = 360.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.railSurface.copy(alpha = 0.86f))
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }

        if (card != null) {
            val actionHint = when (card.clickAction) {
                CardClickAction.PLAY -> "Select to play · Hold Select for details"
                CardClickAction.OPEN_SERIES -> "Select for episodes · Hold Select for details"
            }

            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth(0.58f)
                    .padding(start = 28.dp, end = 24.dp, top = 14.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = card.title,
                    style = MaterialTheme.typography.headlineSmall,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val subtitle = card.subtitle
                val metaLine = card.metaLine
                val showSubtitle = !subtitle.isNullOrBlank() &&
                    (metaLine == null || (metaLine != subtitle && !metaLine.startsWith("$subtitle ·")))
                if (showSubtitle) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelLarge,
                        color = Color.White.copy(alpha = 0.9f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (!metaLine.isNullOrBlank()) {
                    Text(
                        text = metaLine,
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.accent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val overview = card.overview
                if (!overview.isNullOrBlank()) {
                    Spacer(Modifier.height(1.dp))
                    Text(
                        text = overview,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.82f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = actionHint,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.mutedText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TvHomeRail(
    rail: MediaRail,
    onCardClick: (MediaCard) -> Unit,
    onCardLongClick: (MediaCard) -> Unit,
    onCardFocused: (MediaCard) -> Unit,
    horizontalBringIntoView: BringIntoViewSpec,
    modifier: Modifier = Modifier,
    firstCardFocus: FocusRequester? = null,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = rail.title,
            style = MaterialTheme.typography.titleSmall,
            color = Color.White,
            modifier = Modifier.padding(horizontal = 28.dp),
        )
        CompositionLocalProvider(
            LocalBringIntoViewSpec provides horizontalBringIntoView,
        ) {
            LazyRow(
                modifier = Modifier
                    .focusRestorer()
                    .focusGroup(),
                contentPadding = PaddingValues(horizontal = 28.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                itemsIndexed(
                    items = rail.items,
                    key = { _, card -> card.id },
                    contentType = { _, card -> card.aspect },
                ) { cardIndex, card ->
                    TvMediaCard(
                        card = card,
                        onClick = { onCardClick(card) },
                        onLongClick = { onCardLongClick(card) },
                        onFocused = { onCardFocused(card) },
                        focusRequester = if (cardIndex == 0) firstCardFocus else null,
                    )
                }
            }
        }
    }
}
