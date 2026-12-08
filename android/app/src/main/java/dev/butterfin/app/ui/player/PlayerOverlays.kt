package dev.butterfin.app.ui.player

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.SelectableSurfaceBorder
import androidx.tv.material3.SelectableSurfaceColors
import androidx.tv.material3.SelectableSurfaceDefaults
import androidx.tv.material3.SelectableSurfaceGlow
import androidx.tv.material3.SelectableSurfaceScale
import androidx.tv.material3.SelectableSurfaceShape
import androidx.tv.material3.Surface
import dev.butterfin.app.R
import dev.butterfin.app.state.AnchorBounds
import dev.butterfin.app.ui.shared.AUDIO_OFFSET_MAX_MS
import dev.butterfin.app.ui.shared.AUDIO_OFFSET_MIN_MS
import dev.butterfin.app.ui.shared.AUDIO_OFFSET_STEP_MS
import dev.butterfin.app.ui.shared.AnchoredOverlayLayout
import dev.butterfin.app.ui.shared.ButterfinColors
import dev.butterfin.app.ui.shared.ButterfinIcons
import dev.butterfin.app.ui.shared.ButterfinTheme
import dev.butterfin.app.ui.shared.MediaArtwork
import dev.butterfin.app.ui.shared.SUBTITLE_OFFSET_MAX_MS
import dev.butterfin.app.ui.shared.SUBTITLE_OFFSET_MIN_MS
import dev.butterfin.app.ui.shared.SUBTITLE_OFFSET_STEP_MS
import dev.butterfin.app.ui.shared.audioNormalizationModeLabel
import dev.butterfin.app.ui.shared.audioSyncHintLabel
import dev.butterfin.app.ui.shared.bitrateBpsLabel
import dev.butterfin.app.ui.shared.bitrateOptionLabel
import dev.butterfin.app.ui.shared.episodeCodeText
import dev.butterfin.app.ui.shared.formatSyncOffsetMs
import dev.butterfin.app.ui.shared.formatTimestampMs
import dev.butterfin.app.ui.shared.mediaVersionSpecLine
import dev.butterfin.app.ui.shared.nextMode
import dev.butterfin.app.ui.shared.previousMode
import dev.butterfin.app.ui.shared.requestFocusSafely
import dev.butterfin.app.ui.shared.subtitleSyncHintLabel
import dev.butterfin.app.ui.shared.topRoundedSheetBorder
import uniffi.butterfin_core.AudioNormalizationMode
import uniffi.butterfin_core.AudioTrack
import uniffi.butterfin_core.BitrateOption
import uniffi.butterfin_core.MediaKind
import uniffi.butterfin_core.MediaSegmentKind
import uniffi.butterfin_core.MediaVersionOption
import uniffi.butterfin_core.PlayMethod
import uniffi.butterfin_core.PlaybackChapter
import uniffi.butterfin_core.PlaybackPlan
import uniffi.butterfin_core.SubtitleDelivery
import uniffi.butterfin_core.SubtitleSelection
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.material3.Icon as M3Icon
import androidx.compose.material3.Surface as M3Surface
import androidx.tv.material3.Icon as TvIcon
import androidx.tv.material3.Text as TvText

private const val MS_PER_SECOND_DOUBLE = 1_000.0
private const val FPS_INTEGER_TOLERANCE = 0.02f
private val TV_PICKER_SHEET_SHAPE = RoundedCornerShape(14.dp)
private val MOBILE_PICKER_SHEET_CORNER_RADIUS = 20.dp
private val MOBILE_PICKER_SHEET_SHAPE =
    RoundedCornerShape(
        topStart = MOBILE_PICKER_SHEET_CORNER_RADIUS,
        topEnd = MOBILE_PICKER_SHEET_CORNER_RADIUS,
    )
private val PICKER_ROW_SHAPE = RoundedCornerShape(10.dp)
private val CHAPTER_THUMB_SHAPE = RoundedCornerShape(6.dp)
private val TV_CHAPTER_THUMB_WIDTH = 72.dp
private val TV_CHAPTER_THUMB_HEIGHT = 40.dp
private val MOBILE_CHAPTER_THUMB_WIDTH = 64.dp
private val MOBILE_CHAPTER_THUMB_HEIGHT = 36.dp
private val STATS_CARD_SHAPE = RoundedCornerShape(12.dp)
private val SKIP_PILL_SHAPE = RoundedCornerShape(999.dp)
private val SKIP_PILL_FOCUSED_BORDER = Border(BorderStroke(2.dp, Color.White), shape = SKIP_PILL_SHAPE)
private val UP_NEXT_CARD_SHAPE = RoundedCornerShape(14.dp)
private val UP_NEXT_THUMB_SHAPE = RoundedCornerShape(8.dp)
private val UP_NEXT_BUTTON_SHAPE = RoundedCornerShape(999.dp)
private val UP_NEXT_BUTTON_FOCUSED_BORDER = Border(BorderStroke(2.dp, Color.White), shape = UP_NEXT_BUTTON_SHAPE)
private val TV_UP_NEXT_CARD_WIDTH = 380.dp
private val MOBILE_UP_NEXT_CARD_WIDTH = 312.dp
private val TV_UP_NEXT_THUMB_WIDTH = 128.dp
private val TV_UP_NEXT_THUMB_HEIGHT = 72.dp
private val MOBILE_UP_NEXT_THUMB_WIDTH = 96.dp
private val MOBILE_UP_NEXT_THUMB_HEIGHT = 54.dp
private val TV_PICKER_ANCHOR_GAP = 12.dp
private val TV_PICKER_SAFE_MARGIN = 48.dp
private val SYNC_BAR_SHAPE = RoundedCornerShape(16.dp)
private val SYNC_STEPPER_SHAPE = RoundedCornerShape(12.dp)
private val SYNC_BUTTON_SHAPE = RoundedCornerShape(999.dp)
private val SYNC_BUTTON_FOCUSED_BORDER = Border(BorderStroke(2.dp, Color.White), shape = SYNC_BUTTON_SHAPE)
internal const val SYNC_ADJUSTER_OVERLAY_TEST_TAG = "player-sync-adjuster-overlay"
internal const val SYNC_ADJUSTER_STEPPER_TEST_TAG = "player-sync-adjuster-stepper"
internal const val SYNC_ADJUSTER_DISMISS_SCRIM_TEST_TAG = "player-sync-adjuster-dismiss-scrim"
internal const val PLAYER_SEARCH_SUBTITLES_ROW_TEST_TAG = "player-search-subtitles-row"
internal const val PLAYER_STATS_OVERLAY_TEST_TAG = "player-stats-overlay"

internal enum class PlayerPicker {
    Chapters,
    Quality,
    Audio,
    Subtitles,
    Options,
}

@Composable
internal fun playbackSpeedLabel(speed: PlaybackSpeed): String =
    stringResource(
        when (speed) {
            PlaybackSpeed.X0_5 -> R.string.player_speed_0_5
            PlaybackSpeed.X0_75 -> R.string.player_speed_0_75
            PlaybackSpeed.X1_0 -> R.string.player_speed_1_0
            PlaybackSpeed.X1_25 -> R.string.player_speed_1_25
            PlaybackSpeed.X1_5 -> R.string.player_speed_1_5
            PlaybackSpeed.X1_75 -> R.string.player_speed_1_75
            PlaybackSpeed.X2_0 -> R.string.player_speed_2_0
        },
    )

@Composable
internal fun videoAspectModeLabel(mode: VideoAspectMode): String =
    stringResource(
        when (mode) {
            VideoAspectMode.Fit -> R.string.player_aspect_fit
            VideoAspectMode.Crop -> R.string.player_aspect_crop
            VideoAspectMode.Stretch -> R.string.player_aspect_stretch
        },
    )

@Composable
internal fun chapterDisplayTitle(
    chapter: PlaybackChapter,
    displayIndex: Int,
): String =
    chapter.name?.takeIf { it.isNotBlank() }
        ?: stringResource(R.string.player_chapter_fallback, displayIndex)

@Immutable
private data class TvPickerRowStyle(
    val shape: SelectableSurfaceShape,
    val colors: SelectableSurfaceColors,
    val scale: SelectableSurfaceScale,
    val border: SelectableSurfaceBorder,
    val glow: SelectableSurfaceGlow,
)

@Composable
private fun rememberTvPickerRowStyle(colors: ButterfinColors): TvPickerRowStyle {
    val focusedBorder =
        remember(colors.accent) {
            Border(BorderStroke(2.dp, colors.accent), shape = PICKER_ROW_SHAPE)
        }
    val shape = SelectableSurfaceDefaults.shape(shape = PICKER_ROW_SHAPE)
    val surfaceColors =
        SelectableSurfaceDefaults.colors(
            containerColor = Color.Transparent,
            contentColor = Color.White,
            selectedContainerColor = colors.accent.copy(alpha = 0.16f),
            selectedContentColor = colors.accent,
            focusedContainerColor = colors.cardPlaceholder,
            focusedContentColor = Color.White,
            focusedSelectedContainerColor = colors.accent.copy(alpha = 0.28f),
            focusedSelectedContentColor = Color.White,
        )
    val scale =
        SelectableSurfaceDefaults.scale(
            focusedScale = 1.0f,
            focusedSelectedScale = 1.0f,
        )
    val border =
        SelectableSurfaceDefaults.border(
            focusedBorder = focusedBorder,
            focusedSelectedBorder = focusedBorder,
        )
    val glow = SelectableSurfaceDefaults.glow()
    return remember(shape, surfaceColors, scale, border, glow) {
        TvPickerRowStyle(
            shape = shape,
            colors = surfaceColors,
            scale = scale,
            border = border,
            glow = glow,
        )
    }
}

@Immutable
private sealed interface PickerAction {
    @Immutable
    data class Chapter(
        val chapter: PlaybackChapter,
    ) : PickerAction

    @Immutable
    data class Version(
        val version: MediaVersionOption,
    ) : PickerAction

    @Immutable
    data class Bitrate(
        val option: BitrateOption,
    ) : PickerAction

    @Immutable
    data class Audio(
        val track: AudioTrack,
    ) : PickerAction

    @Immutable
    data class Subtitle(
        val selection: SubtitleSelection,
    ) : PickerAction

    data object SearchSubtitles : PickerAction
}

@Immutable
private data class PickerEntry(
    val key: String,
    val title: String,
    val detail: String?,
    val imageUrl: String? = null,
    val leadingIcon: ImageVector? = null,
    val showChevron: Boolean = false,
    val testTag: String? = null,
    val selected: Boolean,
    val action: PickerAction,
)

@Immutable
private sealed interface PickerListItem {
    val key: String

    @Immutable
    data class SectionHeader(
        override val key: String,
        val title: String,
    ) : PickerListItem

    @Immutable
    data class Divider(
        override val key: String,
    ) : PickerListItem

    @Immutable
    data class Option(
        val entry: PickerEntry,
    ) : PickerListItem {
        override val key: String
            get() = entry.key
    }
}

@Composable
internal fun PlayerPickerOverlay(
    picker: PlayerPicker,
    plan: PlaybackPlan,
    timeline: PlayerTimelineHolder,
    selectedAudioIndex: UInt?,
    selectedSubtitle: SubtitleSelection,
    selectedAudioNormalizationMode: AudioNormalizationMode,
    selectedSpeed: PlaybackSpeed,
    selectedAspectMode: VideoAspectMode,
    audioOffsetMs: Int,
    subtitleOffsetMs: Int,
    isTv: Boolean,
    onSelectChapter: (PlaybackChapter) -> Unit,
    onSelectVersion: (MediaVersionOption) -> Unit,
    onSelectBitrate: (BitrateOption) -> Unit,
    onSelectAudio: (AudioTrack) -> Unit,
    onSelectSubtitle: (SubtitleSelection) -> Unit,
    onSelectAudioNormalizationMode: (AudioNormalizationMode) -> Unit,
    onSelectSpeed: (PlaybackSpeed) -> Unit,
    onSelectAspectMode: (VideoAspectMode) -> Unit,
    onOpenSyncAdjuster: (SyncAdjusterKind) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    anchorBounds: AnchorBounds? = null,
    onSearchSubtitles: () -> Unit = {},
) {
    val colors = ButterfinTheme.colors
    val hasMultipleVersions = plan.mediaVersions.size > 1
    val qualityTitleRes =
        if (hasMultipleVersions) {
            R.string.player_version_and_quality
        } else {
            R.string.player_quality
        }
    val title =
        when (picker) {
            PlayerPicker.Chapters -> stringResource(R.string.player_chapters)
            PlayerPicker.Quality -> stringResource(qualityTitleRes)
            PlayerPicker.Audio -> stringResource(R.string.player_audio)
            PlayerPicker.Subtitles -> stringResource(R.string.player_subtitles)
            PlayerPicker.Options -> stringResource(R.string.player_options)
        }

    val sheetContent: @Composable () -> Unit = {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )

        if (picker == PlayerPicker.Options) {
            PlaybackOptionsPickerContent(
                selectedSpeed = selectedSpeed,
                selectedAspectMode = selectedAspectMode,
                isTv = isTv,
                onSelectSpeed = onSelectSpeed,
                onSelectAspectMode = onSelectAspectMode,
            )
        } else {
            StandardListPickerContent(
                picker = picker,
                plan = plan,
                timeline = timeline,
                selectedAudioIndex = selectedAudioIndex,
                selectedSubtitle = selectedSubtitle,
                audioOffsetMs = audioOffsetMs,
                subtitleOffsetMs = subtitleOffsetMs,
                selectedAudioNormalizationMode = selectedAudioNormalizationMode,
                isTv = isTv,
                onSelectChapter = onSelectChapter,
                onSelectVersion = onSelectVersion,
                onSelectBitrate = onSelectBitrate,
                onSelectAudio = onSelectAudio,
                onSelectSubtitle = onSelectSubtitle,
                onOpenSyncAdjuster = onOpenSyncAdjuster,
                onSelectAudioNormalizationMode = onSelectAudioNormalizationMode,
                onSearchSubtitles = onSearchSubtitles,
            )
        }
    }

    if (isTv) {
        val sheetWidth =
            when (picker) {
                PlayerPicker.Chapters -> 400.dp

                PlayerPicker.Quality -> if (hasMultipleVersions) 400.dp else 360.dp

                PlayerPicker.Options -> 380.dp

                PlayerPicker.Audio,
                PlayerPicker.Subtitles,
                -> 360.dp
            }
        AnchoredOverlayLayout(
            anchorBounds = anchorBounds,
            gap = TV_PICKER_ANCHOR_GAP,
            safeMargin = TV_PICKER_SAFE_MARGIN,
            preferVerticalPlacement = true,
            modifier =
                modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.36f)),
        ) {
            Column(
                modifier =
                    Modifier
                        .width(sheetWidth)
                        .heightIn(max = 380.dp)
                        .clip(TV_PICKER_SHEET_SHAPE)
                        .background(colors.railSurface.copy(alpha = 0.96f))
                        .border(1.dp, colors.subtleBorder.copy(alpha = 0.7f), TV_PICKER_SHEET_SHAPE)
                        .focusGroup()
                        .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                sheetContent()
            }
        }
    } else {
        Box(
            modifier =
                modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.52f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss,
                    ),
        ) {
            Column(
                modifier =
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .heightIn(max = 380.dp)
                        .clip(MOBILE_PICKER_SHEET_SHAPE)
                        .background(colors.railSurface)
                        .topRoundedSheetBorder(
                            color = colors.subtleBorder.copy(alpha = 0.65f),
                            cornerRadius = MOBILE_PICKER_SHEET_CORNER_RADIUS,
                        ).clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {},
                        ).windowInsetsPadding(
                            WindowInsets.displayCutout.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal),
                        ).navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                sheetContent()
            }
        }
    }
}

@Composable
private fun StandardListPickerContent(
    picker: PlayerPicker,
    plan: PlaybackPlan,
    timeline: PlayerTimelineHolder,
    selectedAudioIndex: UInt?,
    selectedSubtitle: SubtitleSelection,
    audioOffsetMs: Int,
    subtitleOffsetMs: Int,
    selectedAudioNormalizationMode: AudioNormalizationMode,
    isTv: Boolean,
    onSelectChapter: (PlaybackChapter) -> Unit,
    onSelectVersion: (MediaVersionOption) -> Unit,
    onSelectBitrate: (BitrateOption) -> Unit,
    onSelectAudio: (AudioTrack) -> Unit,
    onSelectSubtitle: (SubtitleSelection) -> Unit,
    onOpenSyncAdjuster: (SyncAdjusterKind) -> Unit,
    onSelectAudioNormalizationMode: (AudioNormalizationMode) -> Unit,
    onSearchSubtitles: () -> Unit,
) {
    val colors = ButterfinTheme.colors
    val showAudioLeveling = picker == PlayerPicker.Audio
    val currentOnSelectChapter = rememberUpdatedState(onSelectChapter)
    val currentOnSelectVersion = rememberUpdatedState(onSelectVersion)
    val currentOnSelectBitrate = rememberUpdatedState(onSelectBitrate)
    val currentOnSelectAudio = rememberUpdatedState(onSelectAudio)
    val currentOnSelectSubtitle = rememberUpdatedState(onSelectSubtitle)
    val currentOnSearchSubtitles = rememberUpdatedState(onSearchSubtitles)
    val dispatchAction =
        remember {
            { action: PickerAction ->
                when (action) {
                    is PickerAction.Chapter -> currentOnSelectChapter.value(action.chapter)
                    is PickerAction.Version -> currentOnSelectVersion.value(action.version)
                    is PickerAction.Bitrate -> currentOnSelectBitrate.value(action.option)
                    is PickerAction.Audio -> currentOnSelectAudio.value(action.track)
                    is PickerAction.Subtitle -> currentOnSelectSubtitle.value(action.selection)
                    PickerAction.SearchSubtitles -> currentOnSearchSubtitles.value()
                }
            }
        }
    val activeChapterIndex by remember(picker, plan.chapters, timeline) {
        derivedStateOf {
            if (picker == PlayerPicker.Chapters) {
                resolveActiveChapterIndex(plan.chapters, timeline.positionMs)
            } else {
                -1
            }
        }
    }
    val emptyText =
        when (picker) {
            PlayerPicker.Chapters -> stringResource(R.string.player_no_chapters)
            PlayerPicker.Quality -> stringResource(R.string.player_quality)
            PlayerPicker.Audio -> stringResource(R.string.player_no_audio_tracks)
            PlayerPicker.Subtitles -> stringResource(R.string.player_subtitles_off)
            PlayerPicker.Options -> stringResource(R.string.player_options)
        }
    val syncKind =
        when (picker) {
            PlayerPicker.Audio -> SyncAdjusterKind.Audio

            PlayerPicker.Subtitles -> SyncAdjusterKind.Subtitle

            PlayerPicker.Chapters,
            PlayerPicker.Quality,
            PlayerPicker.Options,
            -> null
        }
    val syncEnabled =
        when (syncKind) {
            SyncAdjusterKind.Audio -> true
            SyncAdjusterKind.Subtitle -> isAdjustableSubtitleSelection(plan, selectedSubtitle)
            null -> false
        }
    val items =
        buildPickerListItems(
            picker = picker,
            plan = plan,
            activeChapterIndex = activeChapterIndex,
            selectedAudioIndex = selectedAudioIndex,
            selectedSubtitle = selectedSubtitle,
        )
    val focusRange =
        remember(items) {
            items.indexOfFirst { it is PickerListItem.Option } to
                items.indexOfLast { it is PickerListItem.Option }
        }
    val firstFocusableIndex = focusRange.first
    val lastFocusableIndex = focusRange.second
    val initialFocusIndex =
        remember(picker, items.size) {
            items
                .indexOfFirst { it is PickerListItem.Option && it.entry.selected }
                .takeIf { it >= 0 }
                ?: firstFocusableIndex.coerceAtLeast(0)
        }
    val baseScrollIndex =
        when {
            initialFocusIndex <= 2 -> 0
            items[initialFocusIndex - 1] is PickerListItem.SectionHeader -> initialFocusIndex - 1
            else -> initialFocusIndex
        }
    val initialScrollIndex =
        if (showAudioLeveling && baseScrollIndex > 0) {
            baseScrollIndex + 2
        } else {
            baseScrollIndex
        }
    val syncRowFocus = remember(picker) { FocusRequester() }
    val levelingRowFocus = remember(picker) { FocusRequester() }
    val activeItemFocus = remember(picker) { FocusRequester() }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = initialScrollIndex)
    val tvRowStyle = if (isTv) rememberTvPickerRowStyle(colors) else null
    val selectedMobileBorder =
        remember(colors.accent) {
            BorderStroke(1.dp, colors.accent.copy(alpha = 0.55f))
        }

    LaunchedEffect(picker, items.size, syncEnabled, showAudioLeveling) {
        if (firstFocusableIndex >= 0 || showAudioLeveling) {
            if (listState.firstVisibleItemIndex != initialScrollIndex) {
                listState.scrollToItem(initialScrollIndex)
            }
            if (isTv && !activeItemFocus.requestFocusSafely()) {
                withFrameNanos {}
                activeItemFocus.requestFocusSafely()
            }
        } else if (isTv && syncEnabled) {
            if (!syncRowFocus.requestFocusSafely()) {
                withFrameNanos {}
                syncRowFocus.requestFocusSafely()
            }
        }
    }

    if (syncKind != null) {
        val syncTitle =
            when (syncKind) {
                SyncAdjusterKind.Audio -> stringResource(R.string.player_audio_sync)
                SyncAdjusterKind.Subtitle -> stringResource(R.string.player_subtitle_sync)
            }
        val syncValue =
            when (syncKind) {
                SyncAdjusterKind.Audio -> formatSyncOffsetMs(audioOffsetMs)
                SyncAdjusterKind.Subtitle -> formatSyncOffsetMs(subtitleOffsetMs)
            }
        PickerSyncActionRow(
            title = syncTitle,
            value = syncValue,
            enabled = syncEnabled,
            isTv = isTv,
            onClick = { onOpenSyncAdjuster(syncKind) },
            modifier =
                if (isTv) {
                    Modifier
                        .focusRequester(syncRowFocus)
                        .focusProperties {
                            canFocus = syncEnabled
                            left = FocusRequester.Cancel
                            right = FocusRequester.Cancel
                            up = FocusRequester.Cancel
                            when {
                                showAudioLeveling -> down = levelingRowFocus
                                firstFocusableIndex < 0 -> down = FocusRequester.Cancel
                            }
                        }
                } else {
                    Modifier
                },
        )
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(colors.subtleBorder.copy(alpha = 0.45f)),
        )
    }

    if (firstFocusableIndex < 0 && !showAudioLeveling) {
        Text(
            text = emptyText,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.mutedText,
            modifier = Modifier.padding(vertical = 8.dp),
        )
    } else {
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(vertical = 2.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (showAudioLeveling) {
                item(key = "audio-leveling", contentType = "picker-audio-leveling") {
                    AudioLevelingPickerRow(
                        mode = selectedAudioNormalizationMode,
                        isTv = isTv,
                        onSelectMode = onSelectAudioNormalizationMode,
                        modifier =
                            Modifier
                                .focusRequester(levelingRowFocus)
                                .then(
                                    if (firstFocusableIndex < 0) {
                                        Modifier.focusRequester(activeItemFocus)
                                    } else {
                                        Modifier
                                    },
                                ).focusProperties {
                                    left = FocusRequester.Cancel
                                    right = FocusRequester.Cancel
                                    up = if (syncEnabled) syncRowFocus else FocusRequester.Cancel
                                    if (firstFocusableIndex < 0) down = FocusRequester.Cancel
                                },
                    )
                }
                if (firstFocusableIndex >= 0) {
                    item(key = "audio-leveling-divider", contentType = "picker-divider") {
                        Box(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                                    .height(1.dp)
                                    .background(colors.subtleBorder.copy(alpha = 0.45f)),
                        )
                    }
                } else {
                    item(key = "audio-tracks-empty", contentType = "picker-empty") {
                        Text(
                            text = emptyText,
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.mutedText,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                }
            }
            itemsIndexed(
                items = items,
                key = { _, item -> item.key },
                contentType = { _, item ->
                    when (item) {
                        is PickerListItem.SectionHeader -> {
                            "picker-section-header"
                        }

                        is PickerListItem.Divider -> {
                            "picker-divider"
                        }

                        is PickerListItem.Option -> {
                            if (item.entry.imageUrl != null) "picker-option-thumb" else "picker-option"
                        }
                    }
                },
            ) { index, item ->
                when (item) {
                    is PickerListItem.SectionHeader -> {
                        Text(
                            text = item.title,
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.mutedText,
                            modifier =
                                Modifier.padding(
                                    top = if (index == 0) 0.dp else 6.dp,
                                    bottom = 2.dp,
                                ),
                        )
                    }

                    is PickerListItem.Divider -> {
                        Box(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                                    .height(1.dp)
                                    .background(colors.subtleBorder.copy(alpha = 0.45f)),
                        )
                    }

                    is PickerListItem.Option -> {
                        val entry = item.entry
                        val isFirst = index == firstFocusableIndex
                        val isLast = index == lastFocusableIndex
                        val onOptionClick =
                            remember(entry.action, dispatchAction) {
                                { dispatchAction(entry.action) }
                            }
                        val rowModifier =
                            Modifier
                                .fillMaxWidth()
                                .then(
                                    if (entry.testTag != null) {
                                        Modifier.testTag(entry.testTag)
                                    } else {
                                        Modifier
                                    },
                                ).then(
                                    if (index == initialFocusIndex) {
                                        Modifier.focusRequester(activeItemFocus)
                                    } else {
                                        Modifier
                                    },
                                ).focusProperties {
                                    left = FocusRequester.Cancel
                                    right = FocusRequester.Cancel
                                    if (isFirst) {
                                        up =
                                            when {
                                                showAudioLeveling -> levelingRowFocus
                                                syncEnabled -> syncRowFocus
                                                else -> FocusRequester.Cancel
                                            }
                                    }
                                    if (isLast) down = FocusRequester.Cancel
                                }
                        if (tvRowStyle != null) {
                            Surface(
                                selected = entry.selected,
                                onClick = onOptionClick,
                                shape = tvRowStyle.shape,
                                colors = tvRowStyle.colors,
                                scale = tvRowStyle.scale,
                                border = tvRowStyle.border,
                                glow = tvRowStyle.glow,
                                modifier = rowModifier,
                            ) {
                                PickerOptionRowContent(
                                    title = entry.title,
                                    detail = entry.detail,
                                    imageUrl = entry.imageUrl,
                                    leadingIcon = entry.leadingIcon,
                                    showChevron = entry.showChevron,
                                    selected = entry.selected,
                                    isTv = true,
                                )
                            }
                        } else {
                            M3Surface(
                                selected = entry.selected,
                                onClick = onOptionClick,
                                shape = PICKER_ROW_SHAPE,
                                color = if (entry.selected) colors.accent.copy(alpha = 0.18f) else Color.Transparent,
                                contentColor = if (entry.selected) colors.accent else Color.White,
                                border = if (entry.selected) selectedMobileBorder else null,
                                modifier = rowModifier,
                            ) {
                                PickerOptionRowContent(
                                    title = entry.title,
                                    detail = entry.detail,
                                    imageUrl = entry.imageUrl,
                                    leadingIcon = entry.leadingIcon,
                                    showChevron = entry.showChevron,
                                    selected = entry.selected,
                                    isTv = false,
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
private fun PickerSyncActionRow(
    title: String,
    value: String,
    enabled: Boolean,
    isTv: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = ButterfinTheme.colors
    if (isTv) {
        val focusedBorder =
            remember(colors.accent) {
                Border(BorderStroke(2.dp, colors.accent), shape = PICKER_ROW_SHAPE)
            }
        Surface(
            onClick = { if (enabled) onClick() },
            enabled = enabled,
            shape = ClickableSurfaceDefaults.shape(shape = PICKER_ROW_SHAPE),
            colors =
                ClickableSurfaceDefaults.colors(
                    containerColor = Color.White.copy(alpha = 0.06f),
                    contentColor = Color.White,
                    focusedContainerColor = colors.cardPlaceholder,
                    focusedContentColor = Color.White,
                    disabledContainerColor = Color.White.copy(alpha = 0.03f),
                    disabledContentColor = Color.White.copy(alpha = 0.45f),
                ),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.0f),
            border = ClickableSurfaceDefaults.border(focusedBorder = focusedBorder),
            glow = ClickableSurfaceDefaults.glow(),
            modifier = modifier.fillMaxWidth(),
        ) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TvText(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(10.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TvText(
                        text = value,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (enabled) colors.accent else colors.mutedText.copy(alpha = 0.45f),
                        maxLines = 1,
                    )
                    TvIcon(
                        imageVector = ButterfinIcons.ChevronRight,
                        contentDescription = null,
                        tint = if (enabled) colors.mutedText else colors.mutedText.copy(alpha = 0.45f),
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    } else {
        val rowAlpha = if (enabled) 1f else 0.45f
        M3Surface(
            onClick = onClick,
            enabled = enabled,
            shape = PICKER_ROW_SHAPE,
            color = Color.White.copy(alpha = 0.06f),
            contentColor = Color.White,
            modifier =
                modifier
                    .fillMaxWidth()
                    .graphicsLayer { alpha = rowAlpha },
        ) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 11.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(10.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = value,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (enabled) colors.accent else colors.mutedText,
                        maxLines = 1,
                    )
                    M3Icon(
                        imageVector = ButterfinIcons.ChevronRight,
                        contentDescription = null,
                        tint = colors.mutedText,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}

@Composable
internal fun SyncAdjusterOverlay(
    kind: SyncAdjusterKind,
    offsetMs: Int,
    defaultAudioOffsetMs: Int,
    isTv: Boolean,
    onStep: (Int) -> Unit,
    onReset: () -> Unit,
    onSaveDefault: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = ButterfinTheme.colors
    val title =
        when (kind) {
            SyncAdjusterKind.Audio -> stringResource(R.string.player_audio_sync)
            SyncAdjusterKind.Subtitle -> stringResource(R.string.player_subtitle_sync)
        }
    val stepMs =
        when (kind) {
            SyncAdjusterKind.Audio -> AUDIO_OFFSET_STEP_MS
            SyncAdjusterKind.Subtitle -> SUBTITLE_OFFSET_STEP_MS
        }
    val minMs =
        when (kind) {
            SyncAdjusterKind.Audio -> AUDIO_OFFSET_MIN_MS
            SyncAdjusterKind.Subtitle -> SUBTITLE_OFFSET_MIN_MS
        }
    val maxMs =
        when (kind) {
            SyncAdjusterKind.Audio -> AUDIO_OFFSET_MAX_MS
            SyncAdjusterKind.Subtitle -> SUBTITLE_OFFSET_MAX_MS
        }
    val hint =
        when (kind) {
            SyncAdjusterKind.Audio -> audioSyncHintLabel(offsetMs)
            SyncAdjusterKind.Subtitle -> subtitleSyncHintLabel(offsetMs)
        }
    val formattedOffset = formatSyncOffsetMs(offsetMs)
    val decreaseLabel = stringResource(R.string.sync_step_decrease, stepMs)
    val increaseLabel = stringResource(R.string.sync_step_increase, stepMs)
    val canDecrease = offsetMs > minMs
    val canIncrease = offsetMs < maxMs
    val canReset = offsetMs != 0
    val showSaveDefault = kind == SyncAdjusterKind.Audio && offsetMs != defaultAudioOffsetMs

    if (isTv) {
        val stepperFocus = remember(kind) { FocusRequester() }
        val resetFocus = remember(kind) { FocusRequester() }
        val saveDefaultFocus = remember(kind) { FocusRequester() }
        var resetFocused by remember(kind) { mutableStateOf(false) }
        var saveDefaultFocused by remember(kind) { mutableStateOf(false) }
        val currentCanReset by rememberUpdatedState(canReset)
        val currentShowSaveDefault by rememberUpdatedState(showSaveDefault)
        val stepperBorder =
            remember(colors.accent) {
                Border(BorderStroke(2.dp, colors.accent), shape = SYNC_STEPPER_SHAPE)
            }
        val stepperUnfocusedBorder =
            remember(colors.subtleBorder) {
                Border(BorderStroke(1.dp, colors.subtleBorder.copy(alpha = 0.7f)), shape = SYNC_STEPPER_SHAPE)
            }

        LaunchedEffect(kind) {
            if (!stepperFocus.requestFocusSafely()) {
                withFrameNanos {}
                stepperFocus.requestFocusSafely()
            }
        }

        LaunchedEffect(canReset, showSaveDefault) {
            if ((resetFocused && !canReset) || (saveDefaultFocused && !showSaveDefault)) {
                resetFocused = false
                saveDefaultFocused = false
                stepperFocus.requestFocusSafely()
            }
        }

        Column(
            modifier =
                modifier
                    .padding(bottom = 28.dp, start = 48.dp, end = 48.dp)
                    .widthIn(min = 420.dp, max = 560.dp)
                    .testTag(SYNC_ADJUSTER_OVERLAY_TEST_TAG)
                    .clip(SYNC_BAR_SHAPE)
                    .background(colors.railSurface.copy(alpha = 0.88f))
                    .border(1.dp, colors.subtleBorder.copy(alpha = 0.75f), SYNC_BAR_SHAPE)
                    .focusGroup()
                    .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TvText(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                TvText(
                    text = hint,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (offsetMs == 0) colors.mutedText else colors.accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Surface(
                onClick = {},
                shape = ClickableSurfaceDefaults.shape(shape = SYNC_STEPPER_SHAPE),
                colors =
                    ClickableSurfaceDefaults.colors(
                        containerColor = Color.White.copy(alpha = 0.06f),
                        contentColor = Color.White,
                        focusedContainerColor = colors.cardPlaceholder,
                        focusedContentColor = Color.White,
                    ),
                scale = ClickableSurfaceDefaults.scale(focusedScale = 1.0f),
                border =
                    ClickableSurfaceDefaults.border(
                        border = stepperUnfocusedBorder,
                        focusedBorder = stepperBorder,
                    ),
                glow = ClickableSurfaceDefaults.glow(),
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .testTag(SYNC_ADJUSTER_STEPPER_TEST_TAG)
                        .focusRequester(stepperFocus)
                        .focusProperties {
                            up = FocusRequester.Cancel
                            left = FocusRequester.Cancel
                            right = FocusRequester.Cancel
                            down =
                                when {
                                    canReset -> resetFocus
                                    showSaveDefault -> saveDefaultFocus
                                    else -> FocusRequester.Cancel
                                }
                        }.onPreviewKeyEvent { keyEvent ->
                            if (keyEvent.type != KeyEventType.KeyDown) {
                                false
                            } else {
                                when (keyEvent.nativeKeyEvent.keyCode) {
                                    AndroidKeyEvent.KEYCODE_DPAD_LEFT -> {
                                        onStep(-1)
                                        true
                                    }

                                    AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> {
                                        onStep(1)
                                        true
                                    }

                                    else -> {
                                        false
                                    }
                                }
                            }
                        },
            ) {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.graphicsLayer { alpha = if (canDecrease) 1f else 0.35f },
                    ) {
                        TvIcon(
                            imageVector = ButterfinIcons.ChevronLeft,
                            contentDescription = null,
                            tint = colors.mutedText,
                            modifier = Modifier.size(18.dp),
                        )
                        TvText(
                            text = decreaseLabel,
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.mutedText,
                            maxLines = 1,
                        )
                    }
                    TvText(
                        text = formattedOffset,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = if (offsetMs == 0) Color.White else colors.accent,
                        maxLines = 1,
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.graphicsLayer { alpha = if (canIncrease) 1f else 0.35f },
                    ) {
                        TvText(
                            text = increaseLabel,
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.mutedText,
                            maxLines = 1,
                        )
                        TvIcon(
                            imageVector = ButterfinIcons.ChevronRight,
                            contentDescription = null,
                            tint = colors.mutedText,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SyncAdjusterActionButton(
                    label = stringResource(R.string.sync_reset),
                    primary = false,
                    enabled = canReset,
                    isTv = true,
                    onClick = {
                        stepperFocus.requestFocusSafely()
                        onReset()
                    },
                    modifier =
                        Modifier
                            .focusRequester(resetFocus)
                            .onFocusChanged { state ->
                                if (state.isFocused) {
                                    resetFocused = true
                                } else if (currentCanReset) {
                                    resetFocused = false
                                }
                            }.focusProperties {
                                canFocus = canReset
                                up = stepperFocus
                                down = FocusRequester.Cancel
                                left = FocusRequester.Cancel
                                right = if (showSaveDefault) saveDefaultFocus else FocusRequester.Cancel
                            },
                )
                if (showSaveDefault) {
                    SyncAdjusterActionButton(
                        label = stringResource(R.string.sync_save_default),
                        primary = true,
                        enabled = true,
                        isTv = true,
                        onClick = {
                            stepperFocus.requestFocusSafely()
                            onSaveDefault()
                        },
                        modifier =
                            Modifier
                                .focusRequester(saveDefaultFocus)
                                .onFocusChanged { state ->
                                    if (state.isFocused) {
                                        saveDefaultFocused = true
                                    } else if (currentShowSaveDefault) {
                                        saveDefaultFocused = false
                                    }
                                }.focusProperties {
                                    up = stepperFocus
                                    down = FocusRequester.Cancel
                                    left = if (canReset) resetFocus else FocusRequester.Cancel
                                    right = FocusRequester.Cancel
                                },
                    )
                }
            }
        }
    } else {
        Column(
            modifier =
                modifier
                    .windowInsetsPadding(
                        WindowInsets.displayCutout.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal),
                    ).navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 14.dp)
                    .fillMaxWidth()
                    .widthIn(max = 460.dp)
                    .testTag(SYNC_ADJUSTER_OVERLAY_TEST_TAG)
                    .clip(SYNC_BAR_SHAPE)
                    .background(colors.railSurface.copy(alpha = 0.88f))
                    .border(1.dp, colors.subtleBorder.copy(alpha = 0.75f), SYNC_BAR_SHAPE)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    ).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier =
                        Modifier
                            .weight(1f)
                            .padding(end = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = hint,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (offsetMs == 0) colors.mutedText else colors.accent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(40.dp),
                ) {
                    M3Icon(
                        imageVector = ButterfinIcons.Close,
                        contentDescription = stringResource(R.string.action_close),
                        tint = colors.mutedText,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SyncAdjusterActionButton(
                    label = decreaseLabel,
                    primary = false,
                    enabled = canDecrease,
                    isTv = false,
                    onClick = { onStep(-1) },
                )
                Text(
                    text = formattedOffset,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = if (offsetMs == 0) Color.White else colors.accent,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    modifier = Modifier.weight(1f),
                )
                SyncAdjusterActionButton(
                    label = increaseLabel,
                    primary = false,
                    enabled = canIncrease,
                    isTv = false,
                    onClick = { onStep(1) },
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SyncAdjusterActionButton(
                    label = stringResource(R.string.sync_reset),
                    primary = false,
                    enabled = canReset,
                    isTv = false,
                    onClick = onReset,
                )
                if (showSaveDefault) {
                    SyncAdjusterActionButton(
                        label = stringResource(R.string.sync_save_default),
                        primary = true,
                        enabled = true,
                        isTv = false,
                        onClick = onSaveDefault,
                    )
                }
            }
        }
    }
}

@Composable
private fun SyncAdjusterActionButton(
    label: String,
    primary: Boolean,
    enabled: Boolean,
    isTv: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = ButterfinTheme.colors
    if (isTv) {
        val secondaryBorder =
            remember(colors.subtleBorder) {
                Border(BorderStroke(1.dp, colors.subtleBorder), shape = SYNC_BUTTON_SHAPE)
            }
        val disabledSecondaryBorder =
            remember(colors.subtleBorder) {
                Border(BorderStroke(1.dp, colors.subtleBorder.copy(alpha = 0.4f)), shape = SYNC_BUTTON_SHAPE)
            }
        Surface(
            onClick = { if (enabled) onClick() },
            enabled = enabled,
            shape = ClickableSurfaceDefaults.shape(shape = SYNC_BUTTON_SHAPE),
            colors =
                if (primary) {
                    ClickableSurfaceDefaults.colors(
                        containerColor = colors.accent,
                        contentColor = colors.onAccent,
                        focusedContainerColor = colors.accent,
                        focusedContentColor = colors.onAccent,
                        disabledContainerColor = colors.accent.copy(alpha = 0.4f),
                        disabledContentColor = colors.onAccent.copy(alpha = 0.4f),
                    )
                } else {
                    ClickableSurfaceDefaults.colors(
                        containerColor = Color.White.copy(alpha = 0.12f),
                        contentColor = Color.White,
                        focusedContainerColor = colors.accent,
                        focusedContentColor = colors.onAccent,
                        disabledContainerColor = Color.White.copy(alpha = 0.05f),
                        disabledContentColor = Color.White.copy(alpha = 0.4f),
                    )
                },
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.04f),
            border =
                ClickableSurfaceDefaults.border(
                    border = if (primary) Border.None else secondaryBorder,
                    focusedBorder = SYNC_BUTTON_FOCUSED_BORDER,
                    disabledBorder = if (primary) Border.None else disabledSecondaryBorder,
                ),
            glow = ClickableSurfaceDefaults.glow(),
            modifier = modifier,
        ) {
            TvText(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
    } else {
        val buttonAlpha = if (enabled) 1f else 0.4f
        M3Surface(
            onClick = onClick,
            enabled = enabled,
            shape = SYNC_BUTTON_SHAPE,
            color = if (primary) colors.accent else Color.White.copy(alpha = 0.12f),
            contentColor = if (primary) colors.onAccent else Color.White,
            border = if (primary) null else BorderStroke(1.dp, colors.subtleBorder),
            modifier = modifier.graphicsLayer { alpha = buttonAlpha },
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            )
        }
    }
}

@Composable
private fun AudioLevelingPickerRow(
    mode: AudioNormalizationMode,
    isTv: Boolean,
    onSelectMode: (AudioNormalizationMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = ButterfinTheme.colors
    val active = mode != AudioNormalizationMode.OFF
    val valueText = audioNormalizationModeLabel(mode)
    val valueColor = if (active) colors.accent else colors.mutedText
    if (isTv) {
        val focusedBorder =
            remember(colors.accent) {
                Border(BorderStroke(2.dp, colors.accent), shape = PICKER_ROW_SHAPE)
            }
        val activeBorder =
            remember(colors.accent) {
                Border(BorderStroke(1.dp, colors.accent.copy(alpha = 0.55f)), shape = PICKER_ROW_SHAPE)
            }
        Surface(
            onClick = { onSelectMode(mode.nextMode()) },
            shape = ClickableSurfaceDefaults.shape(shape = PICKER_ROW_SHAPE),
            colors =
                ClickableSurfaceDefaults.colors(
                    containerColor = if (active) colors.accent.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.06f),
                    contentColor = Color.White,
                    focusedContainerColor = colors.cardPlaceholder,
                    focusedContentColor = Color.White,
                ),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.0f),
            border =
                ClickableSurfaceDefaults.border(
                    border = if (active) activeBorder else Border.None,
                    focusedBorder = focusedBorder,
                ),
            glow = ClickableSurfaceDefaults.glow(),
            modifier =
                modifier
                    .fillMaxWidth()
                    .onPreviewKeyEvent { keyEvent ->
                        if (keyEvent.type != KeyEventType.KeyDown) {
                            false
                        } else {
                            when (keyEvent.nativeKeyEvent.keyCode) {
                                AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> {
                                    if (keyEvent.nativeKeyEvent.repeatCount == 0) {
                                        onSelectMode(mode.nextMode())
                                    }
                                    true
                                }

                                AndroidKeyEvent.KEYCODE_DPAD_LEFT -> {
                                    if (keyEvent.nativeKeyEvent.repeatCount == 0) {
                                        onSelectMode(mode.previousMode())
                                    }
                                    true
                                }

                                else -> {
                                    false
                                }
                            }
                        }
                    },
        ) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TvText(
                    text = stringResource(R.string.player_audio_leveling),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier =
                        Modifier
                            .weight(1f)
                            .padding(end = 10.dp),
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TvIcon(
                        imageVector = ButterfinIcons.ChevronLeft,
                        contentDescription = null,
                        tint = colors.mutedText,
                        modifier = Modifier.size(16.dp),
                    )
                    TvText(
                        text = valueText,
                        style = MaterialTheme.typography.labelLarge,
                        color = valueColor,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 152.dp),
                    )
                    TvIcon(
                        imageVector = ButterfinIcons.ChevronRight,
                        contentDescription = null,
                        tint = colors.mutedText,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    } else {
        M3Surface(
            onClick = { onSelectMode(mode.nextMode()) },
            shape = PICKER_ROW_SHAPE,
            color = if (active) colors.accent.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.06f),
            contentColor = Color.White,
            border = if (active) BorderStroke(1.dp, colors.accent.copy(alpha = 0.55f)) else null,
            modifier = modifier.fillMaxWidth(),
        ) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 11.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.player_audio_leveling),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier =
                        Modifier
                            .weight(1f)
                            .padding(end = 10.dp),
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = valueText,
                        style = MaterialTheme.typography.labelLarge,
                        color = valueColor,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 160.dp),
                    )
                    M3Icon(
                        imageVector = ButterfinIcons.ChevronRight,
                        contentDescription = null,
                        tint = colors.mutedText,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun PlaybackOptionsPickerContent(
    selectedSpeed: PlaybackSpeed,
    selectedAspectMode: VideoAspectMode,
    isTv: Boolean,
    onSelectSpeed: (PlaybackSpeed) -> Unit,
    onSelectAspectMode: (VideoAspectMode) -> Unit,
) {
    val colors = ButterfinTheme.colors
    val speeds = PlaybackSpeed.entries
    val aspectModes = VideoAspectMode.entries
    val speedRowSplit = 4
    val speedFocusRequesters = remember { List(speeds.size) { FocusRequester() } }
    val aspectFocusRequesters = remember { List(aspectModes.size) { FocusRequester() } }

    LaunchedEffect(isTv) {
        if (!isTv) return@LaunchedEffect
        val target = speedFocusRequesters[selectedSpeed.ordinal]
        if (!target.requestFocusSafely()) {
            withFrameNanos {}
            target.requestFocusSafely()
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.player_speed_label),
                style = MaterialTheme.typography.labelLarge,
                color = colors.mutedText,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (index in 0 until speedRowSplit) {
                    val speed = speeds[index]
                    OptionsChip(
                        label = playbackSpeedLabel(speed),
                        selected = speed == selectedSpeed,
                        isTv = isTv,
                        onClick = { onSelectSpeed(speed) },
                        modifier =
                            Modifier
                                .weight(1f)
                                .then(
                                    if (isTv) {
                                        Modifier
                                            .focusRequester(speedFocusRequesters[index])
                                            .focusProperties {
                                                up = FocusRequester.Cancel
                                                left =
                                                    if (index == 0) {
                                                        FocusRequester.Cancel
                                                    } else {
                                                        speedFocusRequesters[index - 1]
                                                    }
                                                right =
                                                    if (index == speedRowSplit - 1) {
                                                        FocusRequester.Cancel
                                                    } else {
                                                        speedFocusRequesters[index + 1]
                                                    }
                                                down = speedFocusRequesters[(index + speedRowSplit).coerceAtMost(speeds.lastIndex)]
                                            }
                                    } else {
                                        Modifier
                                    },
                                ),
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (index in speedRowSplit until speeds.size) {
                    val speed = speeds[index]
                    val col = index - speedRowSplit
                    OptionsChip(
                        label = playbackSpeedLabel(speed),
                        selected = speed == selectedSpeed,
                        isTv = isTv,
                        onClick = { onSelectSpeed(speed) },
                        modifier =
                            Modifier
                                .weight(1f)
                                .then(
                                    if (isTv) {
                                        Modifier
                                            .focusRequester(speedFocusRequesters[index])
                                            .focusProperties {
                                                up = speedFocusRequesters[col]
                                                left =
                                                    if (col == 0) {
                                                        FocusRequester.Cancel
                                                    } else {
                                                        speedFocusRequesters[index - 1]
                                                    }
                                                right =
                                                    if (index == speeds.lastIndex) {
                                                        FocusRequester.Cancel
                                                    } else {
                                                        speedFocusRequesters[index + 1]
                                                    }
                                                down = aspectFocusRequesters[col.coerceAtMost(aspectModes.lastIndex)]
                                            }
                                    } else {
                                        Modifier
                                    },
                                ),
                    )
                }
                Spacer(Modifier.weight(1f))
            }
        }

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.player_aspect_label),
                style = MaterialTheme.typography.labelLarge,
                color = colors.mutedText,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (index in aspectModes.indices) {
                    val mode = aspectModes[index]
                    OptionsChip(
                        label = videoAspectModeLabel(mode),
                        selected = mode == selectedAspectMode,
                        isTv = isTv,
                        onClick = { onSelectAspectMode(mode) },
                        modifier =
                            Modifier
                                .weight(1f)
                                .then(
                                    if (isTv) {
                                        Modifier
                                            .focusRequester(aspectFocusRequesters[index])
                                            .focusProperties {
                                                up = speedFocusRequesters[(speedRowSplit + index).coerceAtMost(speeds.lastIndex)]
                                                left =
                                                    if (index == 0) {
                                                        FocusRequester.Cancel
                                                    } else {
                                                        aspectFocusRequesters[index - 1]
                                                    }
                                                right =
                                                    if (index == aspectModes.lastIndex) {
                                                        FocusRequester.Cancel
                                                    } else {
                                                        aspectFocusRequesters[index + 1]
                                                    }
                                                down = FocusRequester.Cancel
                                            }
                                    } else {
                                        Modifier
                                    },
                                ),
                    )
                }
            }
        }
    }
}

@Composable
private fun OptionsChip(
    label: String,
    selected: Boolean,
    isTv: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = ButterfinTheme.colors
    if (isTv) {
        val selectedBorder =
            remember(colors.accent) {
                Border(BorderStroke(1.dp, colors.accent.copy(alpha = 0.7f)), shape = PICKER_ROW_SHAPE)
            }
        val focusedBorder =
            remember(colors.accent) {
                Border(BorderStroke(2.dp, colors.accent), shape = PICKER_ROW_SHAPE)
            }
        Surface(
            selected = selected,
            onClick = onClick,
            shape = SelectableSurfaceDefaults.shape(shape = PICKER_ROW_SHAPE),
            colors =
                SelectableSurfaceDefaults.colors(
                    containerColor = Color.White.copy(alpha = 0.08f),
                    contentColor = Color.White,
                    selectedContainerColor = colors.accent.copy(alpha = 0.22f),
                    selectedContentColor = colors.accent,
                    focusedContainerColor = colors.cardPlaceholder,
                    focusedContentColor = Color.White,
                    focusedSelectedContainerColor = colors.accent.copy(alpha = 0.34f),
                    focusedSelectedContentColor = Color.White,
                ),
            scale =
                SelectableSurfaceDefaults.scale(
                    focusedScale = 1.03f,
                    focusedSelectedScale = 1.03f,
                ),
            border =
                SelectableSurfaceDefaults.border(
                    border = Border.None,
                    selectedBorder = selectedBorder,
                    focusedBorder = focusedBorder,
                    focusedSelectedBorder = focusedBorder,
                ),
            glow = SelectableSurfaceDefaults.glow(),
            modifier = modifier,
        ) {
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                TvText(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    } else {
        M3Surface(
            selected = selected,
            onClick = onClick,
            shape = PICKER_ROW_SHAPE,
            color = if (selected) colors.accent.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.08f),
            contentColor = if (selected) colors.accent else Color.White,
            border = if (selected) BorderStroke(1.dp, colors.accent.copy(alpha = 0.65f)) else null,
            modifier = modifier,
        ) {
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 11.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
internal fun StatsForNerdsOverlay(
    plan: PlaybackPlan,
    selectedAudioIndex: UInt?,
    telemetry: PlayerTelemetry,
    timeline: PlayerTimelineHolder,
    isTv: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = ButterfinTheme.colors
    val unknown = stringResource(R.string.player_stats_unknown)
    val separator = stringResource(R.string.metadata_separator)
    val mediaInfo = plan.mediaInfo

    val playMethodText =
        when (plan.playMethod) {
            PlayMethod.DIRECT_PLAY -> {
                stringResource(R.string.player_method_direct_play)
            }

            PlayMethod.TRANSCODE -> {
                if (plan.isHls) {
                    stringResource(R.string.player_method_transcode_hls)
                } else {
                    stringResource(R.string.player_method_transcode)
                }
            }
        }
    val containerText = mediaInfo.container ?: unknown
    val sourceBitrate = mediaInfo.sourceBitrateBps?.toLong()
    val capBitrate = plan.maxBitrateBps?.toLong()
    val bitrateText =
        when {
            sourceBitrate != null && capBitrate != null -> {
                stringResource(
                    R.string.player_stats_bitrate_capped,
                    bitrateBpsLabel(sourceBitrate),
                    bitrateBpsLabel(capBitrate),
                )
            }

            sourceBitrate != null -> {
                bitrateBpsLabel(sourceBitrate)
            }

            capBitrate != null -> {
                stringResource(
                    R.string.player_stats_bitrate_cap_only,
                    bitrateBpsLabel(capBitrate),
                )
            }

            else -> {
                unknown
            }
        }

    val videoParts =
        buildList {
            mediaInfo.videoCodec?.let { add(it) }
            val w = mediaInfo.videoWidth
            val h = mediaInfo.videoHeight
            if (w != null && h != null) {
                add(stringResource(R.string.player_stats_resolution, w.toInt(), h.toInt()))
            }
            mediaInfo.videoFps
                ?.takeIf { it.isFinite() && it > 0f }
                ?.let { add(stringResource(R.string.player_stats_fps, formatFps(it))) }
            mediaInfo.videoRange?.let { add(it) }
        }
    val videoText = if (videoParts.isEmpty()) unknown else videoParts.joinToString(separator)

    val activeAudio = plan.audioTracks.firstOrNull { it.index == selectedAudioIndex }
    val audioCodec = activeAudio?.codec ?: mediaInfo.audioCodec
    val audioChannels =
        activeAudio?.channelLayout
            ?: (activeAudio?.channels ?: mediaInfo.audioChannels)?.let {
                stringResource(R.string.player_stats_channels, it.toInt())
            }
    val audioLang = activeAudio?.language ?: mediaInfo.audioLanguage
    val audioParts = listOfNotNull(audioCodec, audioChannels, audioLang)
    val audioText = if (audioParts.isEmpty()) unknown else audioParts.joinToString(separator)

    Column(
        modifier =
            modifier
                .width(if (isTv) 320.dp else 220.dp)
                .testTag(PLAYER_STATS_OVERLAY_TEST_TAG)
                .clip(STATS_CARD_SHAPE)
                .background(colors.railSurface.copy(alpha = 0.88f))
                .border(1.dp, colors.subtleBorder.copy(alpha = 0.65f), STATS_CARD_SHAPE)
                .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Text(
            text = stringResource(R.string.player_stats_title),
            style = MaterialTheme.typography.titleSmall,
            color = colors.accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        StatsRow(
            label = stringResource(R.string.player_stats_play_method),
            value = playMethodText,
            isTv = isTv,
        )
        telemetry.directPlayFallbackReason?.let { fallbackReason ->
            StatsRow(
                label = stringResource(R.string.player_stats_fallback),
                value = fallbackReason,
                isTv = isTv,
            )
        }
        StatsRow(
            label = stringResource(R.string.player_stats_container),
            value = containerText,
            isTv = isTv,
        )
        StatsRow(
            label = stringResource(R.string.player_stats_bitrate),
            value = bitrateText,
            isTv = isTv,
        )
        StatsRow(
            label = stringResource(R.string.player_stats_video),
            value = videoText,
            isTv = isTv,
        )
        StatsRow(
            label = stringResource(R.string.player_stats_audio),
            value = audioText,
            isTv = isTv,
        )
        StatsRow(
            label = stringResource(R.string.player_stats_video_decoder),
            value = telemetry.videoDecoderName ?: unknown,
            isTv = isTv,
        )
        StatsRow(
            label = stringResource(R.string.player_stats_audio_decoder),
            value = telemetry.audioDecoderName ?: unknown,
            isTv = isTv,
        )
        StatsLiveTelemetryRows(timeline = timeline, isTv = isTv)
    }
}

@Composable
private fun StatsLiveTelemetryRows(
    timeline: PlayerTimelineHolder,
    isTv: Boolean,
) {
    val bufferText =
        stringResource(
            R.string.player_stats_buffer_seconds,
            timeline.bufferedAheadMs / MS_PER_SECOND_DOUBLE,
        )
    StatsRow(
        label = stringResource(R.string.player_stats_buffer),
        value = bufferText,
        isTv = isTv,
    )
    StatsRow(
        label = stringResource(R.string.player_stats_dropped_frames),
        value = timeline.droppedFrames.toString(),
        isTv = isTv,
    )
}

@Composable
internal fun skipSegmentLabel(kind: MediaSegmentKind): String =
    stringResource(
        when (kind) {
            MediaSegmentKind.INTRO -> R.string.player_skip_intro
            MediaSegmentKind.RECAP -> R.string.player_skip_recap
            MediaSegmentKind.OUTRO -> R.string.player_skip_outro
            MediaSegmentKind.PREVIEW -> R.string.player_skip_preview
            MediaSegmentKind.COMMERCIAL -> R.string.player_skip_commercial
        },
    )

@Composable
internal fun autoSkippedSegmentLabel(kind: MediaSegmentKind): String =
    stringResource(
        when (kind) {
            MediaSegmentKind.INTRO -> R.string.player_skipped_intro
            MediaSegmentKind.RECAP -> R.string.player_skipped_recap
            MediaSegmentKind.OUTRO -> R.string.player_skipped_outro
            MediaSegmentKind.PREVIEW -> R.string.player_skipped_preview
            MediaSegmentKind.COMMERCIAL -> R.string.player_skipped_commercial
        },
    )

@Composable
internal fun SkipSegmentPill(
    kind: MediaSegmentKind,
    isTv: Boolean,
    onSkip: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = ButterfinTheme.colors
    val label = skipSegmentLabel(kind)
    if (isTv) {
        val defaultBorder =
            remember(colors.accent) {
                Border(BorderStroke(1.5.dp, colors.accent.copy(alpha = 0.85f)), shape = SKIP_PILL_SHAPE)
            }
        Surface(
            onClick = onSkip,
            shape = ClickableSurfaceDefaults.shape(shape = SKIP_PILL_SHAPE),
            colors =
                ClickableSurfaceDefaults.colors(
                    containerColor = colors.railSurface.copy(alpha = 0.92f),
                    contentColor = Color.White,
                    focusedContainerColor = colors.accent,
                    focusedContentColor = colors.onAccent,
                ),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.04f),
            border =
                ClickableSurfaceDefaults.border(
                    border = defaultBorder,
                    focusedBorder = SKIP_PILL_FOCUSED_BORDER,
                ),
            glow = ClickableSurfaceDefaults.glow(),
            modifier = modifier,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 11.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TvIcon(
                    imageVector = ButterfinIcons.SkipNext,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                )
                TvText(
                    text = label,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    } else {
        M3Surface(
            onClick = onSkip,
            shape = SKIP_PILL_SHAPE,
            color = colors.railSurface.copy(alpha = 0.92f),
            contentColor = Color.White,
            border = BorderStroke(1.5.dp, colors.accent),
            modifier = modifier,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                M3Icon(
                    imageVector = ButterfinIcons.SkipNext,
                    contentDescription = null,
                    tint = colors.accent,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
internal fun AutoSkippedSegmentNotice(
    kind: MediaSegmentKind,
    isTv: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = ButterfinTheme.colors
    Row(
        modifier =
            modifier
                .clip(SKIP_PILL_SHAPE)
                .background(colors.railSurface.copy(alpha = 0.88f))
                .border(1.dp, colors.accent.copy(alpha = 0.55f), SKIP_PILL_SHAPE)
                .padding(
                    horizontal = if (isTv) 16.dp else 14.dp,
                    vertical = if (isTv) 9.dp else 8.dp,
                ),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        M3Icon(
            imageVector = ButterfinIcons.SkipNext,
            contentDescription = null,
            tint = colors.accent,
            modifier = Modifier.size(if (isTv) 18.dp else 16.dp),
        )
        Text(
            text = autoSkippedSegmentLabel(kind),
            style = if (isTv) MaterialTheme.typography.labelLarge else MaterialTheme.typography.labelMedium,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun UpNextCard(
    state: UpNextState,
    isTv: Boolean,
    onPlayNext: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
    playNextModifier: Modifier = Modifier,
    cancelModifier: Modifier = Modifier,
) {
    val colors = ButterfinTheme.colors
    val eyebrow =
        if (state.remainingSeconds != null) {
            stringResource(R.string.player_up_next_countdown, state.remainingSeconds)
        } else {
            stringResource(R.string.player_up_next)
        }
    val episodeCode = episodeCodeText(state.episode.seasonNumber, state.episode.episodeNumber)

    Column(
        modifier =
            modifier
                .widthIn(max = if (isTv) TV_UP_NEXT_CARD_WIDTH else MOBILE_UP_NEXT_CARD_WIDTH)
                .clip(UP_NEXT_CARD_SHAPE)
                .background(colors.railSurface.copy(alpha = 0.94f))
                .border(1.dp, colors.subtleBorder.copy(alpha = 0.75f), UP_NEXT_CARD_SHAPE)
                .then(
                    if (isTv) {
                        Modifier.focusGroup()
                    } else {
                        Modifier.clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {},
                        )
                    },
                ).padding(if (isTv) 14.dp else 12.dp),
        verticalArrangement = Arrangement.spacedBy(if (isTv) 12.dp else 10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MediaArtwork(
                url = state.episode.imageUrl,
                contentDescription = state.episode.title,
                mediaKind = MediaKind.EPISODE,
                crossfadeMs = 0,
                modifier =
                    Modifier
                        .size(
                            width = if (isTv) TV_UP_NEXT_THUMB_WIDTH else MOBILE_UP_NEXT_THUMB_WIDTH,
                            height = if (isTv) TV_UP_NEXT_THUMB_HEIGHT else MOBILE_UP_NEXT_THUMB_HEIGHT,
                        ).clip(UP_NEXT_THUMB_SHAPE),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = eyebrow,
                    style = if (isTv) MaterialTheme.typography.labelLarge else MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (episodeCode != null) {
                    Text(
                        text = episodeCode,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.mutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = state.episode.title,
                    style = if (isTv) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium,
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            UpNextActionButton(
                label = stringResource(R.string.player_play_next),
                primary = true,
                isTv = isTv,
                icon = ButterfinIcons.Play,
                onClick = onPlayNext,
                modifier = playNextModifier.weight(1f),
            )
            UpNextActionButton(
                label = stringResource(R.string.action_cancel),
                primary = false,
                isTv = isTv,
                icon = null,
                onClick = onCancel,
                modifier = cancelModifier,
            )
        }
    }
}

@Composable
private fun UpNextActionButton(
    label: String,
    primary: Boolean,
    isTv: Boolean,
    icon: ImageVector?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = ButterfinTheme.colors
    if (isTv) {
        val secondaryBorder =
            remember(colors.subtleBorder) {
                Border(BorderStroke(1.dp, colors.subtleBorder), shape = UP_NEXT_BUTTON_SHAPE)
            }
        Surface(
            onClick = onClick,
            shape = ClickableSurfaceDefaults.shape(shape = UP_NEXT_BUTTON_SHAPE),
            colors =
                if (primary) {
                    ClickableSurfaceDefaults.colors(
                        containerColor = colors.accent,
                        contentColor = colors.onAccent,
                        focusedContainerColor = colors.accent,
                        focusedContentColor = colors.onAccent,
                    )
                } else {
                    ClickableSurfaceDefaults.colors(
                        containerColor = Color.White.copy(alpha = 0.12f),
                        contentColor = Color.White,
                        focusedContainerColor = colors.accent,
                        focusedContentColor = colors.onAccent,
                    )
                },
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.04f),
            border =
                ClickableSurfaceDefaults.border(
                    border = if (primary) Border.None else secondaryBorder,
                    focusedBorder = UP_NEXT_BUTTON_FOCUSED_BORDER,
                ),
            glow = ClickableSurfaceDefaults.glow(),
            modifier = modifier,
        ) {
            Row(
                modifier =
                    Modifier
                        .then(if (primary) Modifier.fillMaxWidth() else Modifier)
                        .padding(horizontal = 16.dp, vertical = 9.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (icon != null) {
                    TvIcon(
                        imageVector = icon,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                }
                TvText(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    } else {
        M3Surface(
            onClick = onClick,
            shape = UP_NEXT_BUTTON_SHAPE,
            color = if (primary) colors.accent else Color.White.copy(alpha = 0.12f),
            contentColor = if (primary) colors.onAccent else Color.White,
            border = if (primary) null else BorderStroke(1.dp, colors.subtleBorder),
            modifier = modifier,
        ) {
            Row(
                modifier =
                    Modifier
                        .then(if (primary) Modifier.fillMaxWidth() else Modifier)
                        .padding(horizontal = 14.dp, vertical = 9.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (icon != null) {
                    M3Icon(
                        imageVector = icon,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                }
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun buildPickerListItems(
    picker: PlayerPicker,
    plan: PlaybackPlan,
    activeChapterIndex: Int,
    selectedAudioIndex: UInt?,
    selectedSubtitle: SubtitleSelection,
): List<PickerListItem> {
    val separator = stringResource(R.string.metadata_separator)
    return when (picker) {
        PlayerPicker.Chapters -> {
            plan.chapters.mapIndexed { index, chapter ->
                val startMs = chapter.startPositionMs.coerceAtMost(Long.MAX_VALUE.toULong()).toLong()
                PickerListItem.Option(
                    PickerEntry(
                        key = "c-${chapter.index}",
                        title = chapterDisplayTitle(chapter, index + 1),
                        detail = formatTimestampMs(startMs),
                        imageUrl = chapter.imageUrl,
                        selected = index == activeChapterIndex,
                        action = PickerAction.Chapter(chapter),
                    ),
                )
            }
        }

        PlayerPicker.Quality -> {
            val sourceDetail = plan.mediaInfo.sourceBitrateBps?.let { bitrateBpsLabel(it.toLong()) }
            val hasMultipleVersions = plan.mediaVersions.size > 1
            buildList {
                if (hasMultipleVersions) {
                    add(
                        PickerListItem.SectionHeader(
                            key = "hdr-version",
                            title = stringResource(R.string.player_version),
                        ),
                    )
                    for (version in plan.mediaVersions) {
                        add(
                            PickerListItem.Option(
                                PickerEntry(
                                    key = "v-${version.id}",
                                    title = version.name,
                                    detail = mediaVersionSpecLine(version),
                                    selected = version.id == plan.mediaSourceId,
                                    action = PickerAction.Version(version),
                                ),
                            ),
                        )
                    }
                    if (plan.bitrateOptions.isNotEmpty()) {
                        add(
                            PickerListItem.SectionHeader(
                                key = "hdr-quality",
                                title = stringResource(R.string.player_quality),
                            ),
                        )
                    }
                }
                for (option in plan.bitrateOptions) {
                    val label = bitrateOptionLabel(option)
                    val detail = if (option.maxBitrateBps == null) sourceDetail else null
                    add(
                        PickerListItem.Option(
                            PickerEntry(
                                key = "q-${option.maxBitrateBps?.toLong() ?: -1L}",
                                title = label,
                                detail = detail,
                                selected = option.maxBitrateBps == plan.maxBitrateBps,
                                action = PickerAction.Bitrate(option),
                            ),
                        ),
                    )
                }
            }
        }

        PlayerPicker.Audio -> {
            plan.audioTracks.map { track ->
                val primary =
                    track.title
                        ?: track.language
                        ?: stringResource(R.string.player_audio_fallback, track.index.toInt())
                val detailParts =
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
                PickerListItem.Option(
                    PickerEntry(
                        key = "a-${track.index}",
                        title = primary,
                        detail = detailParts.takeIf { it.isNotEmpty() }?.joinToString(separator),
                        selected = track.index == selectedAudioIndex,
                        action = PickerAction.Audio(track),
                    ),
                )
            }
        }

        PlayerPicker.Subtitles -> {
            buildList {
                add(
                    PickerListItem.Option(
                        PickerEntry(
                            key = "s-off",
                            title = stringResource(R.string.player_subtitles_off),
                            detail = null,
                            selected = selectedSubtitle is SubtitleSelection.Off,
                            action = PickerAction.Subtitle(SubtitleSelection.Off),
                        ),
                    ),
                )
                val forcedLabel = stringResource(R.string.player_subtitle_forced)
                val burnInLabel = stringResource(R.string.player_subtitle_burn_in)
                for (track in plan.subtitleTracks) {
                    val primary =
                        track.title
                            ?: track.language
                            ?: stringResource(R.string.player_subtitle_fallback, track.index.toInt())
                    val detailParts =
                        buildList {
                            track.codec?.let { codec ->
                                if (!primary.contains(codec, ignoreCase = true)) {
                                    add(codec)
                                }
                            }
                            if (track.isForced && !primary.contains(forcedLabel, ignoreCase = true)) {
                                add(forcedLabel)
                            }
                            if (
                                !track.directPlaySupported ||
                                (plan.playMethod == PlayMethod.TRANSCODE && track.delivery == SubtitleDelivery.BURNED_IN)
                            ) {
                                add(burnInLabel)
                            }
                        }
                    val selection = SubtitleSelection.Track(track.index)
                    add(
                        PickerListItem.Option(
                            PickerEntry(
                                key = "s-${track.index}",
                                title = primary,
                                detail = detailParts.takeIf { it.isNotEmpty() }?.joinToString(separator),
                                selected = selectedSubtitle == selection,
                                action = PickerAction.Subtitle(selection),
                            ),
                        ),
                    )
                }
                add(PickerListItem.Divider(key = "s-search-divider"))
                add(
                    PickerListItem.Option(
                        PickerEntry(
                            key = "s-search-remote",
                            title = stringResource(R.string.player_search_subtitles),
                            detail = null,
                            leadingIcon = ButterfinIcons.Search,
                            showChevron = true,
                            testTag = PLAYER_SEARCH_SUBTITLES_ROW_TEST_TAG,
                            selected = false,
                            action = PickerAction.SearchSubtitles,
                        ),
                    ),
                )
            }
        }

        PlayerPicker.Options -> {
            emptyList()
        }
    }
}

@Composable
private fun PickerOptionRowContent(
    title: String,
    detail: String?,
    imageUrl: String?,
    leadingIcon: ImageVector?,
    showChevron: Boolean,
    selected: Boolean,
    isTv: Boolean,
) {
    val colors = ButterfinTheme.colors
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = if (isTv) 10.dp else 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leadingIcon != null) {
            if (isTv) {
                TvIcon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    tint = colors.accent,
                    modifier = Modifier.size(18.dp),
                )
            } else {
                M3Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    tint = colors.accent,
                    modifier = Modifier.size(18.dp),
                )
            }
            Spacer(Modifier.width(10.dp))
        }
        if (imageUrl != null) {
            MediaArtwork(
                url = imageUrl,
                contentDescription = title,
                mediaKind = MediaKind.EPISODE,
                compactPlaceholder = true,
                crossfadeMs = 0,
                modifier =
                    Modifier
                        .size(
                            width = if (isTv) TV_CHAPTER_THUMB_WIDTH else MOBILE_CHAPTER_THUMB_WIDTH,
                            height = if (isTv) TV_CHAPTER_THUMB_HEIGHT else MOBILE_CHAPTER_THUMB_HEIGHT,
                        ).clip(CHAPTER_THUMB_SHAPE),
            )
            Spacer(Modifier.width(12.dp))
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            if (isTv) {
                TvText(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!detail.isNullOrBlank()) {
                    TvText(
                        text = detail,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.mutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            } else {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!detail.isNullOrBlank()) {
                    Text(
                        text = detail,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.mutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        if (selected) {
            Spacer(Modifier.width(10.dp))
            if (isTv) {
                TvIcon(
                    imageVector = ButterfinIcons.Check,
                    contentDescription = null,
                    tint = colors.accent,
                    modifier = Modifier.size(18.dp),
                )
            } else {
                M3Icon(
                    imageVector = ButterfinIcons.Check,
                    contentDescription = null,
                    tint = colors.accent,
                    modifier = Modifier.size(18.dp),
                )
            }
        } else if (showChevron) {
            Spacer(Modifier.width(10.dp))
            if (isTv) {
                TvIcon(
                    imageVector = ButterfinIcons.ChevronRight,
                    contentDescription = null,
                    tint = colors.mutedText,
                    modifier = Modifier.size(16.dp),
                )
            } else {
                M3Icon(
                    imageVector = ButterfinIcons.ChevronRight,
                    contentDescription = null,
                    tint = colors.mutedText,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

@Composable
private fun StatsRow(
    label: String,
    value: String,
    isTv: Boolean,
) {
    val colors = ButterfinTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = colors.mutedText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = if (isTv) 136.dp else 96.dp),
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.labelSmall,
            color = Color.White,
            textAlign = TextAlign.End,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

private fun formatFps(fps: Float): String {
    val rounded = fps.roundToInt()
    return if (abs(fps - rounded) < FPS_INTEGER_TOLERANCE) {
        rounded.toString()
    } else {
        String.format(Locale.US, "%.2f", fps)
    }
}
