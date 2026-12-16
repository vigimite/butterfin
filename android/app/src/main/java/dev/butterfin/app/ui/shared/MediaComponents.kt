package dev.butterfin.app.ui.shared

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.createBitmap
import androidx.tv.material3.Border
import androidx.tv.material3.CardBorder
import androidx.tv.material3.CardDefaults
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import dev.butterfin.app.R
import dev.butterfin.app.state.AppEvent
import dev.butterfin.app.state.FavoritesSection
import dev.butterfin.app.state.ItemContextMenu
import dev.butterfin.app.state.LibraryScanState
import dev.butterfin.app.state.isDefaultHomeLayout
import dev.butterfin.app.state.reconcileHomeLayoutSections
import kotlinx.coroutines.flow.distinctUntilChanged
import uniffi.butterfin_core.AccentPalette
import uniffi.butterfin_core.AudioChannelLayout
import uniffi.butterfin_core.AudioNormalizationMode
import uniffi.butterfin_core.AudioTrack
import uniffi.butterfin_core.BitrateOption
import uniffi.butterfin_core.CardBadge
import uniffi.butterfin_core.EpisodeItem
import uniffi.butterfin_core.HomeLayoutPreferences
import uniffi.butterfin_core.HomeSectionId
import uniffi.butterfin_core.ItemDetail
import uniffi.butterfin_core.ItemMetadata
import uniffi.butterfin_core.ItemSubtitle
import uniffi.butterfin_core.LanguageOption
import uniffi.butterfin_core.LibraryFilters
import uniffi.butterfin_core.LibrarySortBy
import uniffi.butterfin_core.LibrarySummary
import uniffi.butterfin_core.MediaBadges
import uniffi.butterfin_core.MediaKind
import uniffi.butterfin_core.MediaSegmentKind
import uniffi.butterfin_core.MediaVersionOption
import uniffi.butterfin_core.RailKind
import uniffi.butterfin_core.SearchScope
import uniffi.butterfin_core.SegmentSkipMode
import uniffi.butterfin_core.SegmentSkipPreferences
import uniffi.butterfin_core.SortOrder
import uniffi.butterfin_core.SubtitleMode
import uniffi.butterfin_core.SubtitleTrack
import uniffi.butterfin_core.VideoResolutionTier
import uniffi.butterfin_core.WatchStatusFilter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import androidx.compose.material3.Icon as M3Icon
import androidx.compose.material3.LocalContentColor as M3LocalContentColor
import androidx.compose.material3.MaterialTheme as M3MaterialTheme
import androidx.compose.material3.Typography as M3Typography
import androidx.compose.material3.darkColorScheme as m3DarkColorScheme
import androidx.tv.material3.MaterialTheme as TvMaterialTheme
import androidx.tv.material3.Typography as TvTypography
import androidx.tv.material3.darkColorScheme as tvDarkColorScheme

private const val PAGINATION_PREFETCH_THRESHOLD = 30
private val BUTTERFIN_MARK_BACKGROUND = Color(0xFFFFF8E1)
private val THUMBNAIL_BADGE_BACKGROUND = Color.Black.copy(alpha = 0.72f)
private val PROGRESS_BAR_TRACK_COLOR = Color.White.copy(alpha = 0.24f)
internal val FAVORITE_BADGE_TINT = Color(0xFFF47265)
private val REMAINING_BADGE_SHAPE = RoundedCornerShape(999.dp)
private val PROGRESS_BAR_SHAPE = RoundedCornerShape(999.dp)
private val SPEC_BADGE_SHAPE = RoundedCornerShape(6.dp)
internal val GENRE_PILL_SHAPE = RoundedCornerShape(999.dp)
private val FAVORITE_BADGE_CLEARANCE = Modifier.padding(start = 28.dp)
internal const val MEDIA_ARTWORK_PLACEHOLDER_TEST_TAG = "media_artwork_placeholder"
internal const val MEDIA_ARTWORK_PLACEHOLDER_TITLE_TEST_TAG = "media_artwork_placeholder_title"
private val OVERLAY_CAPTION_TITLE_STYLE =
    TextStyle(
        color = Color.White,
        fontSize = 13.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.SemiBold,
    )
private val OVERLAY_CAPTION_SUBTITLE_STYLE =
    TextStyle(
        color = Color.White.copy(alpha = 0.78f),
        fontSize = 11.sp,
        lineHeight = 14.sp,
        fontWeight = FontWeight.Normal,
    )
private val UNWATCHED_BADGE_TEXT_STYLE =
    TextStyle(
        color = Color.White,
        fontSize = 11.sp,
        lineHeight = 12.sp,
        fontWeight = FontWeight.SemiBold,
    )
private const val BUTTERFIN_MARK_CORNER_RATIO = 0.22f
private const val BUTTERFIN_MARK_FOREGROUND_SCALE = 1.35f
private const val BPS_PER_MBPS = 1_000_000L
private const val BPS_PER_KBPS = 1_000L
private const val MINUTES_PER_HOUR = 60
private const val MS_PER_SECOND = 1_000L
private const val SECONDS_PER_MINUTE = 60L
private const val SECONDS_PER_HOUR = 3_600L
internal const val AUDIO_OFFSET_MIN_MS = -5_000
internal const val AUDIO_OFFSET_MAX_MS = 5_000
internal const val AUDIO_OFFSET_STEP_MS = 25
internal const val SUBTITLE_OFFSET_MIN_MS = -30_000
internal const val SUBTITLE_OFFSET_MAX_MS = 30_000
internal const val SUBTITLE_OFFSET_STEP_MS = 100

@Immutable
data class ButterfinColors(
    val background: Color = Color(0xFF100D17),
    val railSurface: Color = Color(0xFF191525),
    val cardPlaceholder: Color = Color(0xFF272138),
    val accent: Color = Color(0xFFA78BFA),
    val onAccent: Color = Color(0xFF120C21),
    val mutedText: Color = Color(0xFFA8A0BF),
    val subtleBorder: Color = Color(0xFF403759),
)

fun butterfinColors(accent: AccentPalette): ButterfinColors =
    when (accent) {
        AccentPalette.BUTTER -> {
            ButterfinColors(
                background = Color(0xFF12100C),
                railSurface = Color(0xFF1C1913),
                cardPlaceholder = Color(0xFF2A251C),
                accent = Color(0xFFE8C15A),
                onAccent = Color(0xFF151107),
                mutedText = Color(0xFFB2A99A),
                subtleBorder = Color(0xFF443C2E),
            )
        }

        AccentPalette.SKY -> {
            ButterfinColors(
                background = Color(0xFF0A1017),
                railSurface = Color(0xFF121B26),
                cardPlaceholder = Color(0xFF1D2A3A),
                accent = Color(0xFF38BDF8),
                onAccent = Color(0xFF06131C),
                mutedText = Color(0xFF94A8BF),
                subtleBorder = Color(0xFF314359),
            )
        }

        AccentPalette.CORAL -> {
            ButterfinColors(
                background = Color(0xFF150E0F),
                railSurface = Color(0xFF201517),
                cardPlaceholder = Color(0xFF2F2023),
                accent = Color(0xFFF47265),
                onAccent = Color(0xFF1D0A09),
                mutedText = Color(0xFFB9A0A4),
                subtleBorder = Color(0xFF4D3539),
            )
        }

        AccentPalette.SAGE -> {
            ButterfinColors(
                background = Color(0xFF0B1310),
                railSurface = Color(0xFF131F1B),
                cardPlaceholder = Color(0xFF1E302A),
                accent = Color(0xFF6EE7B7),
                onAccent = Color(0xFF061A12),
                mutedText = Color(0xFF96B2A7),
                subtleBorder = Color(0xFF324C42),
            )
        }

        AccentPalette.LAVENDER -> {
            ButterfinColors(
                background = Color(0xFF100D17),
                railSurface = Color(0xFF191525),
                cardPlaceholder = Color(0xFF272138),
                accent = Color(0xFFA78BFA),
                onAccent = Color(0xFF120C21),
                mutedText = Color(0xFFA8A0BF),
                subtleBorder = Color(0xFF403759),
            )
        }

        AccentPalette.AMBER -> {
            ButterfinColors(
                background = Color(0xFF140F0A),
                railSurface = Color(0xFF1F1710),
                cardPlaceholder = Color(0xFF2F2319),
                accent = Color(0xFFF59E0B),
                onAccent = Color(0xFF1A1002),
                mutedText = Color(0xFFB7A494),
                subtleBorder = Color(0xFF4D3A2B),
            )
        }
    }

private const val AMBIENT_BITMAP_LONG_EDGE_PX = 64
private const val AMBIENT_BITMAP_SHORT_EDGE_PX = 36
private const val AMBIENT_BITMAP_CACHE_MAX_ENTRIES = 12

private data class AmbientBackgroundKey(
    val backgroundArgb: Int,
    val accentArgb: Int,
    val isLandscape: Boolean,
)

private val ambientBackgroundCache =
    object : LinkedHashMap<AmbientBackgroundKey, ImageBitmap>(AMBIENT_BITMAP_CACHE_MAX_ENTRIES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<AmbientBackgroundKey, ImageBitmap>?): Boolean =
            size > AMBIENT_BITMAP_CACHE_MAX_ENTRIES
    }

private fun cachedAmbientBackgroundBitmap(
    background: Color,
    accent: Color,
    isLandscape: Boolean,
): ImageBitmap {
    val key = AmbientBackgroundKey(background.toArgb(), accent.toArgb(), isLandscape)
    synchronized(ambientBackgroundCache) {
        ambientBackgroundCache[key]?.let { return it }
    }
    val width = if (isLandscape) AMBIENT_BITMAP_LONG_EDGE_PX else AMBIENT_BITMAP_SHORT_EDGE_PX
    val height = if (isLandscape) AMBIENT_BITMAP_SHORT_EDGE_PX else AMBIENT_BITMAP_LONG_EDGE_PX
    val bitmap = createBitmap(width, height)
    val canvas = Canvas(bitmap)
    canvas.drawColor(key.backgroundArgb)
    val maxDim = maxOf(width, height).toFloat()
    val paint =
        Paint(Paint.DITHER_FLAG).apply {
            shader =
                RadialGradient(
                    width * 0.85f,
                    height * 0.08f,
                    maxDim * 0.85f,
                    intArrayOf(
                        accent.copy(alpha = 0.12f).toArgb(),
                        accent.copy(alpha = 0.04f).toArgb(),
                        Color.Transparent.toArgb(),
                    ),
                    floatArrayOf(0.0f, 0.45f, 1.0f),
                    Shader.TileMode.CLAMP,
                )
        }
    canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
    bitmap.setHasAlpha(false)
    val imageBitmap = bitmap.asImageBitmap()
    synchronized(ambientBackgroundCache) {
        ambientBackgroundCache[key] = imageBitmap
    }
    return imageBitmap
}

fun Modifier.butterfinAmbientBackground(colors: ButterfinColors): Modifier =
    drawWithCache {
        val isLandscape = size.width >= size.height
        val bitmap = cachedAmbientBackgroundBitmap(colors.background, colors.accent, isLandscape)
        val dstSize =
            IntSize(
                width = size.width.roundToInt().coerceAtLeast(1),
                height = size.height.roundToInt().coerceAtLeast(1),
            )
        onDrawBehind {
            drawImage(
                image = bitmap,
                dstSize = dstSize,
                filterQuality = FilterQuality.Low,
            )
        }
    }

@Composable
fun accentLabel(accent: AccentPalette): String =
    stringResource(
        when (accent) {
            AccentPalette.BUTTER -> R.string.accent_butter
            AccentPalette.SKY -> R.string.accent_sky
            AccentPalette.CORAL -> R.string.accent_coral
            AccentPalette.SAGE -> R.string.accent_sage
            AccentPalette.LAVENDER -> R.string.accent_lavender
            AccentPalette.AMBER -> R.string.accent_amber
        },
    )

internal val SEGMENT_SKIP_KINDS: List<MediaSegmentKind> =
    listOf(
        MediaSegmentKind.INTRO,
        MediaSegmentKind.RECAP,
        MediaSegmentKind.OUTRO,
        MediaSegmentKind.PREVIEW,
        MediaSegmentKind.COMMERCIAL,
    )

internal val SEGMENT_SKIP_MODES: List<SegmentSkipMode> =
    listOf(
        SegmentSkipMode.ASK,
        SegmentSkipMode.AUTO_SKIP,
        SegmentSkipMode.OFF,
    )

internal fun SegmentSkipPreferences.modeFor(kind: MediaSegmentKind): SegmentSkipMode =
    when (kind) {
        MediaSegmentKind.INTRO -> intro
        MediaSegmentKind.RECAP -> recap
        MediaSegmentKind.OUTRO -> outro
        MediaSegmentKind.PREVIEW -> preview
        MediaSegmentKind.COMMERCIAL -> commercial
    }

internal fun SegmentSkipPreferences.withMode(
    kind: MediaSegmentKind,
    mode: SegmentSkipMode,
): SegmentSkipPreferences =
    when (kind) {
        MediaSegmentKind.INTRO -> copy(intro = mode)
        MediaSegmentKind.RECAP -> copy(recap = mode)
        MediaSegmentKind.OUTRO -> copy(outro = mode)
        MediaSegmentKind.PREVIEW -> copy(preview = mode)
        MediaSegmentKind.COMMERCIAL -> copy(commercial = mode)
    }

@Composable
internal fun segmentKindSettingsLabel(kind: MediaSegmentKind): String =
    stringResource(
        when (kind) {
            MediaSegmentKind.INTRO -> R.string.settings_segment_intro
            MediaSegmentKind.RECAP -> R.string.settings_segment_recap
            MediaSegmentKind.OUTRO -> R.string.settings_segment_outro
            MediaSegmentKind.PREVIEW -> R.string.settings_segment_preview
            MediaSegmentKind.COMMERCIAL -> R.string.settings_segment_commercial
        },
    )

@Composable
internal fun segmentSkipModeLabel(mode: SegmentSkipMode): String =
    stringResource(
        when (mode) {
            SegmentSkipMode.ASK -> R.string.settings_segment_mode_ask
            SegmentSkipMode.AUTO_SKIP -> R.string.settings_segment_mode_auto_skip
            SegmentSkipMode.OFF -> R.string.settings_segment_mode_off
        },
    )

internal val AUDIO_NORMALIZATION_MODES: List<AudioNormalizationMode> =
    listOf(
        AudioNormalizationMode.OFF,
        AudioNormalizationMode.DIALOGUE_BOOST,
        AudioNormalizationMode.NIGHT_MODE,
    )

internal fun AudioNormalizationMode.nextMode(): AudioNormalizationMode =
    when (this) {
        AudioNormalizationMode.OFF -> AudioNormalizationMode.DIALOGUE_BOOST
        AudioNormalizationMode.DIALOGUE_BOOST -> AudioNormalizationMode.NIGHT_MODE
        AudioNormalizationMode.NIGHT_MODE -> AudioNormalizationMode.OFF
    }

internal fun AudioNormalizationMode.previousMode(): AudioNormalizationMode =
    when (this) {
        AudioNormalizationMode.OFF -> AudioNormalizationMode.NIGHT_MODE
        AudioNormalizationMode.DIALOGUE_BOOST -> AudioNormalizationMode.OFF
        AudioNormalizationMode.NIGHT_MODE -> AudioNormalizationMode.DIALOGUE_BOOST
    }

@Composable
internal fun audioNormalizationModeLabel(mode: AudioNormalizationMode): String =
    stringResource(
        when (mode) {
            AudioNormalizationMode.OFF -> R.string.settings_audio_leveling_off
            AudioNormalizationMode.DIALOGUE_BOOST -> R.string.settings_audio_leveling_dialogue_boost
            AudioNormalizationMode.NIGHT_MODE -> R.string.settings_audio_leveling_night_mode
        },
    )

@Composable
internal fun audioNormalizationModeDescription(mode: AudioNormalizationMode): String =
    stringResource(
        when (mode) {
            AudioNormalizationMode.OFF -> R.string.settings_audio_leveling_desc_off
            AudioNormalizationMode.DIALOGUE_BOOST -> R.string.settings_audio_leveling_desc_dialogue_boost
            AudioNormalizationMode.NIGHT_MODE -> R.string.settings_audio_leveling_desc_night_mode
        },
    )

internal val SUBTITLE_MODES: List<SubtitleMode> =
    listOf(
        SubtitleMode.DEFAULT,
        SubtitleMode.SMART,
        SubtitleMode.ONLY_FORCED,
        SubtitleMode.ALWAYS,
        SubtitleMode.NONE,
    )

@Composable
internal fun subtitleModeLabel(mode: SubtitleMode): String =
    stringResource(
        when (mode) {
            SubtitleMode.DEFAULT -> R.string.settings_subtitle_mode_default
            SubtitleMode.SMART -> R.string.settings_subtitle_mode_smart
            SubtitleMode.ONLY_FORCED -> R.string.settings_subtitle_mode_only_forced
            SubtitleMode.ALWAYS -> R.string.settings_subtitle_mode_always
            SubtitleMode.NONE -> R.string.settings_subtitle_mode_none
        },
    )

@Composable
internal fun subtitleModeDescription(mode: SubtitleMode): String =
    stringResource(
        when (mode) {
            SubtitleMode.DEFAULT -> R.string.settings_subtitle_mode_desc_default
            SubtitleMode.SMART -> R.string.settings_subtitle_mode_desc_smart
            SubtitleMode.ONLY_FORCED -> R.string.settings_subtitle_mode_desc_only_forced
            SubtitleMode.ALWAYS -> R.string.settings_subtitle_mode_desc_always
            SubtitleMode.NONE -> R.string.settings_subtitle_mode_desc_none
        },
    )

internal fun resolveLanguageDisplayName(
    code: String?,
    availableLanguages: List<LanguageOption>,
    defaultLabel: String,
): String {
    val trimmed = code?.trim()?.takeIf { it.isNotEmpty() } ?: return defaultLabel
    return availableLanguages
        .firstOrNull { it.code.equals(trimmed, ignoreCase = true) }
        ?.displayName
        ?: trimmed.uppercase(Locale.ROOT)
}

@Composable
fun bitrateOptionLabel(option: BitrateOption): String {
    val bps =
        option.maxBitrateBps?.toLong()
            ?: return stringResource(R.string.quality_auto_original)
    return bitrateBpsLabel(bps)
}

@Composable
fun bitrateBpsLabel(bps: Long): String =
    when {
        bps >= BPS_PER_MBPS && bps % BPS_PER_MBPS == 0L -> {
            stringResource(R.string.bitrate_mbps, (bps / BPS_PER_MBPS).toInt())
        }

        bps >= BPS_PER_MBPS -> {
            stringResource(R.string.bitrate_mbps_decimal, bps.toDouble() / BPS_PER_MBPS.toDouble())
        }

        else -> {
            stringResource(
                R.string.bitrate_kbps,
                ((bps + BPS_PER_KBPS / 2L) / BPS_PER_KBPS).toInt().coerceAtLeast(1),
            )
        }
    }

@Composable
fun railTitle(kind: RailKind): String =
    when (kind) {
        RailKind.ContinueWatching -> stringResource(R.string.rail_continue_watching)
        RailKind.Downloads -> stringResource(R.string.home_rail_downloads)
        RailKind.Favorites -> stringResource(R.string.nav_favorites)
        RailKind.Collections -> stringResource(R.string.home_rail_collections)
        is RailKind.Latest -> stringResource(R.string.rail_latest_in, kind.libraryName)
    }

@Composable
internal fun homeSectionTitle(
    sectionId: HomeSectionId,
    libraryNamesById: Map<String, String>,
): String =
    when (sectionId) {
        HomeSectionId.ContinueWatching -> {
            stringResource(R.string.rail_continue_watching)
        }

        HomeSectionId.Downloads -> {
            stringResource(R.string.home_rail_downloads)
        }

        HomeSectionId.Favorites -> {
            stringResource(R.string.nav_favorites)
        }

        HomeSectionId.Collections -> {
            stringResource(R.string.home_rail_collections)
        }

        is HomeSectionId.LatestLibrary -> {
            val libraryName = libraryNamesById[sectionId.libraryId]
            if (libraryName != null) {
                stringResource(R.string.rail_latest_in, libraryName)
            } else {
                stringResource(R.string.rail_latest_library_fallback)
            }
        }
    }

@Composable
internal fun homeLayoutCustomSummary(
    preferences: HomeLayoutPreferences,
    libraries: List<LibrarySummary>,
    includeDownloads: Boolean = false,
): String? {
    val resolved =
        remember(preferences, libraries, includeDownloads) {
            reconcileHomeLayoutSections(preferences, libraries, includeDownloads = includeDownloads)
        }
    val isDefault =
        remember(preferences, libraries, includeDownloads) {
            isDefaultHomeLayout(preferences, libraries, includeDownloads = includeDownloads)
        }
    return if (isDefault) {
        null
    } else {
        val visibleCount = resolved.count { it.visible }
        pluralStringResource(
            R.plurals.settings_home_layout_summary_visible,
            visibleCount,
            visibleCount,
            resolved.size,
        )
    }
}

@Composable
internal fun homeLayoutSummary(
    preferences: HomeLayoutPreferences,
    libraries: List<LibrarySummary>,
    includeDownloads: Boolean = false,
): String =
    homeLayoutCustomSummary(preferences, libraries, includeDownloads = includeDownloads)
        ?: stringResource(R.string.settings_home_layout_summary_default)

@Composable
fun favoritesSectionLabel(section: FavoritesSection): String =
    stringResource(
        when (section) {
            FavoritesSection.All -> R.string.favorites_tab_all
            FavoritesSection.Movies -> R.string.favorites_tab_movies
            FavoritesSection.Series -> R.string.favorites_tab_shows
            FavoritesSection.Episodes -> R.string.favorites_tab_episodes
        },
    )

@Composable
fun searchScopeLabel(scope: SearchScope): String =
    stringResource(
        when (scope) {
            SearchScope.ALL -> R.string.search_scope_all
            SearchScope.MOVIES -> R.string.search_scope_movies
            SearchScope.SHOWS -> R.string.search_scope_shows
        },
    )

@Composable
fun searchScopePlaceholder(scope: SearchScope): String =
    when (scope) {
        SearchScope.ALL -> stringResource(R.string.search_placeholder_all)

        SearchScope.MOVIES,
        SearchScope.SHOWS,
        -> stringResource(R.string.search_trigger_scope, searchScopeLabel(scope))
    }

@Composable
fun remainingMinutesBadgeText(minutes: UInt?): String? =
    minutes?.takeIf { it > 0u }?.let {
        stringResource(R.string.badge_remaining, durationMinutesText(it))
    }

@Composable
fun remainingBadgeText(badge: CardBadge?): String? =
    when (badge) {
        null,
        is CardBadge.UnwatchedCount,
        -> null

        is CardBadge.RemainingMinutes -> remainingMinutesBadgeText(badge.minutes)

        CardBadge.NextUp -> stringResource(R.string.badge_next_up)
    }

fun unwatchedCountBadge(badge: CardBadge?): Int? =
    when (badge) {
        is CardBadge.UnwatchedCount -> badge.count.toInt().takeIf { it > 0 }

        null,
        is CardBadge.RemainingMinutes,
        CardBadge.NextUp,
        -> null
    }

@Composable
fun episodeProgressStatusText(episode: EpisodeItem): String? {
    val fraction = episode.progressFraction
    if (episode.isPlayed || fraction == null || fraction <= 0f) return null
    val resumeLabel =
        episode.resumePositionMs
            .takeIf { it > 0UL }
            ?.let { stringResource(R.string.action_resume, formatTimestampMs(it.toLong())) }
    val remainingLabel = remainingMinutesBadgeText(episode.remainingMinutes)
    return when {
        resumeLabel != null && remainingLabel != null -> {
            stringResource(R.string.episode_progress_status, resumeLabel, remainingLabel)
        }

        resumeLabel != null -> {
            resumeLabel
        }

        remainingLabel != null -> {
            remainingLabel
        }

        else -> {
            stringResource(R.string.action_resume_plain)
        }
    }
}

@Composable
fun episodeLabelText(
    seasonNumber: UInt?,
    episodeNumber: UInt?,
): String =
    episodeCodeText(seasonNumber, episodeNumber)
        ?: stringResource(R.string.episode_fallback)

@Composable
fun itemSubtitleText(
    subtitle: ItemSubtitle?,
    includeYear: Boolean = true,
): String? =
    when (subtitle) {
        null -> {
            null
        }

        is ItemSubtitle.Year -> {
            if (includeYear) subtitle.year.toString() else null
        }

        is ItemSubtitle.Season -> {
            subtitle.seasonTitle?.takeIf { it.isNotBlank() }
                ?: subtitle.seasonNumber?.let { stringResource(R.string.season_number_label, it.toInt()) }
        }

        is ItemSubtitle.Episode -> {
            val code = episodeCodeText(subtitle.seasonNumber, subtitle.episodeNumber)
            val title = subtitle.episodeTitle?.takeIf { it.isNotBlank() }
            when {
                code != null && title != null -> {
                    stringResource(R.string.episode_subtitle_with_title, code, title)
                }

                code != null -> {
                    code
                }

                title != null -> {
                    title
                }

                else -> {
                    null
                }
            }
        }
    }

private const val CRITIC_ICON_INLINE_ID = "critic-rating-icon"

internal fun hasItemMetadata(metadata: ItemMetadata): Boolean =
    (metadata.year ?: 0u) > 0u ||
        (metadata.runtimeMinutes ?: 0u) > 0u ||
        metadata.communityRating?.let { it.isFinite() && it > 0f } == true ||
        metadata.criticRating?.let { it.score in 1u..100u } == true ||
        !metadata.officialRating.isNullOrBlank()

@Composable
fun ItemMetadataLine(
    metadata: ItemMetadata,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
    fallbackText: String? = null,
) {
    val separator = stringResource(R.string.metadata_separator)
    val critic = metadata.criticRating?.takeIf { it.score in 1u..100u }
    val beforeCritic =
        buildList {
            metadata.year?.takeIf { it > 0u }?.let { add(it.toString()) }
            metadata.runtimeMinutes?.takeIf { it > 0u }?.let { add(durationMinutesText(it)) }
            metadata.communityRating?.takeIf { it.isFinite() && it > 0f }?.let {
                add(stringResource(R.string.metadata_rating, it))
            }
        }
    val criticScoreText = critic?.let { stringResource(R.string.metadata_critic_rating, it.score.toInt()) }
    val criticDescription =
        critic?.let {
            stringResource(
                if (it.isFresh) {
                    R.string.metadata_critic_fresh_description
                } else {
                    R.string.metadata_critic_rotten_description
                },
            )
        }
    val officialRating = metadata.officialRating?.trim()?.takeIf { it.isNotEmpty() }

    if (beforeCritic.isEmpty() && critic == null && officialRating == null) {
        val fallback = fallbackText?.takeIf { it.isNotBlank() } ?: return
        Text(
            text = fallback,
            style = style,
            color = color,
            maxLines = maxLines,
            overflow = overflow,
            modifier = modifier,
        )
        return
    }

    val annotated =
        buildAnnotatedString {
            var hasWritten = false
            for (part in beforeCritic) {
                if (hasWritten) append(separator)
                append(part)
                hasWritten = true
            }
            if (critic != null && criticScoreText != null && criticDescription != null) {
                if (hasWritten) append(separator)
                appendInlineContent(CRITIC_ICON_INLINE_ID, alternateText = criticDescription)
                append('\u00A0')
                append(criticScoreText)
                hasWritten = true
            }
            if (officialRating != null) {
                if (hasWritten) append(separator)
                append(officialRating)
            }
        }

    val iconSize = if (style.fontSize.isSp) style.fontSize else 14.sp
    val inlineContent =
        if (critic != null) {
            val isFresh = critic.isFresh
            remember(isFresh, iconSize) {
                val icon = if (isFresh) ButterfinIcons.CriticFresh else ButterfinIcons.CriticRotten
                mapOf(
                    CRITIC_ICON_INLINE_ID to
                        InlineTextContent(
                            Placeholder(
                                width = iconSize,
                                height = iconSize,
                                placeholderVerticalAlign = PlaceholderVerticalAlign.TextCenter,
                            ),
                        ) {
                            Image(
                                imageVector = icon,
                                contentDescription = null,
                                modifier = Modifier.fillMaxSize(),
                            )
                        },
                )
            }
        } else {
            emptyMap()
        }

    Text(
        text = annotated,
        inlineContent = inlineContent,
        style = style,
        color = color,
        maxLines = maxLines,
        overflow = overflow,
        modifier = modifier,
    )
}

@Composable
fun videoResolutionBadge(resolution: VideoResolutionTier?): String? =
    when (resolution) {
        null -> null
        VideoResolutionTier.Uhd4k -> stringResource(R.string.badge_4k)
        VideoResolutionTier.Hd1080p -> stringResource(R.string.badge_1080p)
        VideoResolutionTier.Hd720p -> stringResource(R.string.badge_720p)
        is VideoResolutionTier.Other -> stringResource(R.string.badge_resolution_p, resolution.height.toInt())
    }

@Composable
fun audioChannelBadge(channels: AudioChannelLayout?): String? =
    when (channels) {
        null -> null
        AudioChannelLayout.Surround71 -> stringResource(R.string.badge_channels_7_1)
        AudioChannelLayout.Surround51 -> stringResource(R.string.badge_channels_5_1)
        AudioChannelLayout.Stereo -> stringResource(R.string.badge_channels_2_0)
        is AudioChannelLayout.Other -> stringResource(R.string.badge_channels_generic, channels.channels.toInt())
    }

@Composable
fun mediaBadgeLabels(badges: MediaBadges): List<String> =
    buildList {
        videoResolutionBadge(badges.resolution)?.let { add(it) }
        badges.videoRange?.let { add(it) }
        badges.audioCodec?.let { add(it) }
        audioChannelBadge(badges.audioChannels)?.let { add(it) }
        if (badges.hasSubtitles) {
            add(stringResource(R.string.badge_subtitles_cc))
        }
    }

@Composable
fun mediaVersionSpecLine(version: MediaVersionOption): String? {
    val parts =
        buildList {
            videoResolutionBadge(version.resolution)?.let { add(it) }
            version.videoRange?.takeIf { it.isNotBlank() }?.let { add(it) }
            version.videoCodec?.takeIf { it.isNotBlank() }?.let { add(it) }
            version.bitrateBps?.takeIf { it > 0u }?.let { add(bitrateBpsLabel(it.toLong())) }
            if (isEmpty()) {
                version.container?.takeIf { it.isNotBlank() }?.let { add(it) }
            }
        }
    return parts
        .takeIf { it.isNotEmpty() }
        ?.joinToString(stringResource(R.string.metadata_separator))
        ?.takeIf { it != version.name }
}

@Composable
fun crewCreditLine(
    directors: List<String>,
    writers: List<String>,
): String? {
    val listSep = stringResource(R.string.detail_list_separator)
    val metaSep = stringResource(R.string.metadata_separator)
    val segments =
        buildList {
            if (directors.isNotEmpty()) {
                add(stringResource(R.string.detail_directed_by, directors.joinToString(listSep)))
            }
            if (writers.isNotEmpty()) {
                add(stringResource(R.string.detail_written_by, writers.joinToString(listSep)))
            }
        }
    return segments.takeIf { it.isNotEmpty() }?.joinToString(metaSep)
}

@Composable
private fun DetailSpecBadge(label: String) {
    val colors = ButterfinTheme.colors
    Box(
        modifier =
            Modifier
                .clip(SPEC_BADGE_SHAPE)
                .background(colors.accent.copy(alpha = 0.14f))
                .border(1.dp, colors.accent.copy(alpha = 0.55f), SPEC_BADGE_SHAPE)
                .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Text(
            text = label,
            color = colors.accent,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
fun DetailSpecBadgesRow(
    badges: MediaBadges,
    modifier: Modifier = Modifier,
) {
    val specBadges = mediaBadgeLabels(badges)
    if (specBadges.isEmpty()) return

    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        for (badge in specBadges) {
            DetailSpecBadge(label = badge)
        }
    }
}

@Composable
fun PersonAvatar(
    imageUrl: String?,
    name: String,
    initials: String,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    val colors = ButterfinTheme.colors
    if (imageUrl != null) {
        MediaArtwork(
            url = imageUrl,
            contentDescription = name,
            crossfadeMs = 0,
            showPlaceholder = false,
            modifier =
                modifier
                    .size(size)
                    .clip(CircleShape)
                    .background(colors.cardPlaceholder),
        )
    } else {
        Box(
            modifier =
                modifier
                    .size(size)
                    .clip(CircleShape)
                    .background(colors.cardPlaceholder),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = initials,
                color = Color.White.copy(alpha = 0.85f),
                fontSize = (size.value * 0.30f).sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
fun UserAvatar(
    avatarUrl: String?,
    username: String,
    size: Dp,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
) {
    val colors = ButterfinTheme.colors
    val initials = remember(username) { userMonogram(username) }
    val borderColor = if (highlighted) colors.accent else colors.subtleBorder.copy(alpha = 0.7f)
    val borderWidth = if (highlighted) 1.5.dp else 1.dp
    if (avatarUrl != null) {
        MediaArtwork(
            url = avatarUrl,
            contentDescription = username,
            crossfadeMs = 0,
            showPlaceholder = false,
            modifier =
                modifier
                    .size(size)
                    .clip(CircleShape)
                    .background(colors.cardPlaceholder)
                    .border(borderWidth, borderColor, CircleShape),
        )
    } else {
        Box(
            modifier =
                modifier
                    .size(size)
                    .clip(CircleShape)
                    .background(
                        if (highlighted) {
                            colors.accent.copy(alpha = 0.22f)
                        } else {
                            colors.cardPlaceholder
                        },
                    ).border(borderWidth, borderColor, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = initials,
                color = if (highlighted) colors.accent else Color.White.copy(alpha = 0.90f),
                fontSize = (size.value * 0.34f).sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
fun playActionLabel(resumePositionMs: ULong): String =
    if (resumePositionMs == 0UL) {
        stringResource(R.string.action_play)
    } else {
        stringResource(R.string.action_resume, formatTimestampMs(resumePositionMs.toLong()))
    }

internal fun resolveSelectedMediaSourceId(
    detail: ItemDetail?,
    chosenMediaSourceId: String?,
): String? =
    if (detail != null && detail.mediaVersions.size > 1) {
        chosenMediaSourceId?.takeIf { id -> detail.mediaVersions.any { it.id == id } }
            ?: detail.mediaVersions.first().id
    } else {
        null
    }

internal fun supportsDetailSubtitleSearch(kind: MediaKind): Boolean =
    when (kind) {
        MediaKind.MOVIE,
        MediaKind.EPISODE,
        -> true

        MediaKind.SERIES,
        MediaKind.SEASON,
        MediaKind.COLLECTION,
        MediaKind.OTHER,
        -> false
    }

@Immutable
data class ContextMenuAction(
    val key: String,
    val label: String,
    val icon: ImageVector,
    val accented: Boolean = false,
    val onSelect: () -> Unit,
)

@Composable
fun buildContextMenuActions(
    menu: ItemContextMenu,
    dispatch: (AppEvent) -> Unit,
): List<ContextMenuAction> =
    buildList {
        when (menu.kind) {
            MediaKind.COLLECTION -> {
                add(
                    ContextMenuAction(
                        key = "open-collection",
                        label = stringResource(R.string.action_open_collection),
                        icon = ButterfinIcons.Collections,
                        accented = true,
                        onSelect = { dispatch(AppEvent.OpenCollection(menu.itemId, menu.title)) },
                    ),
                )
            }

            MediaKind.SERIES,
            MediaKind.SEASON,
            -> {
                add(
                    ContextMenuAction(
                        key = "play",
                        label = stringResource(R.string.action_play),
                        icon = ButterfinIcons.Play,
                        accented = true,
                        onSelect = { dispatch(AppEvent.PlayItem(menu.itemId, true)) },
                    ),
                )
                add(
                    ContextMenuAction(
                        key = "episodes",
                        label = stringResource(R.string.action_episodes),
                        icon = ButterfinIcons.TvShows,
                        onSelect = {
                            dispatch(AppEvent.OpenSeries(menu.seriesId ?: menu.itemId, menu.title))
                        },
                    ),
                )
            }

            MediaKind.MOVIE,
            MediaKind.EPISODE,
            MediaKind.OTHER,
            -> {
                if (menu.canResume) {
                    add(
                        ContextMenuAction(
                            key = "resume",
                            label = stringResource(R.string.action_resume_plain),
                            icon = ButterfinIcons.Play,
                            accented = true,
                            onSelect = { dispatch(AppEvent.PlayItem(menu.itemId, true)) },
                        ),
                    )
                    add(
                        ContextMenuAction(
                            key = "start-over",
                            label = stringResource(R.string.action_start_over),
                            icon = ButterfinIcons.Replay,
                            onSelect = { dispatch(AppEvent.PlayItem(menu.itemId, false)) },
                        ),
                    )
                } else {
                    add(
                        ContextMenuAction(
                            key = "play",
                            label = stringResource(R.string.action_play),
                            icon = ButterfinIcons.Play,
                            accented = true,
                            onSelect = { dispatch(AppEvent.PlayItem(menu.itemId, false)) },
                        ),
                    )
                }
                val seriesId = menu.seriesId
                if (menu.showGoToSeries && seriesId != null) {
                    val goToSeriesLabel =
                        if (!menu.seriesName.isNullOrBlank()) {
                            stringResource(R.string.action_go_to_series, menu.seriesName)
                        } else {
                            stringResource(R.string.action_go_to_series_generic)
                        }
                    add(
                        ContextMenuAction(
                            key = "series",
                            label = goToSeriesLabel,
                            icon = ButterfinIcons.TvShows,
                            onSelect = { dispatch(AppEvent.OpenSeries(seriesId, menu.seriesName)) },
                        ),
                    )
                }
            }
        }

        add(
            ContextMenuAction(
                key = "details",
                label = stringResource(R.string.action_details),
                icon = ButterfinIcons.Info,
                onSelect = { dispatch(AppEvent.OpenDetail(menu.itemId, menu.title)) },
            ),
        )
        add(
            ContextMenuAction(
                key = "played",
                label =
                    stringResource(
                        if (menu.isPlayed) R.string.action_mark_unwatched else R.string.action_mark_watched,
                    ),
                icon = ButterfinIcons.Check,
                onSelect = { dispatch(AppEvent.TogglePlayed(menu.itemId, !menu.isPlayed)) },
            ),
        )
        add(
            ContextMenuAction(
                key = "favorite",
                label =
                    stringResource(
                        if (menu.isFavorite) R.string.action_remove_favorite else R.string.action_add_favorite,
                    ),
                icon = if (menu.isFavorite) ButterfinIcons.Favorite else ButterfinIcons.FavoriteBorder,
                onSelect = { dispatch(AppEvent.ToggleFavorite(menu.itemId, !menu.isFavorite)) },
            ),
        )
        val canRemoveFromContinueWatching =
            menu.canResume &&
                when (menu.kind) {
                    MediaKind.MOVIE,
                    MediaKind.EPISODE,
                    MediaKind.OTHER,
                    -> true

                    MediaKind.SERIES,
                    MediaKind.SEASON,
                    MediaKind.COLLECTION,
                    -> false
                }
        if (canRemoveFromContinueWatching) {
            add(
                ContextMenuAction(
                    key = "remove-continue-watching",
                    label = stringResource(R.string.action_remove_continue_watching),
                    icon = ButterfinIcons.Close,
                    onSelect = { dispatch(AppEvent.RemoveFromContinueWatching(menu.itemId)) },
                ),
            )
        }
    }

fun formatTimestampMs(ms: Long): String {
    val totalSeconds = (ms / MS_PER_SECOND).coerceAtLeast(0L)
    val hours = totalSeconds / SECONDS_PER_HOUR
    val minutes = (totalSeconds % SECONDS_PER_HOUR) / SECONDS_PER_MINUTE
    val seconds = totalSeconds % SECONDS_PER_MINUTE
    val sec = seconds.toString().padStart(2, '0')
    return if (hours > 0L) {
        val min = minutes.toString().padStart(2, '0')
        "$hours:$min:$sec"
    } else {
        "$minutes:$sec"
    }
}

@Composable
internal fun episodeCodeText(
    seasonNumber: UInt?,
    episodeNumber: UInt?,
): String? =
    when {
        seasonNumber != null && episodeNumber != null -> {
            stringResource(R.string.episode_season_number, seasonNumber.toInt(), episodeNumber.toInt())
        }

        episodeNumber != null -> {
            stringResource(R.string.episode_number_only, episodeNumber.toInt())
        }

        seasonNumber != null -> {
            stringResource(R.string.episode_season_only, seasonNumber.toInt())
        }

        else -> {
            null
        }
    }

@Composable
private fun durationMinutesText(minutes: UInt): String {
    val total = minutes.toInt()
    return if (total >= MINUTES_PER_HOUR) {
        val hours = total / MINUTES_PER_HOUR
        val rem = total % MINUTES_PER_HOUR
        if (rem == 0) {
            stringResource(R.string.duration_hours, hours)
        } else {
            stringResource(R.string.duration_hours_minutes, hours, rem)
        }
    } else {
        stringResource(R.string.duration_minutes, total)
    }
}

private val BUTTERFIN_M3_TYPOGRAPHY =
    M3Typography().let { defaults ->
        M3Typography(
            labelSmall =
                defaults.labelSmall.copy(
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                ),
        )
    }

private val BUTTERFIN_TV_TYPOGRAPHY =
    TvTypography().let { defaults ->
        TvTypography(
            labelSmall =
                defaults.labelSmall.copy(
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                ),
        )
    }

@Immutable
internal data class ButterfinCardChrome(
    val placeholderPainter: ColorPainter,
    val tvSubtitleStyle: TextStyle,
    val tvCardDefaultBorder: CardBorder,
    val tvCardHighlightedBorder: CardBorder,
    val mobileSubtitleStyle: TextStyle,
)

internal val TV_MEDIA_CARD_SHAPE = RoundedCornerShape(12.dp)
internal val TV_MEDIA_CARD_TITLE_STYLE = BUTTERFIN_TV_TYPOGRAPHY.labelLarge.copy(color = Color.White)
internal val MOBILE_MEDIA_CARD_TITLE_STYLE = BUTTERFIN_M3_TYPOGRAPHY.bodyMedium.copy(color = Color.White)

val LocalButterfinColors = staticCompositionLocalOf { ButterfinColors() }
internal val LocalButterfinCardChrome =
    staticCompositionLocalOf<ButterfinCardChrome> { error("ButterfinTheme is required") }

object ButterfinTheme {
    val colors: ButterfinColors
        @Composable
        @ReadOnlyComposable
        get() = LocalButterfinColors.current

    internal val cardChrome: ButterfinCardChrome
        @Composable
        @ReadOnlyComposable
        get() = LocalButterfinCardChrome.current
}

@Composable
private fun rememberButterfinCardChrome(colors: ButterfinColors): ButterfinCardChrome {
    val placeholderPainter = remember(colors.cardPlaceholder) { ColorPainter(colors.cardPlaceholder) }
    val tvSubtitleStyle =
        remember(colors.mutedText) {
            BUTTERFIN_TV_TYPOGRAPHY.labelSmall.copy(color = colors.mutedText)
        }
    val mobileSubtitleStyle =
        remember(colors.mutedText) {
            BUTTERFIN_M3_TYPOGRAPHY.bodySmall.copy(color = colors.mutedText)
        }
    val accentBorder =
        remember(colors.accent) {
            Border(BorderStroke(2.dp, colors.accent), shape = TV_MEDIA_CARD_SHAPE)
        }
    val tvCardDefaultBorder =
        CardDefaults.border(
            border = Border.None,
            focusedBorder = accentBorder,
        )
    val tvCardHighlightedBorder =
        CardDefaults.border(
            border = accentBorder,
            focusedBorder = accentBorder,
        )
    return remember(
        placeholderPainter,
        tvSubtitleStyle,
        mobileSubtitleStyle,
        tvCardDefaultBorder,
        tvCardHighlightedBorder,
    ) {
        ButterfinCardChrome(
            placeholderPainter = placeholderPainter,
            tvSubtitleStyle = tvSubtitleStyle,
            tvCardDefaultBorder = tvCardDefaultBorder,
            tvCardHighlightedBorder = tvCardHighlightedBorder,
            mobileSubtitleStyle = mobileSubtitleStyle,
        )
    }
}

@Composable
fun ButterfinTheme(
    colors: ButterfinColors = ButterfinColors(),
    content: @Composable () -> Unit,
) {
    val m3Scheme =
        remember(colors) {
            m3DarkColorScheme(
                primary = colors.accent,
                onPrimary = colors.onAccent,
                secondary = colors.accent,
                onSecondary = colors.onAccent,
                secondaryContainer = colors.accent.copy(alpha = 0.22f),
                onSecondaryContainer = colors.accent,
                background = colors.background,
                onBackground = Color.White,
                surface = colors.railSurface,
                onSurface = Color.White,
                surfaceContainer = colors.railSurface,
                outline = colors.subtleBorder,
            )
        }
    val tvScheme =
        remember(colors) {
            tvDarkColorScheme(
                primary = colors.accent,
                onPrimary = colors.onAccent,
                secondary = colors.accent,
                onSecondary = colors.onAccent,
                background = colors.background,
                surface = colors.railSurface,
                border = colors.subtleBorder,
            )
        }
    CompositionLocalProvider(
        LocalButterfinColors provides colors,
        M3LocalContentColor provides Color.White,
    ) {
        M3MaterialTheme(
            colorScheme = m3Scheme,
            typography = BUTTERFIN_M3_TYPOGRAPHY,
        ) {
            TvMaterialTheme(
                colorScheme = tvScheme,
                typography = BUTTERFIN_TV_TYPOGRAPHY,
            ) {
                val cardChrome = rememberButterfinCardChrome(colors)
                CompositionLocalProvider(
                    LocalButterfinCardChrome provides cardChrome,
                    content = content,
                )
            }
        }
    }
}

val LibraryAlphabet: List<String> = listOf("#") + ('A'..'Z').map { it.toString() }

fun defaultSortOrder(sortBy: LibrarySortBy): SortOrder =
    when (sortBy) {
        LibrarySortBy.TITLE,
        LibrarySortBy.RANDOM,
        -> SortOrder.ASCENDING

        LibrarySortBy.DATE_ADDED,
        LibrarySortBy.RELEASE_DATE,
        LibrarySortBy.COMMUNITY_RATING,
        LibrarySortBy.CRITIC_RATING,
        LibrarySortBy.RUNTIME,
        -> SortOrder.DESCENDING
    }

@Composable
fun librarySortLabel(sortBy: LibrarySortBy): String =
    stringResource(
        when (sortBy) {
            LibrarySortBy.TITLE -> R.string.library_sort_title
            LibrarySortBy.DATE_ADDED -> R.string.library_sort_date_added
            LibrarySortBy.RELEASE_DATE -> R.string.library_sort_release_date
            LibrarySortBy.COMMUNITY_RATING -> R.string.library_sort_community_rating
            LibrarySortBy.CRITIC_RATING -> R.string.library_sort_critic_rating
            LibrarySortBy.RUNTIME -> R.string.library_sort_runtime
            LibrarySortBy.RANDOM -> R.string.library_sort_random
        },
    )

@Composable
fun sortOrderLabel(sortOrder: SortOrder): String =
    stringResource(
        when (sortOrder) {
            SortOrder.ASCENDING -> R.string.library_sort_ascending
            SortOrder.DESCENDING -> R.string.library_sort_descending
        },
    )

@Composable
fun librarySortTriggerLabel(
    sortBy: LibrarySortBy,
    sortOrder: SortOrder,
): String {
    val label = librarySortLabel(sortBy)
    if (sortBy == LibrarySortBy.RANDOM) return label
    return when (sortOrder) {
        SortOrder.ASCENDING -> stringResource(R.string.library_sort_button_asc, label)
        SortOrder.DESCENDING -> stringResource(R.string.library_sort_button_desc, label)
    }
}

@Composable
fun watchStatusLabel(status: WatchStatusFilter): String =
    stringResource(
        when (status) {
            WatchStatusFilter.ALL -> R.string.library_filter_status_all
            WatchStatusFilter.UNWATCHED -> R.string.library_filter_status_unwatched
            WatchStatusFilter.WATCHED -> R.string.library_filter_status_watched
            WatchStatusFilter.RESUMABLE -> R.string.library_filter_status_resumable
        },
    )

@Immutable
data class ActiveFilterPill(
    val key: String,
    val label: String,
    val onRemove: () -> Unit,
)

@Composable
fun buildActiveFilterPills(
    filters: LibraryFilters,
    onUpdateFilters: (LibraryFilters) -> Unit,
    includeUnwatched: Boolean = true,
    includeFavorites: Boolean = true,
): List<ActiveFilterPill> {
    val currentOnUpdateFilters by rememberUpdatedState(onUpdateFilters)
    val statusLabel =
        when (filters.watchStatus) {
            WatchStatusFilter.ALL -> null

            WatchStatusFilter.UNWATCHED -> if (includeUnwatched) watchStatusLabel(filters.watchStatus) else null

            WatchStatusFilter.WATCHED,
            WatchStatusFilter.RESUMABLE,
            -> watchStatusLabel(filters.watchStatus)
        }
    val favoritesLabel =
        if (includeFavorites && filters.favoritesOnly) {
            stringResource(R.string.library_filter_section_favorites)
        } else {
            null
        }
    return remember(filters, statusLabel, favoritesLabel) {
        buildList {
            if (statusLabel != null) {
                add(
                    ActiveFilterPill(
                        key = "status-${filters.watchStatus.name}",
                        label = statusLabel,
                        onRemove = {
                            currentOnUpdateFilters(filters.copy(watchStatus = WatchStatusFilter.ALL))
                        },
                    ),
                )
            }
            if (favoritesLabel != null) {
                add(
                    ActiveFilterPill(
                        key = "favorites",
                        label = favoritesLabel,
                        onRemove = { currentOnUpdateFilters(filters.copy(favoritesOnly = false)) },
                    ),
                )
            }
            for (genre in filters.genres) {
                add(
                    ActiveFilterPill(
                        key = "genre-$genre",
                        label = genre,
                        onRemove = {
                            currentOnUpdateFilters(filters.copy(genres = filters.genres - genre))
                        },
                    ),
                )
            }
            for (year in filters.years) {
                add(
                    ActiveFilterPill(
                        key = "year-$year",
                        label = year.toString(),
                        onRemove = {
                            currentOnUpdateFilters(filters.copy(years = filters.years - year))
                        },
                    ),
                )
            }
            for (rating in filters.officialRatings) {
                add(
                    ActiveFilterPill(
                        key = "rating-$rating",
                        label = rating,
                        onRemove = {
                            currentOnUpdateFilters(
                                filters.copy(officialRatings = filters.officialRatings - rating),
                            )
                        },
                    ),
                )
            }
            for (tag in filters.tags) {
                add(
                    ActiveFilterPill(
                        key = "tag-$tag",
                        label = tag,
                        onRemove = {
                            currentOnUpdateFilters(filters.copy(tags = filters.tags - tag))
                        },
                    ),
                )
            }
            val startsWith = filters.startsWith
            if (startsWith != null) {
                add(
                    ActiveFilterPill(
                        key = "letter-$startsWith",
                        label = startsWith,
                        onRemove = { currentOnUpdateFilters(filters.copy(startsWith = null)) },
                    ),
                )
            }
        }
    }
}

fun <T> List<T>.toggleSelection(item: T): List<T> = if (item in this) this - item else this + item

fun FocusRequester.requestFocusSafely(): Boolean =
    try {
        requestFocus()
        true
    } catch (_: IllegalStateException) {
        false
    }

@Composable
fun ButterfinMark(
    size: Dp,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier =
            modifier
                .size(size)
                .clip(RoundedCornerShape(size * BUTTERFIN_MARK_CORNER_RATIO))
                .background(BUTTERFIN_MARK_BACKGROUND),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painter = painterResource(R.drawable.ic_launcher_foreground),
            contentDescription = null,
            modifier =
                Modifier
                    .fillMaxSize()
                    .scale(BUTTERFIN_MARK_FOREGROUND_SCALE),
        )
    }
}

@Composable
fun MediaArtwork(
    url: String?,
    contentDescription: String,
    modifier: Modifier = Modifier,
    crossfadeMs: Int = 0,
    contentScale: ContentScale = ContentScale.Crop,
    mediaKind: MediaKind? = null,
    placeholderTitle: String? = null,
    showPlaceholder: Boolean = true,
    compactPlaceholder: Boolean = false,
) {
    val context = LocalContext.current
    var loadFailed by remember(url) { mutableStateOf(false) }
    val request =
        remember(url, crossfadeMs) {
            url?.let {
                ImageRequest
                    .Builder(context)
                    .data(it)
                    .crossfade(crossfadeMs)
                    .build()
            }
        }
    val displayPlaceholder = showPlaceholder && (request == null || loadFailed)
    val placeholderPainter =
        if (showPlaceholder && !displayPlaceholder && request != null) {
            ButterfinTheme.cardChrome.placeholderPainter
        } else {
            null
        }

    if (displayPlaceholder) {
        MediaArtworkPlaceholder(
            contentDescription = contentDescription,
            mediaKind = mediaKind,
            fallbackTitle = placeholderTitle,
            compact = compactPlaceholder,
            modifier = modifier,
        )
    } else if (request != null) {
        AsyncImage(
            model = request,
            contentDescription = contentDescription.takeIf { it.isNotBlank() },
            contentScale = contentScale,
            placeholder = placeholderPainter,
            onSuccess = { loadFailed = false },
            onError = { loadFailed = true },
            modifier = modifier,
        )
    } else {
        Spacer(modifier = modifier)
    }
}

@Composable
private fun MediaArtworkPlaceholder(
    contentDescription: String,
    mediaKind: MediaKind?,
    fallbackTitle: String?,
    compact: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = ButterfinTheme.colors
    val titleStyle =
        remember(colors.mutedText) {
            TextStyle(
                color = colors.mutedText.copy(alpha = 0.80f),
                fontSize = 12.sp,
                lineHeight = 15.sp,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center,
            )
        }
    val iconSize = if (compact) 16.dp else 28.dp
    val contentModifier =
        if (compact) {
            Modifier.padding(4.dp)
        } else {
            Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
        }

    Box(
        modifier =
            modifier
                .semantics {
                    testTag = MEDIA_ARTWORK_PLACEHOLDER_TEST_TAG
                    if (contentDescription.isNotBlank()) {
                        this.contentDescription = contentDescription
                    }
                }.drawWithCache {
                    val gradient =
                        Brush.linearGradient(
                            colorStops =
                                arrayOf(
                                    0.0f to colors.cardPlaceholder,
                                    0.64f to colors.railSurface,
                                    1.0f to colors.railSurface,
                                ),
                            start = Offset.Zero,
                            end = Offset(size.width, size.height),
                        )
                    val accentWash =
                        Brush.radialGradient(
                            colorStops =
                                arrayOf(
                                    0.0f to colors.accent.copy(alpha = 0.14f),
                                    1.0f to Color.Transparent,
                                ),
                            center = Offset(size.width * 0.86f, size.height * 0.14f),
                            radius = size.maxDimension * 0.9f,
                        )
                    onDrawBehind {
                        drawRect(brush = gradient)
                        drawRect(brush = accentWash)
                    }
                },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = contentModifier,
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 8.dp),
        ) {
            M3Icon(
                imageVector = ButterfinIcons.forMedia(mediaKind),
                contentDescription = null,
                tint = colors.mutedText.copy(alpha = 0.42f),
                modifier = Modifier.size(iconSize),
            )
            if (!compact && !fallbackTitle.isNullOrBlank()) {
                BasicText(
                    text = fallbackTitle,
                    style = titleStyle,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier =
                        Modifier.clearAndSetSemantics {
                            testTag = MEDIA_ARTWORK_PLACEHOLDER_TITLE_TEST_TAG
                        },
                )
            }
        }
    }
}

@Composable
fun WatchProgressBar(
    fraction: Float?,
    modifier: Modifier = Modifier,
    height: Dp = 3.5.dp,
    insetHorizontal: Dp = 0.dp,
    insetBottom: Dp = 0.dp,
) {
    if (fraction == null || fraction <= 0f) return
    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(start = insetHorizontal, end = insetHorizontal, bottom = insetBottom)
                .height(height)
                .clip(PROGRESS_BAR_SHAPE)
                .background(PROGRESS_BAR_TRACK_COLOR),
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxWidth(fraction.coerceIn(0f, 1f))
                    .height(height)
                    .clip(PROGRESS_BAR_SHAPE)
                    .background(ButterfinTheme.colors.accent),
        )
    }
}

@Composable
private fun CardCornerBadge(
    text: String?,
    modifier: Modifier = Modifier,
) {
    if (text.isNullOrBlank()) return
    Box(
        modifier =
            modifier
                .padding(8.dp)
                .clip(REMAINING_BADGE_SHAPE)
                .background(THUMBNAIL_BADGE_BACKGROUND)
                .padding(horizontal = 8.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = Color.White,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ThumbnailSymbolBadge(
    icon: ImageVector,
    tint: Color,
    contentDescription: String,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier =
            modifier
                .padding(6.dp)
                .size(22.dp)
                .clip(CircleShape)
                .background(THUMBNAIL_BADGE_BACKGROUND),
        contentAlignment = Alignment.Center,
    ) {
        M3Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(14.dp),
        )
    }
}

@Composable
private fun ThumbnailCountBadge(
    count: Int,
    contentDescription: String,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier =
            modifier
                .padding(6.dp)
                .defaultMinSize(minWidth = 22.dp, minHeight = 22.dp)
                .clip(REMAINING_BADGE_SHAPE)
                .background(THUMBNAIL_BADGE_BACKGROUND)
                .padding(horizontal = 6.dp, vertical = 2.dp)
                .clearAndSetSemantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            text = count.toString(),
            style = UNWATCHED_BADGE_TEXT_STYLE,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun MediaStatusOverlay(
    isPlayed: Boolean,
    isFavorite: Boolean,
    modifier: Modifier = Modifier,
    remainingBadge: String? = null,
    unwatchedCount: Int? = null,
    progressFraction: Float? = null,
    progressBarHeight: Dp = 3.5.dp,
    progressBarInsetHorizontal: Dp = 8.dp,
    progressBarInsetBottom: Dp = 6.dp,
    showProgressBar: Boolean = true,
) {
    Box(modifier = modifier) {
        if (!isPlayed) {
            if (showProgressBar) {
                WatchProgressBar(
                    fraction = progressFraction,
                    height = progressBarHeight,
                    insetHorizontal = progressBarInsetHorizontal,
                    insetBottom = progressBarInsetBottom,
                    modifier = Modifier.align(Alignment.BottomStart),
                )
            }
            val topEndBadgeModifier =
                Modifier
                    .align(Alignment.TopEnd)
                    .then(if (isFavorite) FAVORITE_BADGE_CLEARANCE else Modifier)
            if (!remainingBadge.isNullOrBlank()) {
                CardCornerBadge(
                    text = remainingBadge,
                    modifier = topEndBadgeModifier,
                )
            } else if (unwatchedCount != null && unwatchedCount > 0) {
                ThumbnailCountBadge(
                    count = unwatchedCount,
                    contentDescription =
                        pluralStringResource(R.plurals.badge_unwatched_episodes, unwatchedCount, unwatchedCount),
                    modifier = topEndBadgeModifier,
                )
            }
        } else {
            ThumbnailSymbolBadge(
                icon = ButterfinIcons.Check,
                tint = ButterfinTheme.colors.accent,
                contentDescription = stringResource(R.string.badge_watched),
                modifier = Modifier.align(Alignment.TopEnd),
            )
        }
        if (isFavorite) {
            ThumbnailSymbolBadge(
                icon = ButterfinIcons.Favorite,
                tint = FAVORITE_BADGE_TINT,
                contentDescription = stringResource(R.string.badge_favorite),
                modifier = Modifier.align(Alignment.TopStart),
            )
        }
    }
}

@Composable
fun MediaThumbnailBox(
    imageUrl: String?,
    contentDescription: String,
    modifier: Modifier = Modifier,
    mediaKind: MediaKind? = null,
    placeholderTitle: String? = null,
    isPlayed: Boolean = false,
    isFavorite: Boolean = false,
    remainingBadge: String? = null,
    unwatchedCount: Int? = null,
    progressFraction: Float? = null,
    progressBarHeight: Dp = 3.5.dp,
    progressBarInsetHorizontal: Dp = 8.dp,
    progressBarInsetBottom: Dp = 6.dp,
    overlayCaptionTitle: String? = null,
    overlayCaptionSubtitle: String? = null,
    crossfadeMs: Int = 0,
) {
    val captionTitle = overlayCaptionTitle?.takeIf { it.isNotBlank() }
    val captionSubtitle = overlayCaptionSubtitle?.takeIf { it.isNotBlank() }
    val hasProgress = !isPlayed && progressFraction != null && progressFraction > 0f
    Box(modifier = modifier) {
        MediaArtwork(
            url = imageUrl,
            contentDescription = contentDescription,
            mediaKind = mediaKind,
            placeholderTitle = if (captionTitle != null) null else placeholderTitle,
            modifier = Modifier.fillMaxSize(),
            crossfadeMs = crossfadeMs,
        )
        if (captionTitle != null) {
            Spacer(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .drawWithCache {
                            val scrim =
                                Brush.verticalGradient(
                                    0.0f to Color.Transparent,
                                    0.36f to Color.Transparent,
                                    0.68f to Color.Black.copy(alpha = 0.56f),
                                    1.0f to Color.Black.copy(alpha = 0.90f),
                                )
                            onDrawBehind {
                                drawRect(brush = scrim)
                            }
                        },
            )
            Column(
                modifier =
                    Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .padding(start = 10.dp, end = 10.dp, bottom = 8.dp),
            ) {
                BasicText(
                    text = captionTitle,
                    style = OVERLAY_CAPTION_TITLE_STYLE,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (captionSubtitle != null) {
                    Spacer(Modifier.height(1.dp))
                    BasicText(
                        text = captionSubtitle,
                        style = OVERLAY_CAPTION_SUBTITLE_STYLE,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (hasProgress) {
                    Spacer(Modifier.height(6.dp))
                    WatchProgressBar(
                        fraction = progressFraction,
                        height = 3.5.dp,
                    )
                }
            }
        }
        val validUnwatchedCount = unwatchedCount?.takeIf { it > 0 }
        val showStatusProgress = captionTitle == null && hasProgress
        if (isPlayed || isFavorite || !remainingBadge.isNullOrBlank() || validUnwatchedCount != null || showStatusProgress) {
            MediaStatusOverlay(
                isPlayed = isPlayed,
                isFavorite = isFavorite,
                remainingBadge = remainingBadge,
                unwatchedCount = validUnwatchedCount,
                progressFraction = if (showStatusProgress) progressFraction else null,
                progressBarHeight = progressBarHeight,
                progressBarInsetHorizontal = progressBarInsetHorizontal,
                progressBarInsetBottom = progressBarInsetBottom,
                showProgressBar = showStatusProgress,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

fun formatQuickConnectCode(code: String): String {
    val compact = code.filterNot(Char::isWhitespace)
    return if (compact.length == 6) {
        "${compact.substring(0, 3)} ${compact.substring(3)}"
    } else {
        compact
    }
}

fun userMonogram(name: String): String {
    val builder = StringBuilder(2)
    var inWord = false
    for (ch in name) {
        if (ch.isWhitespace()) {
            inWord = false
        } else if (!inWord) {
            builder.append(ch.uppercaseChar())
            if (builder.length == 2) break
            inWord = true
        }
    }
    return if (builder.isEmpty()) "?" else builder.toString()
}

internal val URL_KEYBOARD_OPTIONS_NEXT =
    KeyboardOptions(
        capitalization = KeyboardCapitalization.None,
        autoCorrectEnabled = false,
        keyboardType = KeyboardType.Uri,
        imeAction = ImeAction.Next,
    )

internal val URL_KEYBOARD_OPTIONS_DONE =
    KeyboardOptions(
        capitalization = KeyboardCapitalization.None,
        autoCorrectEnabled = false,
        keyboardType = KeyboardType.Uri,
        imeAction = ImeAction.Done,
    )

@Composable
fun ServerUrlFormFields(
    initialUrl: String,
    isConnecting: Boolean,
    error: String?,
    onConnect: (String) -> Unit,
    connectButton: @Composable (enabled: Boolean, onClick: () -> Unit) -> Unit,
    modifier: Modifier = Modifier,
) {
    var serverUrl by rememberSaveable(initialUrl) { mutableStateOf(initialUrl) }
    val submit = {
        if (!isConnecting) {
            onConnect(serverUrl)
        }
    }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        OutlinedTextField(
            value = serverUrl,
            onValueChange = { serverUrl = it },
            label = { Text(stringResource(R.string.sign_in_server_url_label)) },
            placeholder = { Text(stringResource(R.string.sign_in_server_url_placeholder)) },
            singleLine = true,
            enabled = !isConnecting,
            keyboardOptions = URL_KEYBOARD_OPTIONS_DONE,
            keyboardActions = KeyboardActions(onDone = { submit() }),
            modifier = Modifier.fillMaxWidth(),
        )
        connectButton(!isConnecting, submit)
        if (error != null) {
            Text(
                text = error,
                color = M3MaterialTheme.colorScheme.error,
                style = M3MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
fun PasswordSignInFields(
    initialUsername: String,
    usernameKey: String,
    isSubmitting: Boolean,
    error: String?,
    onSubmit: (username: String, password: String) -> Unit,
    submitButton: @Composable (enabled: Boolean, onClick: () -> Unit) -> Unit,
    modifier: Modifier = Modifier,
    usernameFocusRequester: FocusRequester? = null,
    passwordFocusRequester: FocusRequester? = null,
) {
    var username by rememberSaveable(usernameKey, initialUsername) { mutableStateOf(initialUsername) }
    var password by rememberSaveable(usernameKey) { mutableStateOf("") }
    val submit = {
        if (!isSubmitting) {
            onSubmit(username, password)
        }
    }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        OutlinedTextField(
            value = username,
            onValueChange = { username = it },
            label = { Text(stringResource(R.string.sign_in_username_label)) },
            singleLine = true,
            enabled = !isSubmitting,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            modifier =
                Modifier
                    .fillMaxWidth()
                    .then(
                        if (usernameFocusRequester != null) {
                            Modifier.focusRequester(usernameFocusRequester)
                        } else {
                            Modifier
                        },
                    ),
        )
        OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            label = { Text(stringResource(R.string.sign_in_password_label)) },
            singleLine = true,
            enabled = !isSubmitting,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions =
                KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Done,
                ),
            keyboardActions = KeyboardActions(onDone = { submit() }),
            modifier =
                Modifier
                    .fillMaxWidth()
                    .then(
                        if (passwordFocusRequester != null) {
                            Modifier.focusRequester(passwordFocusRequester)
                        } else {
                            Modifier
                        },
                    ),
        )
        submitButton(!isSubmitting, submit)
        if (error != null) {
            Text(
                text = error,
                color = M3MaterialTheme.colorScheme.error,
                style = M3MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

internal fun formatSyncSecondsMagnitude(absMs: Int): String {
    val whole = absMs / 1_000
    val rem = absMs % 1_000
    return when {
        rem % 100 == 0 -> String.format(Locale.US, "%d.%d", whole, rem / 100)
        rem % 10 == 0 -> String.format(Locale.US, "%d.%02d", whole, rem / 10)
        else -> String.format(Locale.US, "%d.%03d", whole, rem)
    }
}

@Composable
internal fun formatSyncOffsetMs(offsetMs: Int): String {
    if (offsetMs == 0) {
        return stringResource(R.string.sync_offset_zero)
    }
    val absMs = abs(offsetMs)
    return if (absMs >= 1_000) {
        val seconds = formatSyncSecondsMagnitude(absMs)
        if (offsetMs > 0) {
            stringResource(R.string.sync_offset_seconds_positive, seconds)
        } else {
            stringResource(R.string.sync_offset_seconds_negative, seconds)
        }
    } else {
        if (offsetMs > 0) {
            stringResource(R.string.sync_offset_ms_positive, absMs)
        } else {
            stringResource(R.string.sync_offset_ms_negative, absMs)
        }
    }
}

@Composable
internal fun audioSyncHintLabel(offsetMs: Int): String =
    stringResource(
        when {
            offsetMs > 0 -> R.string.sync_audio_delayed
            offsetMs < 0 -> R.string.sync_audio_earlier
            else -> R.string.sync_in_sync
        },
    )

@Composable
internal fun subtitleSyncHintLabel(offsetMs: Int): String =
    stringResource(
        when {
            offsetMs > 0 -> R.string.sync_subtitles_delayed
            offsetMs < 0 -> R.string.sync_subtitles_earlier
            else -> R.string.sync_in_sync
        },
    )

@Composable
fun libraryScanStatusText(scan: LibraryScanState): String? =
    when {
        scan.isRunning -> {
            val percent =
                scan.progressPercent
                    ?.takeIf { it.isFinite() }
                    ?.roundToInt()
                    ?.coerceIn(0, 100)
            if (percent != null) {
                stringResource(R.string.settings_library_scan_progress, percent)
            } else {
                stringResource(R.string.settings_library_scan_running)
            }
        }

        scan.isTriggering -> {
            stringResource(R.string.settings_library_scan_running)
        }

        scan.completedRecently -> {
            stringResource(R.string.settings_library_scan_complete)
        }

        else -> {
            null
        }
    }

@Composable
fun LibraryPaginationEffect(
    gridState: LazyGridState,
    itemCount: Int,
    hasMore: Boolean,
    isLoading: Boolean,
    isLoadingMore: Boolean,
    onLoadMore: () -> Unit,
) {
    val currentItemCount by rememberUpdatedState(itemCount)
    val currentHasMore by rememberUpdatedState(hasMore)
    val currentIsLoading by rememberUpdatedState(isLoading)
    val currentIsLoadingMore by rememberUpdatedState(isLoadingMore)
    val currentOnLoadMore by rememberUpdatedState(onLoadMore)

    LaunchedEffect(gridState) {
        snapshotFlow {
            val lastVisible =
                gridState.layoutInfo.visibleItemsInfo
                    .lastOrNull()
                    ?.index ?: -1
            Triple(
                lastVisible,
                currentItemCount,
                currentHasMore && !currentIsLoading && !currentIsLoadingMore,
            )
        }.distinctUntilChanged()
            .collect { (lastVisible, count, canLoadMore) ->
                if (canLoadMore && count > 0 && lastVisible >= (count - PAGINATION_PREFETCH_THRESHOLD).coerceAtLeast(0)) {
                    currentOnLoadMore()
                }
            }
    }
}

internal fun Modifier.topRoundedSheetBorder(
    color: Color,
    cornerRadius: Dp,
    strokeWidth: Dp = 1.dp,
): Modifier =
    drawWithCache {
        val strokePx = strokeWidth.toPx()
        val halfStroke = strokePx * 0.5f
        val maxRadius = minOf(size.width * 0.5f, size.height)
        if (strokePx <= 0f || maxRadius < halfStroke) {
            onDrawWithContent { drawContent() }
        } else {
            val radius = cornerRadius.toPx().coerceIn(halfStroke, maxRadius)
            val path =
                Path().apply {
                    moveTo(halfStroke, radius)
                    arcTo(
                        rect =
                            Rect(
                                left = halfStroke,
                                top = halfStroke,
                                right = radius * 2f - halfStroke,
                                bottom = radius * 2f - halfStroke,
                            ),
                        startAngleDegrees = 180f,
                        sweepAngleDegrees = 90f,
                        forceMoveTo = false,
                    )
                    lineTo(size.width - radius, halfStroke)
                    arcTo(
                        rect =
                            Rect(
                                left = size.width - radius * 2f + halfStroke,
                                top = halfStroke,
                                right = size.width - halfStroke,
                                bottom = radius * 2f - halfStroke,
                            ),
                        startAngleDegrees = 270f,
                        sweepAngleDegrees = 90f,
                        forceMoveTo = false,
                    )
                }
            val stroke = Stroke(width = strokePx)
            onDrawWithContent {
                drawContent()
                drawPath(path = path, color = color, style = stroke)
            }
        }
    }

@Composable
internal fun audioTrackTitle(track: AudioTrack): String =
    track.title
        ?: track.language
        ?: stringResource(R.string.player_audio_fallback, track.index.toInt())

@Composable
internal fun audioTrackDetail(
    track: AudioTrack,
    primary: String,
    separator: String,
): String? {
    val parts =
        buildList {
            track.codec?.let { codec ->
                if (!primary.contains(codec, ignoreCase = true)) {
                    add(codec)
                }
            }
            val ch =
                track.channelLayout ?: track.channels?.let {
                    stringResource(R.string.player_stats_channels, it.toInt())
                }
            if (ch != null && !primary.contains(ch, ignoreCase = true)) {
                add(ch)
            }
        }
    return parts.takeIf { it.isNotEmpty() }?.joinToString(separator)
}

@Composable
internal fun subtitleTrackTitle(track: SubtitleTrack): String =
    track.title
        ?: track.language
        ?: stringResource(R.string.player_subtitle_fallback, track.index.toInt())

internal fun subtitleTrackDetail(
    track: SubtitleTrack,
    primary: String,
    forcedLabel: String,
    separator: String,
    burnInLabel: String? = null,
): String? {
    val parts =
        buildList {
            track.codec?.let { codec ->
                if (!primary.contains(codec, ignoreCase = true)) {
                    add(codec)
                }
            }
            if (track.isForced && !primary.contains(forcedLabel, ignoreCase = true)) {
                add(forcedLabel)
            }
            if (burnInLabel != null) {
                add(burnInLabel)
            }
        }
    return parts.takeIf { it.isNotEmpty() }?.joinToString(separator)
}
