package dev.butterfin.app.ui.tv

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.SelectableSurfaceDefaults
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import dev.butterfin.app.state.AnchorBounds
import dev.butterfin.app.ui.shared.AnchorBoundsRef
import dev.butterfin.app.ui.shared.ButterfinIcons
import dev.butterfin.app.ui.shared.ButterfinTheme
import dev.butterfin.app.ui.shared.MediaArtwork
import dev.butterfin.app.ui.shared.MediaThumbnailBox
import dev.butterfin.app.ui.shared.captureAnchorBounds
import dev.butterfin.app.ui.shared.itemSubtitleText
import dev.butterfin.app.ui.shared.remainingBadgeText
import uniffi.butterfin_core.CardAspect
import uniffi.butterfin_core.MediaCard

private val PILL_SHAPE = RoundedCornerShape(999.dp)
private val PILL_FOCUSED_BORDER = Border(BorderStroke(2.dp, Color.White), shape = PILL_SHAPE)
private val CIRCLE_FOCUSED_BORDER = Border(BorderStroke(2.dp, Color.White), shape = CircleShape)
private val TV_CARD_SHAPE = RoundedCornerShape(12.dp)
private val TV_POSTER_CARD_WIDTH = 140.dp
private val TV_LANDSCAPE_CARD_WIDTH = 264.dp
private const val TV_POSTER_ASPECT_RATIO = 2f / 3f
private const val TV_LANDSCAPE_ASPECT_RATIO = 264f / 148f

internal enum class TvCardCaptionMode {
    Standard,
    TitleOnly,
    Overlay,
}

internal fun Modifier.horizontalFocusBleed(padding: Dp): Modifier =
    layout { measurable, constraints ->
        val padPx = padding.roundToPx()
        if (padPx <= 0 || !constraints.hasBoundedWidth) {
            val placeable = measurable.measure(constraints)
            layout(placeable.width, placeable.height) {
                placeable.placeRelative(0, 0)
            }
        } else {
            val extra = padPx * 2
            val maxWidth = (constraints.maxWidth + extra).coerceAtLeast(0)
            val minWidth =
                if (constraints.minWidth > 0) {
                    (constraints.minWidth + extra).coerceAtMost(maxWidth)
                } else {
                    0
                }
            val placeable =
                measurable.measure(
                    constraints.copy(
                        minWidth = minWidth,
                        maxWidth = maxWidth,
                    ),
                )
            val reportedWidth = (placeable.width - extra).coerceIn(constraints.minWidth, constraints.maxWidth)
            layout(reportedWidth, placeable.height) {
                placeable.placeRelative(-padPx, 0)
            }
        }
    }

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ProvideTvPivotScroll(
    parentFraction: Float = 0.16f,
    content: @Composable () -> Unit,
) {
    val spec =
        remember(parentFraction) {
            object : BringIntoViewSpec {
                override fun calculateScrollDistance(
                    offset: Float,
                    size: Float,
                    containerSize: Float,
                ): Float {
                    val target =
                        (containerSize * parentFraction)
                            .coerceAtMost((containerSize - size).coerceAtLeast(0f))
                    return offset - target
                }
            }
        }
    CompositionLocalProvider(LocalBringIntoViewSpec provides spec, content = content)
}

@Composable
internal fun TvMediaCard(
    card: MediaCard,
    onClick: () -> Unit,
    onLongClick: (AnchorBounds?) -> Unit,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
    onFocused: (() -> Unit)? = null,
    forcePoster: Boolean = false,
    captionMode: TvCardCaptionMode = TvCardCaptionMode.Standard,
    focusRequester: FocusRequester? = null,
) {
    val colors = ButterfinTheme.colors
    val typography = MaterialTheme.typography
    val titleStyle = remember(typography) { typography.labelLarge.copy(color = Color.White) }
    val subtitleStyle =
        remember(typography, colors.mutedText) {
            typography.labelSmall.copy(color = colors.mutedText)
        }
    val anchorRef = remember { AnchorBoundsRef() }
    val accentBorder =
        remember(colors.accent) {
            Border(BorderStroke(2.dp, colors.accent), shape = TV_CARD_SHAPE)
        }
    val usePoster =
        forcePoster ||
            when (card.aspect) {
                CardAspect.POSTER -> true
                CardAspect.BACKDROP -> false
            }
    val cardWidth = if (usePoster) TV_POSTER_CARD_WIDTH else TV_LANDSCAPE_CARD_WIDTH
    val cardAspectRatio = if (usePoster) TV_POSTER_ASPECT_RATIO else TV_LANDSCAPE_ASPECT_RATIO
    val isOverlayCaption = captionMode == TvCardCaptionMode.Overlay

    Column(modifier = modifier.width(cardWidth)) {
        Card(
            onClick = onClick,
            onLongClick = { onLongClick(anchorRef.snapshot()) },
            shape = CardDefaults.shape(shape = TV_CARD_SHAPE),
            scale = CardDefaults.scale(focusedScale = 1.06f),
            border =
                CardDefaults.border(
                    border = if (highlighted) accentBorder else Border.None,
                    focusedBorder = accentBorder,
                ),
            glow = CardDefaults.glow(),
            modifier =
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(cardAspectRatio)
                    .captureAnchorBounds(anchorRef)
                    .semantics { contentDescription = card.title }
                    .then(
                        if (focusRequester != null) {
                            Modifier.focusRequester(focusRequester)
                        } else {
                            Modifier
                        },
                    ).then(
                        if (onFocused != null) {
                            Modifier.onFocusChanged { focusState ->
                                if (focusState.isFocused) {
                                    onFocused()
                                }
                            }
                        } else {
                            Modifier
                        },
                    ),
        ) {
            MediaThumbnailBox(
                imageUrl = card.imageUrl,
                contentDescription = card.title,
                mediaKind = card.kind,
                placeholderTitle = if (isOverlayCaption) null else card.title,
                isPlayed = card.isPlayed,
                isFavorite = card.isFavorite,
                remainingBadge = remainingBadgeText(card.badge),
                progressFraction = card.progressFraction,
                overlayCaptionTitle = if (isOverlayCaption) card.title else null,
                overlayCaptionSubtitle =
                    if (isOverlayCaption) {
                        itemSubtitleText(card.subtitle, includeYear = false)
                    } else {
                        null
                    },
                crossfadeMs = 0,
                modifier = Modifier.fillMaxSize(),
            )
        }
        when (captionMode) {
            TvCardCaptionMode.Overlay -> Unit

            TvCardCaptionMode.TitleOnly -> {
                Spacer(Modifier.height(6.dp))
                BasicText(
                    text = card.title,
                    style = titleStyle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            TvCardCaptionMode.Standard -> {
                Spacer(Modifier.height(6.dp))
                BasicText(
                    text = card.title,
                    style = titleStyle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val subtitle = itemSubtitleText(card.subtitle)
                if (!subtitle.isNullOrBlank()) {
                    BasicText(
                        text = subtitle,
                        style = subtitleStyle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
internal fun TvActionButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    enabled: Boolean = true,
    contentAlpha: Float = 1f,
    icon: ImageVector? = null,
) {
    val colors = ButterfinTheme.colors
    val shape = PILL_SHAPE
    val effectiveAlpha = contentAlpha.coerceIn(0f, 1f)
    val buttonColors =
        if (primary) {
            ButtonDefaults.colors(
                containerColor = colors.accent.copy(alpha = colors.accent.alpha * effectiveAlpha),
                contentColor = colors.onAccent.copy(alpha = colors.onAccent.alpha * effectiveAlpha),
                focusedContainerColor = colors.accent.copy(alpha = colors.accent.alpha * effectiveAlpha),
                focusedContentColor = colors.onAccent.copy(alpha = colors.onAccent.alpha * effectiveAlpha),
            )
        } else {
            ButtonDefaults.colors(
                containerColor = colors.railSurface.copy(alpha = colors.railSurface.alpha * effectiveAlpha),
                contentColor = Color.White.copy(alpha = effectiveAlpha),
                focusedContainerColor = colors.accent.copy(alpha = colors.accent.alpha * effectiveAlpha),
                focusedContentColor = colors.onAccent.copy(alpha = colors.onAccent.alpha * effectiveAlpha),
            )
        }
    val defaultBorder =
        remember(colors.subtleBorder, effectiveAlpha) {
            Border(
                BorderStroke(1.dp, colors.subtleBorder.copy(alpha = colors.subtleBorder.alpha * effectiveAlpha)),
                shape = PILL_SHAPE,
            )
        }
    val buttonBorder =
        if (primary) {
            ButtonDefaults.border(
                focusedBorder = PILL_FOCUSED_BORDER,
            )
        } else {
            ButtonDefaults.border(
                border = defaultBorder,
                focusedBorder = PILL_FOCUSED_BORDER,
            )
        }

    Button(
        onClick = onClick,
        enabled = enabled,
        shape = ButtonDefaults.shape(shape = shape),
        colors = buttonColors,
        scale = ButtonDefaults.scale(focusedScale = 1.04f),
        border = buttonBorder,
        glow = ButtonDefaults.glow(),
        modifier = modifier,
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
        }
        Text(
            text = label,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun TvIconActionButton(
    icon: ImageVector,
    contentDescription: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    activeTint: Color? = null,
) {
    val colors = ButterfinTheme.colors
    val activeColor = activeTint ?: colors.accent
    val surfaceColors =
        if (active) {
            ClickableSurfaceDefaults.colors(
                containerColor = activeColor.copy(alpha = 0.24f),
                contentColor = activeColor,
                focusedContainerColor = activeColor,
                focusedContentColor = colors.onAccent,
            )
        } else {
            ClickableSurfaceDefaults.colors(
                containerColor = colors.railSurface.copy(alpha = 0.90f),
                contentColor = Color.White.copy(alpha = 0.88f),
                focusedContainerColor = colors.accent,
                focusedContentColor = colors.onAccent,
            )
        }
    val activeBorder =
        remember(activeColor) {
            Border(BorderStroke(1.5.dp, activeColor), shape = CircleShape)
        }
    val defaultBorder =
        remember(colors.subtleBorder) {
            Border(BorderStroke(1.dp, colors.subtleBorder), shape = CircleShape)
        }
    val surfaceBorder =
        if (active) {
            ClickableSurfaceDefaults.border(
                border = activeBorder,
                focusedBorder = CIRCLE_FOCUSED_BORDER,
            )
        } else {
            ClickableSurfaceDefaults.border(
                border = defaultBorder,
                focusedBorder = CIRCLE_FOCUSED_BORDER,
            )
        }

    Surface(
        onClick = { if (enabled) onClick() },
        shape = ClickableSurfaceDefaults.shape(shape = CircleShape),
        colors = surfaceColors,
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.06f),
        border = surfaceBorder,
        glow = ClickableSurfaceDefaults.glow(),
        modifier = modifier.size(44.dp),
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = if (enabled) 1f else 0.55f },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
internal fun TvFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector? = null,
) {
    val colors = ButterfinTheme.colors
    val shape = PILL_SHAPE
    val defaultBorder =
        remember(colors.subtleBorder) {
            Border(BorderStroke(1.dp, colors.subtleBorder), shape = PILL_SHAPE)
        }
    val selectedBorder =
        remember(colors.accent) {
            Border(BorderStroke(1.dp, colors.accent), shape = PILL_SHAPE)
        }
    val focusedBorder =
        remember(colors.accent) {
            Border(BorderStroke(2.dp, colors.accent), shape = PILL_SHAPE)
        }
    Surface(
        selected = selected,
        onClick = onClick,
        shape = SelectableSurfaceDefaults.shape(shape = shape),
        colors =
            SelectableSurfaceDefaults.colors(
                containerColor = colors.railSurface,
                contentColor = colors.mutedText,
                focusedContainerColor = colors.cardPlaceholder,
                focusedContentColor = Color.White,
                selectedContainerColor = colors.accent.copy(alpha = 0.22f),
                selectedContentColor = colors.accent,
                focusedSelectedContainerColor = colors.accent,
                focusedSelectedContentColor = colors.onAccent,
            ),
        scale =
            SelectableSurfaceDefaults.scale(
                focusedScale = 1.03f,
                focusedSelectedScale = 1.03f,
            ),
        border =
            SelectableSurfaceDefaults.border(
                border = defaultBorder,
                selectedBorder = selectedBorder,
                focusedBorder = focusedBorder,
                focusedSelectedBorder = PILL_FOCUSED_BORDER,
            ),
        glow = SelectableSurfaceDefaults.glow(),
        modifier = modifier,
    ) {
        if (leadingIcon != null) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        } else {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
            )
        }
    }
}

@Composable
internal fun TvSearchTrigger(
    placeholder: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = ButterfinTheme.colors
    val shape = PILL_SHAPE
    val defaultBorder =
        remember(colors.subtleBorder) {
            Border(BorderStroke(1.dp, colors.subtleBorder.copy(alpha = 0.85f)), shape = PILL_SHAPE)
        }
    val focusedBorder =
        remember(colors.accent) {
            Border(BorderStroke(2.dp, colors.accent), shape = PILL_SHAPE)
        }
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(shape = shape),
        colors =
            ClickableSurfaceDefaults.colors(
                containerColor = colors.railSurface.copy(alpha = 0.86f),
                contentColor = colors.mutedText,
                focusedContainerColor = colors.cardPlaceholder,
                focusedContentColor = Color.White,
            ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.03f),
        border =
            ClickableSurfaceDefaults.border(
                border = defaultBorder,
                focusedBorder = focusedBorder,
            ),
        glow = ClickableSurfaceDefaults.glow(),
        modifier = modifier.height(40.dp),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxHeight()
                    .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = ButterfinIcons.Search,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = placeholder,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun TvBackdropScrim(
    backdropUrl: String?,
    contentDescription: String,
    modifier: Modifier = Modifier,
    crossfadeMs: Int = 200,
    fillBackgroundWhenEmpty: Boolean = true,
) {
    val background = ButterfinTheme.colors.background
    Box(
        modifier =
            modifier.then(
                if (backdropUrl == null && fillBackgroundWhenEmpty) {
                    Modifier.background(background)
                } else {
                    Modifier
                },
            ),
    ) {
        if (backdropUrl != null) {
            MediaArtwork(
                url = backdropUrl,
                contentDescription = contentDescription,
                showPlaceholder = false,
                modifier = Modifier.fillMaxSize(),
                crossfadeMs = crossfadeMs,
            )
            Spacer(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .drawWithCache {
                            val horizontal =
                                Brush.horizontalGradient(
                                    0.0f to background.copy(alpha = 0.96f),
                                    0.32f to background.copy(alpha = 0.88f),
                                    0.62f to background.copy(alpha = 0.36f),
                                    1.0f to background.copy(alpha = 0.10f),
                                )
                            val vertical =
                                Brush.verticalGradient(
                                    0.0f to background.copy(alpha = 0.20f),
                                    0.42f to background.copy(alpha = 0.28f),
                                    0.74f to background.copy(alpha = 0.80f),
                                    1.0f to background,
                                )
                            onDrawBehind {
                                drawRect(brush = horizontal)
                                drawRect(brush = vertical)
                            }
                        },
            )
        }
    }
}
