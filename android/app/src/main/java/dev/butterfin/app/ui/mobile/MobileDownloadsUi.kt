package dev.butterfin.app.ui.mobile

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.FlowRowScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.butterfin.app.ButterfinRuntime
import dev.butterfin.app.R
import dev.butterfin.app.downloads.DownloadTransferMetrics
import dev.butterfin.app.downloads.DownloadsState
import dev.butterfin.app.downloads.downloadProgressPercent
import dev.butterfin.app.downloads.formatActiveTransferProgress
import dev.butterfin.app.downloads.formatBytesCompact
import dev.butterfin.app.state.AppEvent
import dev.butterfin.app.state.DownloadSheetState
import dev.butterfin.app.state.toSafeLong
import dev.butterfin.app.ui.shared.ButterfinIcons
import dev.butterfin.app.ui.shared.ButterfinTheme
import dev.butterfin.app.ui.shared.MediaArtwork
import dev.butterfin.app.ui.shared.audioTrackTitle
import dev.butterfin.app.ui.shared.itemSubtitleText
import dev.butterfin.app.ui.shared.subtitleTrackTitle
import uniffi.butterfin_core.AppSettings
import uniffi.butterfin_core.DownloadBatchEpisode
import uniffi.butterfin_core.DownloadCompatibilityWarning
import uniffi.butterfin_core.DownloadDeleteScope
import uniffi.butterfin_core.DownloadFailureReason
import uniffi.butterfin_core.DownloadItem
import uniffi.butterfin_core.DownloadPrepareResult
import uniffi.butterfin_core.DownloadQuality
import uniffi.butterfin_core.DownloadQualityOption
import uniffi.butterfin_core.DownloadStatus
import uniffi.butterfin_core.EnqueueDownloadRequest
import uniffi.butterfin_core.MediaKind
import uniffi.butterfin_core.SubtitleTrack
import java.util.Collections

internal const val MOBILE_DOWNLOAD_SHEET_TEST_TAG = "mobile-download-sheet"
internal const val MOBILE_DOWNLOAD_CONFIRM_BUTTON_TEST_TAG = "mobile-download-confirm-button"
internal const val MOBILE_DOWNLOAD_WARNING_TEST_TAG = "mobile-download-warning"
internal const val MOBILE_DOWNLOAD_BURN_IN_ROW_TEST_TAG = "mobile-download-burn-in-row"
internal const val MOBILE_DOWNLOADS_SETTINGS_TEST_TAG = "mobile-downloads-settings"
internal const val MOBILE_DOWNLOAD_BADGE_TEST_TAG_PREFIX = "mobile-download-badge-"
internal const val MOBILE_DOWNLOADS_SCREEN_TEST_TAG = "mobile-downloads-screen"
internal const val MOBILE_DOWNLOADS_LIST_TEST_TAG = "mobile-downloads-list"
internal const val MOBILE_DOWNLOADS_TOP_BAR_BUTTON_TEST_TAG = "mobile-downloads-top-bar-button"
internal const val MOBILE_DOWNLOAD_STEPPER_DECREASE_TEST_TAG = "mobile-download-stepper-decrease"
internal const val MOBILE_DOWNLOAD_STEPPER_INCREASE_TEST_TAG = "mobile-download-stepper-increase"
internal const val MOBILE_DOWNLOAD_MOVE_UP_TAG_PREFIX = "mobile-download-move-up-"
internal const val MOBILE_DOWNLOAD_MOVE_DOWN_TAG_PREFIX = "mobile-download-move-down-"
internal const val MOBILE_DOWNLOAD_DELETE_TAG_PREFIX = "mobile-download-delete-"

private val DOWNLOAD_OPTION_ROW_SHAPE = RoundedCornerShape(12.dp)
private val DOWNLOAD_CARD_SHAPE = RoundedCornerShape(14.dp)
private val DOWNLOAD_EPISODE_CARD_SHAPE = RoundedCornerShape(10.dp)
private val DOWNLOAD_POSTER_SHAPE = RoundedCornerShape(8.dp)
private val DOWNLOAD_PROGRESS_BAR_SHAPE = RoundedCornerShape(999.dp)
private val SERIES_BADGE_PILL_SHAPE = RoundedCornerShape(999.dp)
private val DOWNLOAD_WARNING_COLOR = Color(0xFFF5B749)
private const val DEFAULT_BATCH_EPISODE_LIMIT = 3

@Stable
internal class DownloadsStateHolder(
    initial: DownloadsState = DownloadsState(),
) {
    var state by mutableStateOf(initial)
}

internal val LocalDownloadsStateHolder =
    staticCompositionLocalOf { DownloadsStateHolder() }

@Composable
internal fun <T> rememberDownloadsSlice(
    vararg keys: Any?,
    selector: (DownloadsState) -> T,
): State<T> {
    val holder = LocalDownloadsStateHolder.current
    return remember(holder, *keys) { derivedStateOf { selector(holder.state) } }
}

@Immutable
internal data class DownloadTransferActionUi(
    val icon: ImageVector,
    @StringRes val labelRes: Int,
    val pauseTarget: Boolean,
    @StringRes val stateDescriptionRes: Int? = null,
)

internal fun downloadPauseOrRetryUi(status: DownloadStatus): DownloadTransferActionUi? =
    when (status) {
        DownloadStatus.QUEUED -> {
            DownloadTransferActionUi(
                icon = ButterfinIcons.Pause,
                labelRes = R.string.action_pause,
                pauseTarget = true,
                stateDescriptionRes = R.string.download_status_queued,
            )
        }

        DownloadStatus.DOWNLOADING -> DownloadTransferActionUi(ButterfinIcons.Pause, R.string.action_pause, true)

        DownloadStatus.PAUSED -> {
            DownloadTransferActionUi(
                icon = ButterfinIcons.Play,
                labelRes = R.string.action_resume_plain,
                pauseTarget = false,
                stateDescriptionRes = R.string.download_status_paused,
            )
        }

        DownloadStatus.FAILED -> {
            DownloadTransferActionUi(
                icon = ButterfinIcons.Replay,
                labelRes = R.string.action_retry,
                pauseTarget = false,
                stateDescriptionRes = R.string.download_status_failed,
            )
        }

        DownloadStatus.COMPLETED -> null
    }

@Immutable
internal data class CompactDownloadBadge(
    val status: DownloadStatus,
    val progressPercent: Int,
    val seriesCompletedCount: Int = 0,
)

@Immutable
private data class DownloadsTopBarIndicator(
    val hasActive: Boolean,
    val downloadingProgressPercent: Int?,
)

@Immutable
private data class DownloadsSettingsSummarySlice(
    val activeDownloadCount: Int,
    val completedCount: Int,
    val completedBytes: Long,
)

@Composable
private fun EllipsisText(
    text: String,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    fontWeight: FontWeight? = null,
    maxLines: Int = 1,
) {
    Text(text, modifier, color, fontWeight = fontWeight, maxLines = maxLines, overflow = TextOverflow.Ellipsis, style = style)
}

@Composable
internal fun DownloadProgressBar(
    progressFraction: Float,
    isPaused: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = ButterfinTheme.colors
    LinearProgressIndicator(
        progress = { progressFraction.coerceIn(0f, 1f) },
        color = if (isPaused) colors.mutedText else colors.accent,
        trackColor = colors.background,
        modifier = modifier.fillMaxWidth().height(if (isPaused) 3.dp else 4.dp).clip(DOWNLOAD_PROGRESS_BAR_SHAPE),
    )
}

@Composable
internal fun DownloadProgressRing(
    progressPercent: Int,
    isIndeterminate: Boolean,
    size: Dp = 20.dp,
    strokeWidth: Dp = 2.dp,
) {
    val colors = ButterfinTheme.colors
    val trackColor = colors.subtleBorder.copy(alpha = 0.45f)
    val modifier = Modifier.size(size)
    if (isIndeterminate) {
        CircularProgressIndicator(modifier, colors.accent, strokeWidth, trackColor)
    } else {
        CircularProgressIndicator({ (progressPercent / 100f).coerceIn(0f, 1f) }, modifier, colors.accent, strokeWidth, trackColor)
    }
}

@Composable
internal fun DownloadTransferControls(
    item: DownloadItem,
    dispatch: (AppEvent) -> Unit,
    compact: Boolean = false,
) {
    val colors = ButterfinTheme.colors
    val buttonMod = if (compact) Modifier.size(36.dp) else Modifier
    val primaryIconMod = if (compact) Modifier.size(20.dp) else Modifier
    val cancelIconMod = if (compact) Modifier.size(19.dp) else Modifier

    downloadPauseOrRetryUi(item.status)?.let { action ->
        IconButton(
            onClick = { dispatch(AppEvent.SetDownloadPaused(item.downloadId, paused = action.pauseTarget)) },
            modifier = buttonMod,
        ) {
            Icon(action.icon, stringResource(action.labelRes), primaryIconMod, if (action.pauseTarget) Color.White else colors.accent)
        }
    }

    IconButton(
        onClick = { dispatch(AppEvent.DeleteDownloads(DownloadDeleteScope.Item(item.downloadId))) },
        modifier = buttonMod,
    ) {
        Icon(ButterfinIcons.Close, stringResource(R.string.action_cancel), cancelIconMod, colors.mutedText)
    }
}

@Composable
internal fun formatDownloadTransferStatusLine(
    item: DownloadItem,
    metrics: DownloadTransferMetrics?,
): String {
    val context = LocalContext.current
    return when (item.status) {
        DownloadStatus.QUEUED -> stringResource(R.string.download_status_queued)

        DownloadStatus.DOWNLOADING -> formatActiveTransferProgress(context, item, metrics)

        DownloadStatus.PAUSED -> stringResource(R.string.download_status_paused_progress, downloadProgressPercent(item))

        DownloadStatus.FAILED -> {
            item.failureReason?.let { downloadFailureReasonText(it) }
                ?: stringResource(R.string.download_status_failed)
        }

        DownloadStatus.COMPLETED -> stringResource(R.string.download_status_downloaded)
    }
}

@Composable
internal fun MobileDownloadsTopBarButton(
    onClick: () -> Unit,
    tint: Color,
    modifier: Modifier = Modifier,
) {
    val colors = ButterfinTheme.colors
    val indicator by rememberDownloadsSlice { state ->
        DownloadsTopBarIndicator(
            hasActive = state.hasActiveOrQueued,
            downloadingProgressPercent = state.activeDownloadingItem?.let { downloadProgressPercent(it) },
        )
    }
    val downloadingPercent = indicator.downloadingProgressPercent
    val desc = stringResource(R.string.settings_category_downloads)

    IconButton(onClick = onClick, modifier = modifier.testTag(MOBILE_DOWNLOADS_TOP_BAR_BUTTON_TEST_TAG)) {
        Box(modifier = Modifier.size(28.dp), contentAlignment = Alignment.Center) {
            if (downloadingPercent != null) {
                DownloadProgressRing(downloadingPercent, isIndeterminate = downloadingPercent <= 0, size = 26.dp)
                Icon(ButterfinIcons.Download, desc, Modifier.size(15.dp), colors.accent)
            } else {
                Icon(ButterfinIcons.Download, desc, Modifier.size(24.dp), if (indicator.hasActive) colors.accent else tint)
                if (indicator.hasActive) {
                    Box(
                        Modifier
                            .align(Alignment.TopEnd)
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(colors.accent),
                    )
                }
            }
        }
    }
}

@Composable
internal fun MobileDownloadStatusBadge(
    itemId: String,
    modifier: Modifier = Modifier,
    mediaKind: MediaKind = MediaKind.MOVIE,
) {
    val badge by rememberDownloadsSlice(itemId, mediaKind) { resolveCompactDownloadBadge(it, itemId, mediaKind) }
    val current = badge ?: return
    val colors = ButterfinTheme.colors
    val tagMod = modifier.testTag("$MOBILE_DOWNLOAD_BADGE_TEST_TAG_PREFIX$itemId")

    if (current.status == DownloadStatus.COMPLETED && current.seriesCompletedCount > 0) {
        Row(
            modifier =
                tagMod
                    .height(22.dp)
                    .clip(SERIES_BADGE_PILL_SHAPE)
                    .background(colors.accent)
                    .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Icon(ButterfinIcons.Download, stringResource(R.string.download_status_downloaded), Modifier.size(12.dp), colors.onAccent)
            EllipsisText(
                text = current.seriesCompletedCount.toString(),
                style = MaterialTheme.typography.labelSmall,
                color = colors.onAccent,
                fontWeight = FontWeight.Bold,
            )
        }
        return
    }

    val isCompleted = current.status == DownloadStatus.COMPLETED
    val borderColor = if (isCompleted) colors.accent else colors.subtleBorder.copy(alpha = 0.7f)
    Box(
        modifier =
            tagMod
                .size(if (current.status == DownloadStatus.DOWNLOADING) 24.dp else 22.dp)
                .clip(CircleShape)
                .background(if (isCompleted) colors.accent else colors.background.copy(alpha = 0.88f))
                .border(1.dp, borderColor, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        when (current.status) {
            DownloadStatus.DOWNLOADING -> {
                DownloadProgressRing(current.progressPercent, isIndeterminate = current.progressPercent <= 0, size = 20.dp)
                val desc = stringResource(R.string.download_status_downloading_percent, current.progressPercent)
                Icon(ButterfinIcons.Download, desc, Modifier.size(11.dp), colors.accent)
            }

            DownloadStatus.COMPLETED -> {
                Icon(ButterfinIcons.Download, stringResource(R.string.download_status_downloaded), Modifier.size(13.dp), colors.onAccent)
            }

            DownloadStatus.QUEUED -> {
                Icon(ButterfinIcons.Download, stringResource(R.string.download_status_queued), Modifier.size(13.dp), colors.mutedText)
            }

            DownloadStatus.PAUSED -> {
                Icon(ButterfinIcons.Pause, stringResource(R.string.download_status_paused), Modifier.size(12.dp), colors.mutedText)
            }

            DownloadStatus.FAILED -> {
                val desc = stringResource(R.string.download_status_failed)
                Icon(ButterfinIcons.Close, desc, Modifier.size(12.dp), MaterialTheme.colorScheme.error)
            }
        }
    }
}

internal fun resolveCompactDownloadBadge(
    state: DownloadsState,
    itemId: String,
    mediaKind: MediaKind,
): CompactDownloadBadge? =
    if (mediaKind == MediaKind.SERIES) {
        val summary = state.bySeriesId[itemId] ?: return null
        when {
            summary.activeCount > 0 -> {
                summary.downloadingProgressPercent?.let { CompactDownloadBadge(DownloadStatus.DOWNLOADING, it) }
                    ?: CompactDownloadBadge(DownloadStatus.QUEUED, 0)
            }

            summary.failedCount > 0 -> CompactDownloadBadge(DownloadStatus.FAILED, 0)

            summary.pausedCount > 0 -> CompactDownloadBadge(DownloadStatus.PAUSED, 0)

            summary.completedCount > 0 -> CompactDownloadBadge(DownloadStatus.COMPLETED, 100, summary.completedCount)

            else -> null
        }
    } else {
        state.byItemId[itemId]?.let { CompactDownloadBadge(it.status, downloadProgressPercent(it)) }
    }

@Composable
private fun downloadQualityLabel(quality: DownloadQuality): String =
    stringResource(
        when (quality) {
            DownloadQuality.ORIGINAL -> R.string.download_quality_original
            DownloadQuality.HIGH1080P -> R.string.download_quality_high
            DownloadQuality.BALANCED720P -> R.string.download_quality_balanced
            DownloadQuality.COMPACT720P -> R.string.download_quality_compact
            DownloadQuality.DATA_SAVER480P -> R.string.download_quality_data_saver
        },
    )

@Composable
private fun downloadQualityDescription(quality: DownloadQuality): String =
    stringResource(
        when (quality) {
            DownloadQuality.ORIGINAL -> R.string.download_quality_original_desc
            DownloadQuality.HIGH1080P -> R.string.download_quality_high_desc
            DownloadQuality.BALANCED720P -> R.string.download_quality_balanced_desc
            DownloadQuality.COMPACT720P -> R.string.download_quality_compact_desc
            DownloadQuality.DATA_SAVER480P -> R.string.download_quality_data_saver_desc
        },
    )

@Composable
private fun downloadCompatibilityWarningText(warning: DownloadCompatibilityWarning): String =
    stringResource(
        when (warning) {
            DownloadCompatibilityWarning.UNSUPPORTED_AUDIO -> R.string.download_warning_unsupported_audio
            DownloadCompatibilityWarning.UNSUPPORTED_VIDEO -> R.string.download_warning_unsupported_video
            DownloadCompatibilityWarning.UNSUPPORTED_HDR -> R.string.download_warning_unsupported_hdr
        },
    )

@Composable
private fun downloadFailureReasonText(reason: DownloadFailureReason): String =
    stringResource(
        when (reason) {
            DownloadFailureReason.NETWORK -> R.string.download_error_network
            DownloadFailureReason.INSUFFICIENT_STORAGE -> R.string.download_error_storage
            DownloadFailureReason.AUTH -> R.string.download_error_auth
            DownloadFailureReason.MISSING_FILES -> R.string.download_error_missing_files
            DownloadFailureReason.SERVER_ERROR -> R.string.download_error_server
        },
    )

@Composable
private fun downloadSizeLabel(option: DownloadQualityOption): String? {
    val bytes = option.estimatedBytes?.toSafeLong()?.takeIf { it > 0L } ?: return null
    val formatted = formatBytesCompact(bytes)
    return if (option.isExactSize) formatted else stringResource(R.string.download_size_approx, formatted)
}

internal fun aggregateBatchQualityOptions(episodes: List<DownloadBatchEpisode>): List<DownloadQualityOption> {
    if (episodes.isEmpty()) return emptyList()
    val present = episodes.flatMapTo(mutableSetOf()) { ep -> ep.qualityOptions.map { it.quality } }
    return DownloadQuality.entries.mapNotNull { quality ->
        if (quality !in present) return@mapNotNull null
        var totalBytes = 0uL
        var anyKnownBytes = false
        var allExact = true
        var warning: DownloadCompatibilityWarning? = null
        for (episode in episodes) {
            val exactMatch = episode.qualityOptions.firstOrNull { it.quality == quality }
            val option = exactMatch ?: episode.qualityOptions.firstOrNull { it.quality == DownloadQuality.ORIGINAL }
            if (exactMatch == null || option == null) allExact = false
            if (option == null) continue
            val bytes = option.estimatedBytes
            if (bytes != null) {
                anyKnownBytes = true
                totalBytes = if (ULong.MAX_VALUE - totalBytes < bytes) ULong.MAX_VALUE else totalBytes + bytes
            } else {
                allExact = false
            }
            if (!option.isExactSize) allExact = false
            if (warning == null && option.compatibilityWarning != null) warning = option.compatibilityWarning
        }
        DownloadQualityOption(quality, totalBytes.takeIf { anyKnownBytes }, allExact, warning)
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun MobileDownloadBottomSheet(
    sheet: DownloadSheetState,
    dispatch: (AppEvent) -> Unit,
) {
    val colors = ButterfinTheme.colors
    val currentIsEnqueuing by rememberUpdatedState(sheet.isEnqueuing)
    val sheetState =
        rememberModalBottomSheetState(
            skipPartiallyExpanded = true,
            confirmValueChange = { target -> target != SheetValue.Hidden || !currentIsEnqueuing },
        )
    val prepare = sheet.prepare
    val singlePrepare = prepare as? DownloadPrepareResult.Single
    val batchPrepare = prepare as? DownloadPrepareResult.SeriesBatch
    val initialQuality =
        when (prepare) {
            is DownloadPrepareResult.Single -> prepare.recommendedQuality
            is DownloadPrepareResult.SeriesBatch -> prepare.recommendedQuality
            null -> DownloadQuality.BALANCED720P
        }

    var selectedQuality by remember(sheet.target, prepare) { mutableStateOf(initialQuality) }
    var selectedAudioIndex by remember(sheet.target, prepare) { mutableStateOf(singlePrepare?.defaultAudioStreamIndex) }
    var selectedBurnInSubIndex by remember(sheet.target, prepare) { mutableStateOf<UInt?>(null) }
    var showBurnInPicker by remember(sheet.target, prepare) { mutableStateOf(false) }

    val batchAll = batchPrepare?.episodes.orEmpty()
    val batchUnwatched = remember(batchPrepare) { batchAll.filter { !it.isPlayed } }
    val batchCandidates = if (batchUnwatched.isNotEmpty()) batchUnwatched else batchAll
    val maxBatch = batchPrepare?.maxBatchEpisodes?.toInt()?.coerceAtLeast(0) ?: 0
    val batchMaxSelectable = batchCandidates.size.coerceAtMost(maxBatch)
    val entireSeasonMaxSelectable = batchAll.size.coerceAtMost(maxBatch)
    var entireSeason by remember(sheet.target, prepare) {
        mutableStateOf(batchPrepare?.seasonId != null && batchUnwatched.isEmpty() && batchAll.isNotEmpty())
    }
    var episodeLimit by remember(sheet.target, prepare) {
        mutableIntStateOf(DEFAULT_BATCH_EPISODE_LIMIT.coerceAtMost(batchMaxSelectable.coerceAtLeast(1)))
    }
    val selectedBatchEpisodes =
        remember(batchPrepare, entireSeason, episodeLimit) {
            when {
                batchPrepare == null || entireSeasonMaxSelectable <= 0 -> emptyList()
                entireSeason -> batchAll.take(entireSeasonMaxSelectable)
                else -> batchCandidates.take(episodeLimit.coerceIn(1, batchMaxSelectable))
            }
        }
    val qualityOptions =
        remember(prepare, selectedBatchEpisodes) {
            when (prepare) {
                is DownloadPrepareResult.Single -> prepare.qualityOptions
                is DownloadPrepareResult.SeriesBatch -> aggregateBatchQualityOptions(selectedBatchEpisodes)
                null -> emptyList()
            }
        }
    val effectiveQuality =
        selectedQuality.takeIf { q -> qualityOptions.any { it.quality == q } }
            ?: initialQuality.takeIf { q -> qualityOptions.any { it.quality == q } }
            ?: qualityOptions.firstOrNull()?.quality
            ?: DownloadQuality.BALANCED720P

    val selectedOptionBorder = remember(colors.accent) { BorderStroke(1.dp, colors.accent.copy(alpha = 0.65f)) }
    val subtleOptionBorder = remember(colors.subtleBorder) { BorderStroke(1.dp, colors.subtleBorder.copy(alpha = 0.45f)) }

    ModalBottomSheet(
        onDismissRequest = { if (!sheet.isEnqueuing) dispatch(AppEvent.DismissDownloadSheet) },
        sheetState = sheetState,
        sheetGesturesEnabled = !sheet.isEnqueuing,
        properties = ModalBottomSheetProperties(shouldDismissOnBackPress = !sheet.isEnqueuing),
        containerColor = colors.railSurface,
        contentColor = Color.White,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .testTag(MOBILE_DOWNLOAD_SHEET_TEST_TAG)
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 20.dp, end = 20.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            val titleText =
                when (prepare) {
                    is DownloadPrepareResult.Single -> prepare.title
                    is DownloadPrepareResult.SeriesBatch -> prepare.title
                    null -> stringResource(R.string.action_download)
                }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                EllipsisText(titleText, MaterialTheme.typography.titleMedium, Color.White, maxLines = 2)
                if (batchPrepare != null) {
                    val count = selectedBatchEpisodes.size
                    val subtitle =
                        if (count > 0) {
                            pluralStringResource(R.plurals.download_batch_episode_count, count, count)
                        } else {
                            stringResource(R.string.download_batch_none_available)
                        }
                    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = colors.mutedText)
                }
            }

            if (sheet.isLoading && prepare == null) {
                Box(Modifier.fillMaxWidth().padding(vertical = 28.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = colors.accent)
                }
            } else if (sheet.error != null && prepare == null) {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(sheet.error, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                    OutlinedButton(onClick = { dispatch(AppEvent.OpenDownloadSheet(sheet.target)) }) {
                        Text(stringResource(R.string.action_retry))
                    }
                }
            } else if (prepare != null) {
                if (batchPrepare != null && batchMaxSelectable > 0) {
                    SeriesBatchStepperCard(
                        hasSeasonScope = batchPrepare.seasonId != null && batchCandidates.isNotEmpty(),
                        maxSelectable = batchMaxSelectable,
                        availableInSeason = if (entireSeason) entireSeasonMaxSelectable else batchMaxSelectable,
                        selectedCount = selectedBatchEpisodes.size,
                        entireSeason = entireSeason,
                        isEnqueuing = sheet.isEnqueuing,
                        border = subtleOptionBorder,
                        onChangeLimit = { episodeLimit = it },
                        onToggleEntireSeason = { entireSeason = !entireSeason },
                    )
                }

                if (qualityOptions.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(stringResource(R.string.player_quality), style = MaterialTheme.typography.labelLarge, color = colors.mutedText)
                        for (option in qualityOptions) {
                            val isSelected = option.quality == effectiveQuality
                            QualityOptionRow(
                                option = option,
                                isSelected = isSelected,
                                enabled = !sheet.isEnqueuing,
                                border = if (isSelected) selectedOptionBorder else subtleOptionBorder,
                                onClick = { selectedQuality = option.quality },
                            )
                        }
                    }
                }

                if (singlePrepare != null) {
                    val isTranscoded = effectiveQuality != DownloadQuality.ORIGINAL

                    if (isTranscoded && singlePrepare.audioTracks.size > 1) {
                        val rawAudioLabels = singlePrepare.audioTracks.map { audioTrackTitle(it) }
                        val audioLabels = remember(rawAudioLabels) { disambiguateLabels(rawAudioLabels) }
                        DownloadChipSection(title = stringResource(R.string.download_sheet_audio_section)) {
                            singlePrepare.audioTracks.forEachIndexed { idx, track ->
                                FilterChip(
                                    selected = selectedAudioIndex == track.index,
                                    enabled = !sheet.isEnqueuing,
                                    onClick = { selectedAudioIndex = track.index },
                                    label = { Text(audioLabels[idx], maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                )
                            }
                        }
                    }

                    val textSubCount = singlePrepare.textSubtitleCount.toInt()
                    if (textSubCount > 0) {
                        val subLabel = pluralStringResource(R.plurals.download_sheet_text_subtitles_included, textSubCount, textSubCount)
                        Text(subLabel, style = MaterialTheme.typography.bodySmall, color = colors.mutedText)
                    }

                    if (isTranscoded && singlePrepare.imageSubtitleTracks.isNotEmpty()) {
                        val rawBurnInLabels = singlePrepare.imageSubtitleTracks.map { subtitleTrackTitle(it) }
                        val burnInLabels = remember(rawBurnInLabels) { disambiguateLabels(rawBurnInLabels) }
                        val selectedBurnInPos =
                            selectedBurnInSubIndex?.let { idx ->
                                singlePrepare.imageSubtitleTracks.indexOfFirst { it.index == idx }.takeIf { it >= 0 }
                            }
                        val selectedBurnInLabel =
                            selectedBurnInPos?.let { burnInLabels[it] } ?: stringResource(R.string.download_sheet_burn_in_none)
                        BurnInSubtitleRow(
                            selectedLabel = selectedBurnInLabel,
                            hasSelection = selectedBurnInPos != null,
                            enabled = !sheet.isEnqueuing,
                            border = if (selectedBurnInPos != null) selectedOptionBorder else subtleOptionBorder,
                            onClick = { showBurnInPicker = true },
                        )
                        if (showBurnInPicker && !sheet.isEnqueuing) {
                            BurnInSubtitlePickerDialog(
                                tracks = singlePrepare.imageSubtitleTracks,
                                labels = burnInLabels,
                                selectedIndex = selectedBurnInSubIndex,
                                onSelect = {
                                    selectedBurnInSubIndex = it
                                    showBurnInPicker = false
                                },
                                onDismiss = { showBurnInPicker = false },
                            )
                        }
                    }
                }

                val selectedOption = qualityOptions.firstOrNull { it.quality == effectiveQuality }
                val estimatedBytes = selectedOption?.estimatedBytes?.toSafeLong()
                val usableFreeBytes = sheet.availableFreeBytes?.let { (it - sheet.minFreeBytes).coerceAtLeast(0L) }
                val exceedsSpace =
                    usableFreeBytes != null &&
                        (usableFreeBytes == 0L || (estimatedBytes != null && estimatedBytes > usableFreeBytes))

                if (usableFreeBytes != null) {
                    val spaceRes = if (exceedsSpace) R.string.download_sheet_insufficient_space else R.string.download_sheet_free_space
                    Text(
                        text = stringResource(spaceRes, formatBytesCompact(usableFreeBytes)),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (exceedsSpace) MaterialTheme.colorScheme.error else colors.mutedText,
                    )
                }

                if (sheet.error != null) {
                    Text(sheet.error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }

                val hasSelection =
                    when (prepare) {
                        is DownloadPrepareResult.Single -> true
                        is DownloadPrepareResult.SeriesBatch -> selectedBatchEpisodes.isNotEmpty()
                    }
                val canConfirm =
                    !sheet.isLoading && !sheet.isEnqueuing && sheet.preparedTarget == sheet.target && hasSelection && !exceedsSpace
                val confirmLabel =
                    when (prepare) {
                        is DownloadPrepareResult.Single -> stringResource(R.string.action_download)

                        is DownloadPrepareResult.SeriesBatch -> {
                            val count = selectedBatchEpisodes.size
                            if (count > 0) {
                                pluralStringResource(R.plurals.download_confirm_episodes, count, count)
                            } else {
                                stringResource(R.string.action_download)
                            }
                        }
                    }

                Button(
                    onClick = {
                        val request =
                            when (prepare) {
                                is DownloadPrepareResult.Single -> {
                                    val isOriginal = effectiveQuality == DownloadQuality.ORIGINAL
                                    EnqueueDownloadRequest.Single(
                                        itemId = prepare.itemId,
                                        mediaSourceId = prepare.selectedMediaSourceId,
                                        quality = effectiveQuality,
                                        audioStreamIndex = if (isOriginal) null else selectedAudioIndex,
                                        burnInSubtitleIndex = if (isOriginal) null else selectedBurnInSubIndex,
                                    )
                                }

                                is DownloadPrepareResult.SeriesBatch -> {
                                    EnqueueDownloadRequest.SeriesBatch(
                                        seriesId = prepare.seriesId,
                                        seasonId = prepare.seasonId,
                                        itemIds = selectedBatchEpisodes.map { it.itemId },
                                        quality = effectiveQuality,
                                    )
                                }
                            }
                        dispatch(AppEvent.ConfirmDownload(request))
                    },
                    enabled = canConfirm,
                    modifier = Modifier.fillMaxWidth().testTag(MOBILE_DOWNLOAD_CONFIRM_BUTTON_TEST_TAG),
                ) {
                    if (sheet.isEnqueuing) {
                        CircularProgressIndicator(Modifier.size(18.dp), color = colors.onAccent, strokeWidth = 2.dp)
                    } else {
                        Icon(ButterfinIcons.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(confirmLabel)
                }
            }
        }
    }
}

@Composable
private fun QualityOptionRow(
    option: DownloadQualityOption,
    isSelected: Boolean,
    enabled: Boolean,
    border: BorderStroke,
    onClick: () -> Unit,
) {
    val colors = ButterfinTheme.colors
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = DOWNLOAD_OPTION_ROW_SHAPE,
        color = if (isSelected) colors.accent.copy(alpha = 0.14f) else colors.background.copy(alpha = 0.45f),
        border = border,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    RadioButton(
                        selected = isSelected,
                        onClick = null,
                        colors = RadioButtonDefaults.colors(selectedColor = colors.accent, unselectedColor = colors.mutedText),
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        EllipsisText(
                            downloadQualityLabel(option.quality),
                            MaterialTheme.typography.bodyLarge,
                            if (isSelected) colors.accent else Color.White,
                        )
                        EllipsisText(downloadQualityDescription(option.quality), MaterialTheme.typography.bodySmall, colors.mutedText)
                    }
                }
                downloadSizeLabel(option)?.let { sizeText ->
                    Text(
                        text = sizeText,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (isSelected) colors.accent else Color.White.copy(alpha = 0.9f),
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
            }
            option.compatibilityWarning?.let { warning ->
                Text(
                    text = downloadCompatibilityWarningText(warning),
                    style = MaterialTheme.typography.bodySmall,
                    color = DOWNLOAD_WARNING_COLOR,
                    modifier = Modifier.padding(start = 32.dp).testTag(MOBILE_DOWNLOAD_WARNING_TEST_TAG),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DownloadChipSection(
    title: String,
    content: @Composable FlowRowScope.() -> Unit,
) {
    val colors = ButterfinTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.labelLarge, color = colors.mutedText)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
    }
}

private fun disambiguateLabels(rawLabels: List<String>): List<String> {
    val counts = HashMap<String, Int>(rawLabels.size)
    for (label in rawLabels) {
        counts[label] = (counts[label] ?: 0) + 1
    }
    val seen = HashMap<String, Int>(rawLabels.size)
    return rawLabels.map { label ->
        if ((counts[label] ?: 0) <= 1) {
            label
        } else {
            val ordinal = (seen[label] ?: 0) + 1
            seen[label] = ordinal
            "$label (#$ordinal)"
        }
    }
}

@Composable
private fun BurnInSubtitleRow(
    selectedLabel: String,
    hasSelection: Boolean,
    enabled: Boolean,
    border: BorderStroke,
    onClick: () -> Unit,
) {
    val colors = ButterfinTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(R.string.download_sheet_burn_in_section), style = MaterialTheme.typography.labelLarge, color = colors.mutedText)
        Surface(
            onClick = onClick,
            enabled = enabled,
            shape = DOWNLOAD_OPTION_ROW_SHAPE,
            color = if (hasSelection) colors.accent.copy(alpha = 0.14f) else colors.background.copy(alpha = 0.45f),
            border = border,
            modifier = Modifier.fillMaxWidth().testTag(MOBILE_DOWNLOAD_BURN_IN_ROW_TEST_TAG),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                EllipsisText(
                    text = selectedLabel,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (hasSelection) colors.accent else Color.White,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    imageVector = ButterfinIcons.ChevronRight,
                    contentDescription = null,
                    tint = colors.mutedText,
                    modifier = Modifier.padding(start = 8.dp).size(18.dp),
                )
            }
        }
        Text(stringResource(R.string.download_sheet_burn_in_note), style = MaterialTheme.typography.bodySmall, color = colors.mutedText)
    }
}

@Composable
private fun BurnInSubtitlePickerDialog(
    tracks: List<SubtitleTrack>,
    labels: List<String>,
    selectedIndex: UInt?,
    onSelect: (UInt?) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = ButterfinTheme.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.railSurface,
        titleContentColor = Color.White,
        textContentColor = colors.mutedText,
        title = { Text(stringResource(R.string.download_sheet_burn_in_section)) },
        text = {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                item(key = "none", contentType = "burn_in_option") {
                    BurnInPickerOptionRow(
                        label = stringResource(R.string.download_sheet_burn_in_none),
                        selected = selectedIndex == null,
                        onClick = { onSelect(null) },
                    )
                }
                itemsIndexed(
                    items = tracks,
                    key = { _, track -> track.index.toInt() },
                    contentType = { _, _ -> "burn_in_option" },
                ) { idx, track ->
                    BurnInPickerOptionRow(
                        label = labels[idx],
                        selected = selectedIndex == track.index,
                        onClick = { onSelect(track.index) },
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}

@Composable
private fun BurnInPickerOptionRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = ButterfinTheme.colors
    Surface(
        onClick = onClick,
        shape = DOWNLOAD_EPISODE_CARD_SHAPE,
        color = if (selected) colors.accent.copy(alpha = 0.14f) else Color.Transparent,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            RadioButton(
                selected = selected,
                onClick = null,
                colors = RadioButtonDefaults.colors(selectedColor = colors.accent, unselectedColor = colors.mutedText),
            )
            EllipsisText(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = if (selected) colors.accent else Color.White,
                maxLines = 2,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun SeriesBatchStepperCard(
    hasSeasonScope: Boolean,
    maxSelectable: Int,
    availableInSeason: Int,
    selectedCount: Int,
    entireSeason: Boolean,
    isEnqueuing: Boolean,
    border: BorderStroke,
    onChangeLimit: (Int) -> Unit,
    onToggleEntireSeason: () -> Unit,
) {
    val colors = ButterfinTheme.colors
    Surface(
        shape = DOWNLOAD_OPTION_ROW_SHAPE,
        color = colors.background.copy(alpha = 0.45f),
        border = border,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = stringResource(R.string.download_batch_stepper_label),
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White,
                    )
                    if (hasSeasonScope) {
                        val avail = pluralStringResource(R.plurals.download_batch_season_available, availableInSeason, availableInSeason)
                        Text(avail, style = MaterialTheme.typography.bodySmall, color = colors.mutedText)
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    IconButton(
                        onClick = { onChangeLimit((selectedCount - 1).coerceAtLeast(1)) },
                        enabled = !isEnqueuing && !entireSeason && selectedCount > 1,
                        modifier = Modifier.testTag(MOBILE_DOWNLOAD_STEPPER_DECREASE_TEST_TAG),
                    ) {
                        Icon(ButterfinIcons.Remove, stringResource(R.string.download_batch_decrease_count))
                    }
                    Text(
                        text = selectedCount.toString(),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (entireSeason) colors.accent else Color.White,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.widthIn(min = 28.dp),
                    )
                    IconButton(
                        onClick = { onChangeLimit((selectedCount + 1).coerceAtMost(maxSelectable)) },
                        enabled = !isEnqueuing && !entireSeason && selectedCount < maxSelectable,
                        modifier = Modifier.testTag(MOBILE_DOWNLOAD_STEPPER_INCREASE_TEST_TAG),
                    ) {
                        Icon(ButterfinIcons.Add, stringResource(R.string.download_batch_increase_count))
                    }
                }
            }
            if (hasSeasonScope) {
                FilterChip(
                    selected = entireSeason,
                    enabled = !isEnqueuing,
                    onClick = onToggleEntireSeason,
                    label = { Text(stringResource(R.string.download_batch_entire_season)) },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun MobileDownloadsScreen(
    dispatch: (AppEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val colors = ButterfinTheme.colors
    val activeDownloadingId by rememberDownloadsSlice { it.activeDownloadingItem?.downloadId }
    val upNextItems by rememberDownloadsSlice { it.upNextItems }
    val completedStandalone by rememberDownloadsSlice { it.completedStandalone }
    val completedSeriesGroups by rememberDownloadsSlice { it.completedSeriesGroups }
    val hasRunningOrQueued by rememberDownloadsSlice { it.hasRunningOrQueued }
    val hasPausedOrFailed by rememberDownloadsSlice { it.hasPausedOrFailed }
    val completedCount by rememberDownloadsSlice { it.completedCount }
    val completedBytes by rememberDownloadsSlice { it.completedBytes }
    val totalItemCount by rememberDownloadsSlice { it.items.size }
    var availableFreeBytes by remember { mutableStateOf<Long?>(null) }
    var showDeleteAllDialog by remember { mutableStateOf(false) }
    val expandedSeries = remember { mutableStateMapOf<String, Boolean>() }

    LaunchedEffect(completedCount, totalItemCount, hasRunningOrQueued, hasPausedOrFailed) {
        availableFreeBytes = ButterfinRuntime.from(context).availableDownloadStorageBytes()
    }

    val hasQueueSections = activeDownloadingId != null || upNextItems.isNotEmpty()
    val moveQueueItem: (Int, Int) -> Unit = { from, to ->
        if (from in upNextItems.indices && to in upNextItems.indices && from != to) {
            val reordered = upNextItems.toMutableList().apply { Collections.swap(this, from, to) }
            val ids =
                buildList(reordered.size + 1) {
                    activeDownloadingId?.let(::add)
                    reordered.forEach { add(it.downloadId) }
                }
            dispatch(AppEvent.ReorderDownloadQueue(ids))
        }
    }
    val cardBorder = remember(colors.subtleBorder) { BorderStroke(1.dp, colors.subtleBorder.copy(alpha = 0.55f)) }
    val episodeCardBorder = remember(colors.subtleBorder) { BorderStroke(1.dp, colors.subtleBorder.copy(alpha = 0.35f)) }
    val activeBorder = remember(colors.accent) { BorderStroke(1.dp, colors.accent.copy(alpha = 0.45f)) }
    val sep = stringResource(R.string.metadata_separator)

    Scaffold(
        modifier = modifier.testTag(MOBILE_DOWNLOADS_SCREEN_TEST_TAG),
        containerColor = colors.background,
        contentWindowInsets = mobileScaffoldWindowInsets(),
        topBar = {
            TopAppBar(
                windowInsets = mobileTopAppBarWindowInsets(),
                colors =
                    TopAppBarDefaults.topAppBarColors(
                        containerColor = colors.background,
                        titleContentColor = Color.White,
                        navigationIconContentColor = Color.White,
                        actionIconContentColor = Color.White,
                    ),
                navigationIcon = { MobileBackButton(onClick = { dispatch(AppEvent.NavigateBack) }) },
                title = { Text(stringResource(R.string.settings_category_downloads), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                actions = {
                    if (totalItemCount > 0) {
                        IconButton(onClick = { showDeleteAllDialog = true }) {
                            Icon(ButterfinIcons.Delete, stringResource(R.string.downloads_action_delete_all), tint = colors.mutedText)
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding).testTag(MOBILE_DOWNLOADS_LIST_TEST_TAG),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val currentActiveId = activeDownloadingId
            if (currentActiveId != null) {
                item(key = "downloading-now-header", contentType = "section-header") {
                    Text(
                        text = stringResource(R.string.downloads_section_downloading_now),
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.mutedText,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }
                item(key = "downloading-now-$currentActiveId", contentType = "active-download") {
                    ActiveDownloadingCard(currentActiveId, activeBorder, dispatch)
                }
            }

            if (upNextItems.isNotEmpty()) {
                item(key = "up-next-header", contentType = "up-next-header") {
                    val topPad = if (activeDownloadingId != null) 12.dp else 0.dp
                    FlowRow(
                        modifier = Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = topPad),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.downloads_section_up_next),
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.mutedText,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(end = 8.dp),
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (hasRunningOrQueued) {
                                TextButton(onClick = { dispatch(AppEvent.SetDownloadPaused(paused = true)) }) {
                                    Text(stringResource(R.string.downloads_action_pause_all), maxLines = 1, softWrap = false)
                                }
                            }
                            if (hasPausedOrFailed) {
                                TextButton(onClick = { dispatch(AppEvent.SetDownloadPaused(paused = false)) }) {
                                    Text(stringResource(R.string.downloads_action_resume_all), maxLines = 1, softWrap = false)
                                }
                            }
                        }
                    }
                }
                val canReorder = upNextItems.size > 1
                itemsIndexed(
                    items = upNextItems,
                    key = { _, item -> "queue-${item.downloadId}" },
                    contentType = { _, _ -> "queue-row" },
                ) { index, item ->
                    val moveUp = if (canReorder && index > 0) ({ moveQueueItem(index, index - 1) }) else null
                    val moveDown = if (canReorder && index < upNextItems.lastIndex) ({ moveQueueItem(index, index + 1) }) else null
                    DownloadQueueCard(item, null, false, cardBorder, dispatch, moveUp, moveDown)
                }
            }

            item(key = "downloaded-header", contentType = "downloaded-header") {
                val topPad = if (hasQueueSections) 12.dp else 0.dp
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = topPad),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Bottom,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = stringResource(R.string.downloads_section_downloaded),
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.mutedText,
                        )
                        val summaryText = stringResource(R.string.downloads_downloaded_summary, formatBytesCompact(completedBytes))
                        Text(summaryText, style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.9f))
                    }
                    availableFreeBytes?.let { freeBytes ->
                        val freeText = stringResource(R.string.downloads_storage_free, formatBytesCompact(freeBytes))
                        Text(freeText, style = MaterialTheme.typography.bodySmall, color = colors.mutedText)
                    }
                }
            }

            if (completedStandalone.isEmpty() && completedSeriesGroups.isEmpty()) {
                item(key = "downloaded-empty", contentType = "downloaded-empty") {
                    Surface(
                        shape = DOWNLOAD_CARD_SHAPE,
                        color = colors.railSurface.copy(alpha = 0.72f),
                        border = cardBorder,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = stringResource(R.string.downloads_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.mutedText,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 18.dp),
                        )
                    }
                }
            } else {
                items(
                    items = completedStandalone,
                    key = { "standalone-${it.downloadId}" },
                    contentType = { "downloaded-item" },
                ) { item ->
                    val episodeMeta = if (item.mediaKind == MediaKind.EPISODE) itemSubtitleText(item.subtitle) else null
                    val secondaryLine =
                        listOfNotNull(
                            episodeMeta,
                            downloadQualityLabel(item.quality),
                            formatBytesCompact(item.bytesDownloaded.toSafeLong()),
                        ).joinToString(sep)
                    DownloadMediaRow(
                        posterPath = item.posterPath,
                        mediaKind = item.mediaKind,
                        title = item.title,
                        secondaryLine = secondaryLine,
                        border = cardBorder,
                        deleteTagId = item.downloadId,
                        onClick = { dispatch(AppEvent.OpenDetail(item.itemId, item.title)) },
                        onDelete = { dispatch(AppEvent.DeleteDownloads(DownloadDeleteScope.Item(item.downloadId))) },
                    )
                }

                for (group in completedSeriesGroups) {
                    val isExpanded = expandedSeries[group.seriesId] == true
                    item(key = "series-${group.seriesId}", contentType = "downloaded-series") {
                        val epCount = group.episodes.size
                        val countLabel = pluralStringResource(R.plurals.download_batch_episode_count, epCount, epCount)
                        DownloadMediaRow(
                            posterPath = group.posterPath,
                            mediaKind = MediaKind.SERIES,
                            title = group.title,
                            secondaryLine = "$countLabel$sep${formatBytesCompact(group.totalBytes)}",
                            border = cardBorder,
                            deleteTagId = group.seriesId,
                            isExpanded = isExpanded,
                            onClick = { expandedSeries[group.seriesId] = !isExpanded },
                            onDelete = {
                                dispatch(AppEvent.DeleteDownloads(DownloadDeleteScope.Series(group.seriesId, completedOnly = true)))
                            },
                        )
                    }

                    if (isExpanded) {
                        items(
                            items = group.episodes,
                            key = { "series-ep-${it.downloadId}" },
                            contentType = { "downloaded-episode" },
                        ) { episode ->
                            val label = itemSubtitleText(episode.subtitle) ?: episode.title
                            val episodeSize = formatBytesCompact(episode.bytesDownloaded.toSafeLong())
                            DownloadMediaRow(
                                posterPath = null,
                                mediaKind = MediaKind.EPISODE,
                                title = label,
                                secondaryLine = "${downloadQualityLabel(episode.quality)}$sep$episodeSize",
                                border = episodeCardBorder,
                                deleteTagId = episode.downloadId,
                                compact = true,
                                modifier = Modifier.padding(start = 16.dp),
                                onClick = { dispatch(AppEvent.OpenDetail(episode.itemId, episode.title)) },
                                onDelete = { dispatch(AppEvent.DeleteDownloads(DownloadDeleteScope.Item(episode.downloadId))) },
                            )
                        }
                    }
                }
            }
        }
    }

    if (showDeleteAllDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteAllDialog = false },
            containerColor = colors.railSurface,
            titleContentColor = Color.White,
            textContentColor = colors.mutedText,
            title = { Text(stringResource(R.string.downloads_delete_all_confirm_title)) },
            text = { Text(stringResource(R.string.downloads_delete_all_confirm_message)) },
            dismissButton = {
                TextButton(onClick = { showDeleteAllDialog = false }) { Text(stringResource(R.string.action_cancel)) }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteAllDialog = false
                        dispatch(AppEvent.DeleteDownloads(DownloadDeleteScope.All))
                    },
                ) {
                    Text(stringResource(R.string.action_remove), color = MaterialTheme.colorScheme.error)
                }
            },
        )
    }
}

@Composable
private fun ActiveDownloadingCard(
    downloadId: String,
    border: BorderStroke,
    dispatch: (AppEvent) -> Unit,
) {
    val activeItem by rememberDownloadsSlice(downloadId) { state ->
        state.activeDownloadingItem?.takeIf { it.downloadId == downloadId }
    }
    val item = activeItem ?: return
    val metrics by rememberDownloadsSlice(downloadId) { it.activeMetricsByDownloadId[downloadId] }
    DownloadQueueCard(item, metrics, isActiveNow = true, border = border, dispatch = dispatch)
}

@Composable
private fun DownloadMediaRow(
    posterPath: String?,
    mediaKind: MediaKind,
    title: String,
    secondaryLine: String,
    border: BorderStroke,
    deleteTagId: String,
    onClick: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    isExpanded: Boolean? = null,
) {
    val colors = ButterfinTheme.colors
    Surface(
        onClick = onClick,
        shape = if (compact) DOWNLOAD_EPISODE_CARD_SHAPE else DOWNLOAD_CARD_SHAPE,
        color = colors.railSurface.copy(alpha = if (compact) 0.5f else 0.72f),
        contentColor = Color.White,
        border = border,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = if (compact) 52.dp else 64.dp)
                    .padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!compact) {
                MediaArtwork(
                    url = posterPath,
                    contentDescription = title,
                    mediaKind = mediaKind,
                    compactPlaceholder = true,
                    modifier = Modifier.size(width = 44.dp, height = 66.dp).clip(DOWNLOAD_POSTER_SHAPE),
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val titleStyle = if (compact) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge
                EllipsisText(title, titleStyle, Color.White)
                EllipsisText(secondaryLine, MaterialTheme.typography.bodySmall, colors.mutedText)
            }
            if (isExpanded != null) {
                val expandRes = if (isExpanded) R.string.downloads_action_collapse else R.string.downloads_action_expand
                val chevron = if (isExpanded) ButterfinIcons.ChevronUp else ButterfinIcons.ChevronDown
                Icon(chevron, stringResource(expandRes), Modifier.size(20.dp), colors.mutedText)
            }
            IconButton(onClick = onDelete, modifier = Modifier.testTag("$MOBILE_DOWNLOAD_DELETE_TAG_PREFIX$deleteTagId")) {
                Icon(ButterfinIcons.Delete, stringResource(R.string.downloads_action_delete_item, title), tint = colors.mutedText)
            }
        }
    }
}

@Composable
private fun DownloadQueueCard(
    item: DownloadItem,
    metrics: DownloadTransferMetrics?,
    isActiveNow: Boolean,
    border: BorderStroke,
    dispatch: (AppEvent) -> Unit,
    onMoveUp: (() -> Unit)? = null,
    onMoveDown: (() -> Unit)? = null,
) {
    val colors = ButterfinTheme.colors
    val metaSubtitle = itemSubtitleText(item.subtitle)
    val statusLine = formatDownloadTransferStatusLine(item, metrics)
    val statusColor =
        when {
            isActiveNow -> colors.accent
            item.status == DownloadStatus.FAILED -> MaterialTheme.colorScheme.error
            else -> colors.mutedText
        }

    Surface(
        shape = DOWNLOAD_CARD_SHAPE,
        color = colors.railSurface.copy(alpha = if (isActiveNow) 0.85f else 0.72f),
        border = border,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 12.dp, top = if (isActiveNow) 12.dp else 10.dp, bottom = 6.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (isActiveNow) 12.dp else 10.dp),
            ) {
                MediaArtwork(
                    url = item.posterPath,
                    contentDescription = item.title,
                    mediaKind = item.mediaKind,
                    compactPlaceholder = true,
                    modifier =
                        Modifier
                            .size(width = if (isActiveNow) 46.dp else 40.dp, height = if (isActiveNow) 68.dp else 60.dp)
                            .clip(DOWNLOAD_POSTER_SHAPE),
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    val titleStyle = if (isActiveNow) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodyMedium
                    EllipsisText(item.title, titleStyle, Color.White, fontWeight = FontWeight.Medium)
                    if (!metaSubtitle.isNullOrBlank()) {
                        EllipsisText(metaSubtitle, MaterialTheme.typography.bodySmall, colors.mutedText)
                    }
                    EllipsisText(statusLine, MaterialTheme.typography.bodySmall, statusColor, maxLines = 2)
                }
            }

            if (isActiveNow || (item.status == DownloadStatus.PAUSED && item.progressFraction > 0f)) {
                DownloadProgressBar(progressFraction = item.progressFraction, isPaused = !isActiveNow)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (onMoveUp != null || onMoveDown != null) {
                    IconButton(
                        onClick = onMoveUp ?: {},
                        enabled = onMoveUp != null,
                        modifier = Modifier.size(36.dp).testTag("$MOBILE_DOWNLOAD_MOVE_UP_TAG_PREFIX${item.downloadId}"),
                    ) {
                        Icon(ButterfinIcons.ChevronUp, stringResource(R.string.downloads_action_move_up), Modifier.size(18.dp))
                    }
                    IconButton(
                        onClick = onMoveDown ?: {},
                        enabled = onMoveDown != null,
                        modifier = Modifier.size(36.dp).testTag("$MOBILE_DOWNLOAD_MOVE_DOWN_TAG_PREFIX${item.downloadId}"),
                    ) {
                        Icon(ButterfinIcons.ChevronDown, stringResource(R.string.downloads_action_move_down), Modifier.size(18.dp))
                    }
                }
                DownloadTransferControls(item = item, dispatch = dispatch, compact = true)
            }
        }
    }
}

@Composable
internal fun mobileDownloadsSettingsSummary(settings: AppSettings): String {
    val summary by rememberDownloadsSlice { state ->
        DownloadsSettingsSummarySlice(state.activeDownloadCount, state.completedCount, state.completedBytes)
    }
    return when {
        summary.activeDownloadCount > 0 -> {
            pluralStringResource(R.plurals.settings_summary_downloads_active, summary.activeDownloadCount, summary.activeDownloadCount)
        }

        summary.completedCount > 0 -> {
            pluralStringResource(
                R.plurals.settings_summary_downloads_stored,
                summary.completedCount,
                summary.completedCount,
                formatBytesCompact(summary.completedBytes),
            )
        }

        else -> downloadQualityLabel(settings.downloadQuality)
    }
}

@Composable
internal fun MobileDownloadsSettingsContent(
    settings: AppSettings,
    dispatch: (AppEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    var showQualitySheet by remember { mutableStateOf(false) }

    Column(
        modifier = modifier.fillMaxWidth().testTag(MOBILE_DOWNLOADS_SETTINGS_TEST_TAG),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        MobileSettingsGroupCard(title = stringResource(R.string.downloads_section_preferences)) {
            MobileSettingsSelectRow(
                title = stringResource(R.string.downloads_pref_default_quality),
                value = downloadQualityLabel(settings.downloadQuality),
                onClick = { showQualitySheet = true },
            )
            MobileSettingsRowDivider()
            MobileSettingsToggleRow(
                title = stringResource(R.string.downloads_pref_wifi_only),
                subtitle = stringResource(R.string.downloads_pref_wifi_only_desc),
                checked = settings.downloadWifiOnly,
                onCheckedChange = { dispatch(AppEvent.SetDownloadWifiOnly(it)) },
            )
            MobileSettingsRowDivider()
            MobileSettingsToggleRow(
                title = stringResource(R.string.downloads_pref_delete_after_watching),
                subtitle = stringResource(R.string.downloads_pref_delete_after_watching_desc),
                checked = settings.deleteDownloadAfterWatching,
                onCheckedChange = { dispatch(AppEvent.SetDeleteDownloadAfterWatching(it)) },
            )
        }

        MobileSettingsGroupCard(title = stringResource(R.string.settings_category_downloads)) {
            MobileSettingsSelectRow(
                title = stringResource(R.string.downloads_action_manage),
                value = mobileDownloadsSettingsSummary(settings),
                onClick = { dispatch(AppEvent.OpenDownloads) },
            )
        }
    }

    if (showQualitySheet) {
        MobileOptionPickerSheet(
            title = stringResource(R.string.downloads_pref_default_quality),
            options = DownloadQuality.entries,
            selectedOption = settings.downloadQuality,
            key = { it.name },
            label = { downloadQualityLabel(it) },
            description = { downloadQualityDescription(it) },
            onSelect = { quality ->
                showQualitySheet = false
                dispatch(AppEvent.SetDownloadQuality(quality))
            },
            onDismiss = { showQualitySheet = false },
        )
    }
}
