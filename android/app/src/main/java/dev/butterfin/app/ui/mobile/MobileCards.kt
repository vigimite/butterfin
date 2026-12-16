package dev.butterfin.app.ui.mobile

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.butterfin.app.R
import dev.butterfin.app.ui.shared.ButterfinIcons
import dev.butterfin.app.ui.shared.ButterfinTheme
import dev.butterfin.app.ui.shared.MOBILE_MEDIA_CARD_TITLE_STYLE
import dev.butterfin.app.ui.shared.MediaThumbnailBox
import dev.butterfin.app.ui.shared.itemSubtitleText
import dev.butterfin.app.ui.shared.remainingBadgeText
import dev.butterfin.app.ui.shared.unwatchedCountBadge
import uniffi.butterfin_core.CardAspect
import uniffi.butterfin_core.MediaCard

private val CARD_SHAPE = RoundedCornerShape(10.dp)
internal val MOBILE_POSTER_CARD_WIDTH = 124.dp
internal val MOBILE_HOME_POSTER_CARD_WIDTH = 132.dp
internal val MOBILE_LANDSCAPE_CARD_WIDTH = 220.dp
internal val MOBILE_LANDSCAPE_CARD_HEIGHT = 124.dp
internal val MOBILE_OVERLAY_LANDSCAPE_CARD_WIDTH = 264.dp
internal val MOBILE_OVERLAY_LANDSCAPE_CARD_HEIGHT = 148.dp
private const val MOBILE_POSTER_HEIGHT_RATIO = 1.5f

internal enum class MobileCardCaptionMode {
    Standard,
    Overlay,
}

@Composable
internal fun MobileMediaCard(
    card: MediaCard,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    forcePoster: Boolean = false,
    fillWidth: Boolean = forcePoster,
    captionMode: MobileCardCaptionMode = MobileCardCaptionMode.Standard,
    posterWidth: Dp = MOBILE_POSTER_CARD_WIDTH,
) {
    val usePoster =
        forcePoster ||
            when (card.aspect) {
                CardAspect.POSTER -> true
                CardAspect.BACKDROP -> false
            }
    val (cardWidth, artworkHeight) =
        if (usePoster) {
            posterWidth to (posterWidth * MOBILE_POSTER_HEIGHT_RATIO)
        } else {
            when (captionMode) {
                MobileCardCaptionMode.Overlay -> {
                    MOBILE_OVERLAY_LANDSCAPE_CARD_WIDTH to MOBILE_OVERLAY_LANDSCAPE_CARD_HEIGHT
                }

                MobileCardCaptionMode.Standard -> {
                    MOBILE_LANDSCAPE_CARD_WIDTH to MOBILE_LANDSCAPE_CARD_HEIGHT
                }
            }
        }

    when (captionMode) {
        MobileCardCaptionMode.Overlay -> {
            val boxModifier =
                if (fillWidth) {
                    modifier
                        .fillMaxWidth()
                        .aspectRatio(if (usePoster) 2f / 3f else 16f / 9f)
                } else {
                    modifier
                        .width(cardWidth)
                        .height(artworkHeight)
                }
            Box(
                modifier =
                    boxModifier
                        .clip(CARD_SHAPE)
                        .combinedClickable(onClick = onClick, onLongClick = onLongClick),
            ) {
                MediaThumbnailBox(
                    imageUrl = card.imageUrl,
                    contentDescription = "",
                    mediaKind = card.kind,
                    placeholderTitle = null,
                    isPlayed = card.isPlayed,
                    isFavorite = card.isFavorite,
                    remainingBadge = remainingBadgeText(card.badge),
                    unwatchedCount = unwatchedCountBadge(card.badge),
                    progressFraction = card.progressFraction,
                    overlayCaptionTitle = card.title,
                    overlayCaptionSubtitle = itemSubtitleText(card.subtitle, includeYear = false),
                    modifier = Modifier.fillMaxSize(),
                )
                MobileDownloadStatusBadge(
                    itemId = card.id,
                    mediaKind = card.kind,
                    modifier =
                        Modifier
                            .align(Alignment.TopStart)
                            .padding(start = if (card.isFavorite) 34.dp else 6.dp, top = 6.dp),
                )
            }
        }

        MobileCardCaptionMode.Standard -> {
            val cardModifier =
                if (fillWidth) {
                    modifier.fillMaxWidth()
                } else {
                    modifier.width(cardWidth)
                }
            val artworkModifier =
                if (fillWidth) {
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(if (usePoster) 2f / 3f else 16f / 9f)
                } else {
                    Modifier
                        .fillMaxWidth()
                        .height(artworkHeight)
                }

            Column(
                modifier =
                    cardModifier
                        .combinedClickable(onClick = onClick, onLongClick = onLongClick),
            ) {
                Box(modifier = artworkModifier.clip(CARD_SHAPE)) {
                    MediaThumbnailBox(
                        imageUrl = card.imageUrl,
                        contentDescription = card.title,
                        mediaKind = card.kind,
                        placeholderTitle = card.title,
                        isPlayed = card.isPlayed,
                        isFavorite = card.isFavorite,
                        remainingBadge = remainingBadgeText(card.badge),
                        unwatchedCount = unwatchedCountBadge(card.badge),
                        progressFraction = card.progressFraction,
                        modifier = Modifier.fillMaxSize(),
                    )
                    MobileDownloadStatusBadge(
                        itemId = card.id,
                        mediaKind = card.kind,
                        modifier =
                            Modifier
                                .align(Alignment.BottomEnd)
                                .padding(end = 6.dp, bottom = 12.dp),
                    )
                }
                val cardChrome = ButterfinTheme.cardChrome
                Spacer(Modifier.height(6.dp))
                BasicText(
                    text = card.title,
                    style = MOBILE_MEDIA_CARD_TITLE_STYLE,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val subtitle = itemSubtitleText(card.subtitle)
                if (!subtitle.isNullOrBlank()) {
                    BasicText(
                        text = subtitle,
                        style = cardChrome.mobileSubtitleStyle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
internal fun MobileBackButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    IconButton(
        onClick = onClick,
        modifier = modifier,
    ) {
        Icon(
            imageVector = ButterfinIcons.ArrowBack,
            contentDescription = stringResource(R.string.action_back),
        )
    }
}
