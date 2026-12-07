package dev.butterfin.app.ui.player

import android.graphics.Typeface
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.text.style.UnderlineSpan
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.text.Cue
import dev.butterfin.app.R
import dev.butterfin.app.ui.shared.ButterfinTheme
import uniffi.butterfin_core.SubtitleBackground
import uniffi.butterfin_core.SubtitleColor
import uniffi.butterfin_core.SubtitleEdge
import uniffi.butterfin_core.SubtitlePosition
import uniffi.butterfin_core.SubtitleSize
import uniffi.butterfin_core.SubtitleStyle
import kotlin.math.min
import kotlin.math.roundToInt
import android.text.Layout as AndroidTextLayout

private val SUBTITLE_PILL_SHAPE = RoundedCornerShape(6.dp)
private val SUBTITLE_PREVIEW_SHAPE = RoundedCornerShape(12.dp)
private val SUBTITLE_COLOR_WHITE = Color.White
private val SUBTITLE_COLOR_YELLOW = Color(0xFFFFEB3B)
private val SUBTITLE_COLOR_CYAN = Color(0xFF67E8F9)
private val SUBTITLE_COLOR_LIGHT_GRAY = Color(0xFFD4D4D8)
private val SUBTITLE_BG_SEMI = Color.Black.copy(alpha = 0.62f)
private val SUBTITLE_BG_OPAQUE = Color.Black.copy(alpha = 0.90f)
private val SUBTITLE_SHADOW_COLOR = Color.Black.copy(alpha = 0.90f)
private val PREVIEW_TOP_COLOR = Color(0xFF283042)
private val PREVIEW_BOTTOM_COLOR = Color(0xFF141822)
private const val HUD_LIFT_DURATION_MS = 180
private const val DEFAULT_BITMAP_BOTTOM_FRACTION = 0.92f
private const val OUTLINE_STROKE_MITER = 4f
internal const val SUBTITLE_PREVIEW_TEST_TAG = "subtitle-style-preview"

internal data class FrameBounds(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
)

private data class PreparedBitmapCue(
    val cue: Cue,
    val imageBitmap: ImageBitmap,
)

private data class PreparedTextCue(
    val text: AnnotatedString,
    val textAlign: TextAlign,
    val topAnchored: Boolean,
)

@Composable
internal fun PlayerSubtitleOverlay(
    cueHolder: SubtitleCueHolder,
    style: SubtitleStyle,
    isTv: Boolean,
    hudVisible: Boolean,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    bottomOverlayClearance: Dp = 0.dp,
) {
    val cues = cueHolder.cues
    if (cues.isEmpty()) return

    val bitmapCues =
        remember(cues) {
            cues.mapNotNull { cue ->
                val bmp = cue.bitmap
                if (bmp != null && bmp.width > 0 && bmp.height > 0) {
                    PreparedBitmapCue(cue = cue, imageBitmap = bmp.asImageBitmap())
                } else {
                    null
                }
            }
        }
    val textCues =
        remember(cues) {
            cues.mapNotNull { cue ->
                if (cue.bitmap != null) return@mapNotNull null
                val raw = cue.text ?: return@mapNotNull null
                if (raw.isBlank()) return@mapNotNull null
                PreparedTextCue(
                    text = cueTextToAnnotatedString(raw),
                    textAlign = cueTextAlign(cue.textAlignment),
                    topAnchored = isTopAnchoredCue(cue),
                )
            }
        }
    if (bitmapCues.isEmpty() && textCues.isEmpty()) return

    val density = LocalDensity.current
    val baseBottomMargin = if (compact) 8.dp else subtitleBottomMargin(style.position, isTv)
    val hudBottomClearance = if (isTv) 152.dp else 116.dp
    val effectiveBottomClearance =
        when {
            hudVisible -> hudBottomClearance
            bottomOverlayClearance > 0.dp -> bottomOverlayClearance
            else -> 0.dp
        }
    val targetBottomLiftPx =
        with(density) {
            (effectiveBottomClearance - baseBottomMargin).coerceAtLeast(0.dp).toPx()
        }
    val targetTopShiftPx =
        with(density) {
            (if (isTv) 64.dp else 56.dp).toPx()
        }
    val bottomLiftPx =
        animateFloatAsState(
            targetValue = if (effectiveBottomClearance > 0.dp) targetBottomLiftPx else 0f,
            animationSpec = tween(durationMillis = HUD_LIFT_DURATION_MS),
            label = "subtitleBottomHudLift",
        )
    val topShiftPx =
        animateFloatAsState(
            targetValue = if (hudVisible) targetTopShiftPx else 0f,
            animationSpec = tween(durationMillis = HUD_LIFT_DURATION_MS),
            label = "subtitleTopHudShift",
        )

    Box(modifier = modifier) {
        if (bitmapCues.isNotEmpty()) {
            BitmapCueLayer(
                cues = bitmapCues,
                videoAspectRatio = cueHolder.videoAspectRatio,
                modifier = Modifier.fillMaxSize(),
            )
        }

        if (textCues.isNotEmpty()) {
            val topCues = remember(textCues) { textCues.filter { it.topAnchored } }
            val bottomCues = remember(textCues) { textCues.filter { !it.topAnchored } }
            val horizontalMargin =
                when {
                    compact -> 8.dp
                    isTv -> 64.dp
                    else -> 20.dp
                }
            val maxCueWidth = if (isTv) 780.dp else 560.dp

            if (topCues.isNotEmpty()) {
                Column(
                    modifier =
                        Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .then(
                                if (isTv || compact) {
                                    Modifier
                                } else {
                                    Modifier
                                        .windowInsetsPadding(
                                            WindowInsets.displayCutout.only(
                                                WindowInsetsSides.Top + WindowInsetsSides.Horizontal,
                                            ),
                                        ).statusBarsPadding()
                                },
                            ).padding(
                                start = horizontalMargin,
                                end = horizontalMargin,
                                top =
                                    when {
                                        compact -> 6.dp
                                        isTv -> 28.dp
                                        else -> 14.dp
                                    },
                            ).graphicsLayer { translationY = topShiftPx.value },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 4.dp),
                ) {
                    for (cue in topCues) {
                        SubtitleCueText(
                            text = cue.text,
                            style = style,
                            isTv = isTv,
                            textAlign = cue.textAlign,
                            compact = compact,
                            modifier = Modifier.widthIn(max = maxCueWidth),
                        )
                    }
                }
            }

            if (bottomCues.isNotEmpty()) {
                Column(
                    modifier =
                        Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .then(
                                if (isTv || compact) {
                                    Modifier
                                } else {
                                    Modifier
                                        .windowInsetsPadding(
                                            WindowInsets.displayCutout.only(
                                                WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal,
                                            ),
                                        ).navigationBarsPadding()
                                },
                            ).padding(
                                start = horizontalMargin,
                                end = horizontalMargin,
                                bottom = baseBottomMargin,
                            ).graphicsLayer { translationY = -bottomLiftPx.value },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 4.dp),
                ) {
                    for (cue in bottomCues) {
                        SubtitleCueText(
                            text = cue.text,
                            style = style,
                            isTv = isTv,
                            textAlign = cue.textAlign,
                            compact = compact,
                            modifier = Modifier.widthIn(max = maxCueWidth),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BitmapCueLayer(
    cues: List<PreparedBitmapCue>,
    videoAspectRatio: Float?,
    modifier: Modifier = Modifier,
) {
    Layout(
        content = {
            for (item in cues) {
                Image(
                    bitmap = item.imageBitmap,
                    contentDescription = null,
                    contentScale = ContentScale.FillBounds,
                )
            }
        },
        modifier = modifier,
    ) { measurables, constraints ->
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        if (width <= 0 || height <= 0) {
            return@Layout layout(width, height) {}
        }
        val frame =
            computeFittedFrameBounds(
                containerWidth = width.toFloat(),
                containerHeight = height.toFloat(),
                videoAspectRatio = videoAspectRatio,
            )
        val placements =
            measurables.mapIndexed { index, measurable ->
                val rect = computeBitmapCueRect(cues[index].cue, frame)
                val placeable =
                    measurable.measure(
                        Constraints.fixed(
                            width = rect.width.roundToInt().coerceAtLeast(1),
                            height = rect.height.roundToInt().coerceAtLeast(1),
                        ),
                    )
                Triple(placeable, rect.left.roundToInt(), rect.top.roundToInt())
            }
        layout(width, height) {
            for ((placeable, x, y) in placements) {
                placeable.place(x, y)
            }
        }
    }
}

@Composable
internal fun SubtitleCueText(
    text: AnnotatedString,
    style: SubtitleStyle,
    isTv: Boolean,
    modifier: Modifier = Modifier,
    textAlign: TextAlign = TextAlign.Center,
    compact: Boolean = false,
) {
    val density = LocalDensity.current
    val (fontSize, lineHeight) = subtitleFontMetrics(style.size, isTv, compact)
    val textColor = subtitleTextColor(style.color)
    val backgroundColor = subtitleBackgroundColor(style.background)
    val horizontalPad =
        when {
            compact -> 6.dp
            isTv -> 14.dp
            else -> 10.dp
        }
    val verticalPad =
        when {
            compact -> 2.dp
            isTv -> 5.dp
            else -> 3.dp
        }

    val shadow =
        remember(style.edge, density) {
            when (style.edge) {
                SubtitleEdge.DROP_SHADOW -> {
                    with(density) {
                        Shadow(
                            color = SUBTITLE_SHADOW_COLOR,
                            offset = Offset(1.dp.toPx(), 1.5.dp.toPx()),
                            blurRadius = 3.dp.toPx(),
                        )
                    }
                }

                SubtitleEdge.NONE,
                SubtitleEdge.OUTLINE,
                -> {
                    null
                }
            }
        }

    val outlineStroke =
        remember(style.edge, isTv, density) {
            when (style.edge) {
                SubtitleEdge.OUTLINE -> {
                    with(density) {
                        Stroke(
                            width = (if (isTv) 3.5.dp else 2.5.dp).toPx(),
                            miter = OUTLINE_STROKE_MITER,
                            join = StrokeJoin.Round,
                        )
                    }
                }

                SubtitleEdge.NONE,
                SubtitleEdge.DROP_SHADOW,
                -> {
                    null
                }
            }
        }

    val baseTextStyle =
        TextStyle(
            fontSize = fontSize,
            lineHeight = lineHeight,
            fontWeight = FontWeight.Medium,
            textAlign = textAlign,
            shadow = shadow,
        )

    val containerModifier =
        if (style.background != SubtitleBackground.NONE) {
            modifier
                .background(backgroundColor, SUBTITLE_PILL_SHAPE)
                .padding(horizontal = horizontalPad, vertical = verticalPad)
        } else {
            modifier.padding(horizontal = horizontalPad, vertical = verticalPad)
        }

    Box(
        modifier = containerModifier,
        contentAlignment = Alignment.Center,
    ) {
        if (outlineStroke != null) {
            val strokeText = remember(text) { text.withoutForegroundColors() }
            Text(
                text = strokeText,
                color = Color.Black,
                style = baseTextStyle.copy(drawStyle = outlineStroke),
                modifier = Modifier.clearAndSetSemantics {},
            )
        }
        Text(
            text = text,
            color = textColor,
            style = baseTextStyle,
        )
    }
}

@Composable
internal fun SubtitleStylePreviewBox(
    style: SubtitleStyle,
    isTv: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = ButterfinTheme.colors
    val sample = stringResource(R.string.settings_subtitle_preview_sample)
    val sampleAnnotated = remember(sample) { AnnotatedString(sample) }
    val bottomMargin = subtitlePreviewBottomMargin(style.position, isTv)

    Box(
        modifier =
            modifier
                .testTag(SUBTITLE_PREVIEW_TEST_TAG)
                .height(if (isTv) 176.dp else 128.dp)
                .clip(SUBTITLE_PREVIEW_SHAPE)
                .drawWithCache {
                    val backdrop =
                        Brush.verticalGradient(
                            colors = listOf(PREVIEW_TOP_COLOR, PREVIEW_BOTTOM_COLOR),
                        )
                    onDrawBehind {
                        drawRect(backdrop)
                    }
                }.border(1.dp, colors.subtleBorder.copy(alpha = 0.55f), SUBTITLE_PREVIEW_SHAPE)
                .padding(
                    start = if (isTv) 16.dp else 12.dp,
                    end = if (isTv) 16.dp else 12.dp,
                    top = 8.dp,
                    bottom = bottomMargin,
                ),
        contentAlignment = Alignment.BottomCenter,
    ) {
        SubtitleCueText(
            text = sampleAnnotated,
            style = style,
            isTv = isTv,
        )
    }
}

@Composable
internal fun subtitleSizeLabel(size: SubtitleSize): String =
    stringResource(
        when (size) {
            SubtitleSize.SMALL -> R.string.settings_subtitle_size_small
            SubtitleSize.MEDIUM -> R.string.settings_subtitle_size_medium
            SubtitleSize.LARGE -> R.string.settings_subtitle_size_large
            SubtitleSize.EXTRA_LARGE -> R.string.settings_subtitle_size_extra_large
        },
    )

@Composable
internal fun subtitleColorLabel(color: SubtitleColor): String =
    stringResource(
        when (color) {
            SubtitleColor.WHITE -> R.string.settings_subtitle_color_white
            SubtitleColor.YELLOW -> R.string.settings_subtitle_color_yellow
            SubtitleColor.CYAN -> R.string.settings_subtitle_color_cyan
            SubtitleColor.LIGHT_GRAY -> R.string.settings_subtitle_color_light_gray
        },
    )

@Composable
internal fun subtitleBackgroundLabel(background: SubtitleBackground): String =
    stringResource(
        when (background) {
            SubtitleBackground.NONE -> R.string.settings_subtitle_background_none
            SubtitleBackground.SEMI_TRANSPARENT -> R.string.settings_subtitle_background_semi_transparent
            SubtitleBackground.OPAQUE -> R.string.settings_subtitle_background_opaque
        },
    )

@Composable
internal fun subtitleEdgeLabel(edge: SubtitleEdge): String =
    stringResource(
        when (edge) {
            SubtitleEdge.NONE -> R.string.settings_subtitle_edge_none
            SubtitleEdge.DROP_SHADOW -> R.string.settings_subtitle_edge_drop_shadow
            SubtitleEdge.OUTLINE -> R.string.settings_subtitle_edge_outline
        },
    )

@Composable
internal fun subtitlePositionLabel(position: SubtitlePosition): String =
    stringResource(
        when (position) {
            SubtitlePosition.LOW -> R.string.settings_subtitle_position_low
            SubtitlePosition.DEFAULT -> R.string.settings_subtitle_position_default
            SubtitlePosition.RAISED -> R.string.settings_subtitle_position_raised
        },
    )

internal fun cueTextToAnnotatedString(text: CharSequence): AnnotatedString {
    val raw = text.toString()
    val length = raw.length
    if (text !is Spanned || length == 0) {
        return AnnotatedString(raw)
    }
    return buildAnnotatedString {
        append(raw)
        for (span in text.getSpans(0, length, Any::class.java)) {
            val start = text.getSpanStart(span).coerceIn(0, length)
            val end = text.getSpanEnd(span).coerceIn(0, length)
            if (start >= end) continue
            val style =
                when (span) {
                    is StyleSpan -> {
                        when (span.style) {
                            Typeface.BOLD -> {
                                SpanStyle(fontWeight = FontWeight.Bold)
                            }

                            Typeface.ITALIC -> {
                                SpanStyle(fontStyle = FontStyle.Italic)
                            }

                            Typeface.BOLD_ITALIC -> {
                                SpanStyle(
                                    fontWeight = FontWeight.Bold,
                                    fontStyle = FontStyle.Italic,
                                )
                            }

                            else -> {
                                null
                            }
                        }
                    }

                    is UnderlineSpan -> {
                        SpanStyle(textDecoration = TextDecoration.Underline)
                    }

                    is StrikethroughSpan -> {
                        SpanStyle(textDecoration = TextDecoration.LineThrough)
                    }

                    is ForegroundColorSpan -> {
                        SpanStyle(color = Color(span.foregroundColor))
                    }

                    else -> {
                        null
                    }
                }
            if (style != null) {
                addStyle(style, start, end)
            }
        }
    }
}

internal fun isTopAnchoredCue(cue: Cue): Boolean {
    if (cue.line == Cue.DIMEN_UNSET || !cue.line.isFinite()) return false
    return when (cue.lineType) {
        Cue.LINE_TYPE_NUMBER -> cue.line >= 0f
        else -> cue.line < 0.5f
    }
}

internal fun computeFittedFrameBounds(
    containerWidth: Float,
    containerHeight: Float,
    videoAspectRatio: Float?,
): FrameBounds {
    if (containerWidth <= 0f || containerHeight <= 0f) {
        return FrameBounds(0f, 0f, 0f, 0f)
    }
    if (videoAspectRatio == null || !videoAspectRatio.isFinite() || videoAspectRatio <= 0f) {
        return FrameBounds(0f, 0f, containerWidth, containerHeight)
    }
    val containerAspect = containerWidth / containerHeight
    return if (videoAspectRatio > containerAspect) {
        val fittedHeight = containerWidth / videoAspectRatio
        FrameBounds(
            left = 0f,
            top = (containerHeight - fittedHeight) / 2f,
            width = containerWidth,
            height = fittedHeight,
        )
    } else {
        val fittedWidth = containerHeight * videoAspectRatio
        FrameBounds(
            left = (containerWidth - fittedWidth) / 2f,
            top = 0f,
            width = fittedWidth,
            height = containerHeight,
        )
    }
}

internal fun computeBitmapCueRect(
    cue: Cue,
    frame: FrameBounds,
): FrameBounds {
    val bitmap = cue.bitmap
    if (bitmap == null || bitmap.width <= 0 || bitmap.height <= 0 || frame.width <= 0f || frame.height <= 0f) {
        return FrameBounds(frame.left, frame.top, 0f, 0f)
    }
    val bmpWidth = bitmap.width.toFloat()
    val bmpHeight = bitmap.height.toFloat()
    val bmpAspect = bmpWidth / bmpHeight
    val hasSize = cue.size != Cue.DIMEN_UNSET && cue.size.isFinite() && cue.size > 0f
    val hasHeight = cue.bitmapHeight != Cue.DIMEN_UNSET && cue.bitmapHeight.isFinite() && cue.bitmapHeight > 0f

    val rawWidth: Float
    val rawHeight: Float
    when {
        hasSize && hasHeight -> {
            rawWidth = frame.width * cue.size
            rawHeight = frame.height * cue.bitmapHeight
        }

        hasSize -> {
            val desiredWidth = frame.width * cue.size
            val desiredHeight = desiredWidth / bmpAspect
            val scale = min(frame.width / desiredWidth, frame.height / desiredHeight).coerceAtMost(1f)
            rawWidth = desiredWidth * scale
            rawHeight = desiredHeight * scale
        }

        hasHeight -> {
            val desiredHeight = frame.height * cue.bitmapHeight
            val desiredWidth = desiredHeight * bmpAspect
            val scale = min(frame.width / desiredWidth, frame.height / desiredHeight).coerceAtMost(1f)
            rawWidth = desiredWidth * scale
            rawHeight = desiredHeight * scale
        }

        else -> {
            val scale = min(frame.width / bmpWidth, frame.height / bmpHeight).coerceAtMost(1f)
            rawWidth = bmpWidth * scale
            rawHeight = bmpHeight * scale
        }
    }

    val targetWidth = rawWidth.coerceIn(1f, frame.width.coerceAtLeast(1f))
    val targetHeight = rawHeight.coerceIn(1f, frame.height.coerceAtLeast(1f))

    val rawLeft =
        if (cue.position != Cue.DIMEN_UNSET && cue.position.isFinite()) {
            val anchorX = frame.left + cue.position * frame.width
            when (cue.positionAnchor) {
                Cue.ANCHOR_TYPE_END -> anchorX - targetWidth
                Cue.ANCHOR_TYPE_MIDDLE -> anchorX - targetWidth / 2f
                else -> anchorX
            }
        } else {
            frame.left + (frame.width - targetWidth) / 2f
        }

    val rawTop =
        if (cue.line != Cue.DIMEN_UNSET && cue.line.isFinite()) {
            val anchorY = frame.top + cue.line * frame.height
            when (cue.lineAnchor) {
                Cue.ANCHOR_TYPE_END -> anchorY - targetHeight
                Cue.ANCHOR_TYPE_MIDDLE -> anchorY - targetHeight / 2f
                else -> anchorY
            }
        } else {
            frame.top + frame.height * DEFAULT_BITMAP_BOTTOM_FRACTION - targetHeight
        }

    val maxLeft = (frame.left + frame.width - targetWidth).coerceAtLeast(frame.left)
    val maxTop = (frame.top + frame.height - targetHeight).coerceAtLeast(frame.top)
    return FrameBounds(
        left = rawLeft.coerceIn(frame.left, maxLeft),
        top = rawTop.coerceIn(frame.top, maxTop),
        width = targetWidth,
        height = targetHeight,
    )
}

private fun subtitleFontMetrics(
    size: SubtitleSize,
    isTv: Boolean,
    compact: Boolean = false,
): Pair<TextUnit, TextUnit> =
    when {
        compact -> {
            when (size) {
                SubtitleSize.SMALL -> 9.sp to 12.sp
                SubtitleSize.MEDIUM -> 10.sp to 13.sp
                SubtitleSize.LARGE -> 11.sp to 15.sp
                SubtitleSize.EXTRA_LARGE -> 12.sp to 16.sp
            }
        }

        isTv -> {
            when (size) {
                SubtitleSize.SMALL -> 20.sp to 26.sp
                SubtitleSize.MEDIUM -> 26.sp to 34.sp
                SubtitleSize.LARGE -> 32.sp to 42.sp
                SubtitleSize.EXTRA_LARGE -> 38.sp to 48.sp
            }
        }

        else -> {
            when (size) {
                SubtitleSize.SMALL -> 14.sp to 19.sp
                SubtitleSize.MEDIUM -> 17.sp to 23.sp
                SubtitleSize.LARGE -> 21.sp to 28.sp
                SubtitleSize.EXTRA_LARGE -> 26.sp to 34.sp
            }
        }
    }

private fun subtitleTextColor(color: SubtitleColor): Color =
    when (color) {
        SubtitleColor.WHITE -> SUBTITLE_COLOR_WHITE
        SubtitleColor.YELLOW -> SUBTITLE_COLOR_YELLOW
        SubtitleColor.CYAN -> SUBTITLE_COLOR_CYAN
        SubtitleColor.LIGHT_GRAY -> SUBTITLE_COLOR_LIGHT_GRAY
    }

private fun subtitleBackgroundColor(background: SubtitleBackground): Color =
    when (background) {
        SubtitleBackground.NONE -> Color.Transparent
        SubtitleBackground.SEMI_TRANSPARENT -> SUBTITLE_BG_SEMI
        SubtitleBackground.OPAQUE -> SUBTITLE_BG_OPAQUE
    }

private fun subtitleBottomMargin(
    position: SubtitlePosition,
    isTv: Boolean,
): Dp =
    if (isTv) {
        when (position) {
            SubtitlePosition.LOW -> 20.dp
            SubtitlePosition.DEFAULT -> 44.dp
            SubtitlePosition.RAISED -> 78.dp
        }
    } else {
        when (position) {
            SubtitlePosition.LOW -> 12.dp
            SubtitlePosition.DEFAULT -> 26.dp
            SubtitlePosition.RAISED -> 52.dp
        }
    }

private fun subtitlePreviewBottomMargin(
    position: SubtitlePosition,
    isTv: Boolean,
): Dp =
    if (isTv) {
        when (position) {
            SubtitlePosition.LOW -> 8.dp
            SubtitlePosition.DEFAULT -> 20.dp
            SubtitlePosition.RAISED -> 34.dp
        }
    } else {
        when (position) {
            SubtitlePosition.LOW -> 6.dp
            SubtitlePosition.DEFAULT -> 18.dp
            SubtitlePosition.RAISED -> 32.dp
        }
    }

private fun cueTextAlign(alignment: AndroidTextLayout.Alignment?): TextAlign =
    when (alignment) {
        AndroidTextLayout.Alignment.ALIGN_NORMAL -> TextAlign.Start

        AndroidTextLayout.Alignment.ALIGN_OPPOSITE -> TextAlign.End

        AndroidTextLayout.Alignment.ALIGN_CENTER,
        null,
        -> TextAlign.Center
    }

private fun AnnotatedString.withoutForegroundColors(): AnnotatedString {
    val filtered =
        spanStyles.mapNotNull { range ->
            val item = range.item
            if (item.color == Color.Unspecified) {
                range
            } else {
                val stripped = item.copy(color = Color.Unspecified)
                if (stripped == SpanStyle()) null else range.copy(item = stripped)
            }
        }
    return AnnotatedString(
        text = text,
        spanStyles = filtered,
        paragraphStyles = paragraphStyles,
    )
}
