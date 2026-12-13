package dev.butterfin.app.ui.shared

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceBorder
import androidx.tv.material3.ClickableSurfaceColors
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ClickableSurfaceGlow
import androidx.tv.material3.ClickableSurfaceScale
import androidx.tv.material3.ClickableSurfaceShape
import androidx.tv.material3.SelectableSurfaceBorder
import androidx.tv.material3.SelectableSurfaceColors
import androidx.tv.material3.SelectableSurfaceDefaults
import androidx.tv.material3.SelectableSurfaceGlow
import androidx.tv.material3.SelectableSurfaceScale
import androidx.tv.material3.SelectableSurfaceShape
import androidx.tv.material3.Surface
import dev.butterfin.app.R
import dev.butterfin.app.state.AppEvent
import dev.butterfin.app.state.LanguageSettingsState
import dev.butterfin.app.state.RemoteSubtitleSearchState
import dev.butterfin.app.state.canDismissRemoteSubtitleSearch
import uniffi.butterfin_core.LanguageOption
import uniffi.butterfin_core.RemoteSubtitleResult
import java.text.NumberFormat
import java.util.Locale
import androidx.compose.material3.Icon as M3Icon
import androidx.compose.material3.Surface as M3Surface
import androidx.tv.material3.Icon as TvIcon
import androidx.tv.material3.Text as TvText

private val TV_SHEET_SHAPE = RoundedCornerShape(16.dp)
private val MOBILE_SHEET_CORNER_RADIUS = 20.dp
private val MOBILE_SHEET_SHAPE =
    RoundedCornerShape(
        topStart = MOBILE_SHEET_CORNER_RADIUS,
        topEnd = MOBILE_SHEET_CORNER_RADIUS,
    )
private val ROW_SHAPE = RoundedCornerShape(10.dp)
private val PILL_SHAPE = RoundedCornerShape(999.dp)
private val BADGE_SHAPE = RoundedCornerShape(6.dp)
private val STATUS_BANNER_SHAPE = RoundedCornerShape(10.dp)
private val PILL_FOCUSED_BORDER = Border(BorderStroke(2.dp, Color.White), shape = PILL_SHAPE)

internal const val REMOTE_SUBTITLES_OVERLAY_TEST_TAG = "remote-subtitles-overlay"
internal const val REMOTE_SUBTITLES_LANGUAGE_BUTTON_TEST_TAG = "remote-subtitles-language-button"
internal const val REMOTE_SUBTITLES_LANGUAGE_PICKER_TEST_TAG = "remote-subtitles-language-picker"
internal const val REMOTE_SUBTITLES_RESULT_TAG_PREFIX = "remote-subtitle-result-"
internal const val REMOTE_SUBTITLES_RETRY_BUTTON_TEST_TAG = "remote-subtitles-retry-button"
internal const val DETAIL_SUBTITLES_BUTTON_TEST_TAG = "detail-subtitles-button"

private class OverlayFocusHolder {
    var hasFocus: Boolean = false
}

@Immutable
private data class TvClickableRowStyle(
    val shape: ClickableSurfaceShape,
    val colors: ClickableSurfaceColors,
    val scale: ClickableSurfaceScale,
    val border: ClickableSurfaceBorder,
    val glow: ClickableSurfaceGlow,
)

@Immutable
private data class TvSelectableRowStyle(
    val shape: SelectableSurfaceShape,
    val colors: SelectableSurfaceColors,
    val scale: SelectableSurfaceScale,
    val border: SelectableSurfaceBorder,
    val glow: SelectableSurfaceGlow,
)

@Composable
private fun rememberTvClickableRowStyle(colors: ButterfinColors): TvClickableRowStyle {
    val focusedBorder =
        remember(colors.accent) {
            Border(BorderStroke(2.dp, colors.accent), shape = ROW_SHAPE)
        }
    val shape = ClickableSurfaceDefaults.shape(shape = ROW_SHAPE)
    val surfaceColors =
        ClickableSurfaceDefaults.colors(
            containerColor = Color.White.copy(alpha = 0.05f),
            contentColor = Color.White,
            focusedContainerColor = colors.cardPlaceholder,
            focusedContentColor = Color.White,
        )
    val scale = ClickableSurfaceDefaults.scale(focusedScale = 1.0f)
    val border = ClickableSurfaceDefaults.border(focusedBorder = focusedBorder)
    val glow = ClickableSurfaceDefaults.glow()
    return remember(shape, surfaceColors, scale, border, glow) {
        TvClickableRowStyle(
            shape = shape,
            colors = surfaceColors,
            scale = scale,
            border = border,
            glow = glow,
        )
    }
}

@Composable
private fun rememberTvSelectableRowStyle(colors: ButterfinColors): TvSelectableRowStyle {
    val focusedBorder =
        remember(colors.accent) {
            Border(BorderStroke(2.dp, colors.accent), shape = ROW_SHAPE)
        }
    val shape = SelectableSurfaceDefaults.shape(shape = ROW_SHAPE)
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
        TvSelectableRowStyle(
            shape = shape,
            colors = surfaceColors,
            scale = scale,
            border = border,
            glow = glow,
        )
    }
}

@Composable
internal fun DetailRemoteSubtitlesOverlay(
    state: RemoteSubtitleSearchState,
    languageSettings: LanguageSettingsState,
    isTv: Boolean,
    dispatch: (AppEvent) -> Unit,
    onBeforeDismiss: (() -> Unit)? = null,
) {
    RemoteSubtitlesOverlay(
        state = state,
        languageSettings = languageSettings,
        isTv = isTv,
        onSelectLanguage = { dispatch(AppEvent.SearchRemoteSubtitles(it)) },
        onRetrySearch = { dispatch(AppEvent.SearchRemoteSubtitles(state.languageCode)) },
        onDownload = { result -> dispatch(AppEvent.DownloadRemoteSubtitle(result.id)) },
        onDismiss = {
            onBeforeDismiss?.invoke()
            dispatch(AppEvent.DismissRemoteSubtitleSearch)
        },
    )
}

@Composable
internal fun RemoteSubtitlesOverlay(
    state: RemoteSubtitleSearchState,
    languageSettings: LanguageSettingsState,
    isTv: Boolean,
    onSelectLanguage: (String) -> Unit,
    onRetrySearch: () -> Unit,
    onDownload: (RemoteSubtitleResult) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = ButterfinTheme.colors
    val canDismiss = canDismissRemoteSubtitleSearch(state)
    val isDownloading = state.downloadingSubtitleId != null
    var showLanguagePicker by remember(state.itemId) { mutableStateOf(false) }
    var wasLanguagePickerOpen by remember(state.itemId) { mutableStateOf(false) }
    var wasDownloading by remember(state.itemId) { mutableStateOf(false) }
    val overlayFocusHolder = remember(state.itemId) { OverlayFocusHolder() }

    LaunchedEffect(state.downloadingSubtitleId) {
        if (state.downloadingSubtitleId != null && showLanguagePicker) {
            showLanguagePicker = false
        }
    }

    BackHandler {
        when {
            showLanguagePicker -> {
                showLanguagePicker = false
            }

            canDismiss -> {
                onDismiss()
            }
        }
    }

    val languageButtonFocus = remember(state.itemId) { FocusRequester() }
    val firstResultFocus = remember(state.itemId) { FocusRequester() }
    val downloadingRowFocus = remember(state.itemId) { FocusRequester() }
    val retryButtonFocus = remember(state.itemId) { FocusRequester() }
    val showResultsList = !state.isSearching && !state.isPermissionDenied && state.results.isNotEmpty()
    val hasRetry = !state.isSearching && !state.isPermissionDenied && state.error != null && state.results.isEmpty()

    LaunchedEffect(
        isTv,
        showLanguagePicker,
        state.languageCode,
        state.isSearching,
        state.results.firstOrNull()?.id,
        state.downloadingSubtitleId,
        showResultsList,
        hasRetry,
        state.isPermissionDenied,
    ) {
        if (!isTv) return@LaunchedEffect
        if (showLanguagePicker) {
            wasLanguagePickerOpen = true
            return@LaunchedEffect
        }
        if (state.downloadingSubtitleId != null) {
            wasDownloading = true
            val requested = downloadingRowFocus.requestFocusSafely()
            withFrameNanos {}
            if (!requested || !overlayFocusHolder.hasFocus) {
                if (!downloadingRowFocus.requestFocusSafely()) {
                    firstResultFocus.requestFocusSafely()
                }
            }
            return@LaunchedEffect
        }
        if (wasDownloading) {
            wasDownloading = false
            val target =
                when {
                    hasRetry -> retryButtonFocus
                    state.isPermissionDenied -> languageButtonFocus
                    showResultsList && overlayFocusHolder.hasFocus -> null
                    showResultsList -> firstResultFocus
                    else -> languageButtonFocus
                }
            if (target != null) {
                val requested = target.requestFocusSafely()
                withFrameNanos {}
                if (!requested || !overlayFocusHolder.hasFocus) {
                    target.requestFocusSafely()
                }
            }
            return@LaunchedEffect
        }
        val target =
            when {
                wasLanguagePickerOpen -> {
                    wasLanguagePickerOpen = false
                    languageButtonFocus
                }

                showResultsList -> {
                    firstResultFocus
                }

                hasRetry -> {
                    retryButtonFocus
                }

                else -> {
                    languageButtonFocus
                }
            }
        val requested = target.requestFocusSafely()
        withFrameNanos {}
        if (!requested || !overlayFocusHolder.hasFocus) {
            target.requestFocusSafely()
        }
    }

    val languageDisplayName =
        remember(state.languageCode, languageSettings.availableLanguages) {
            resolveLanguageDisplayName(
                code = state.languageCode,
                availableLanguages = languageSettings.availableLanguages,
                defaultLabel = state.languageCode.uppercase(Locale.ROOT),
            )
        }

    val panelContent: @Composable () -> Unit = {
        if (showLanguagePicker) {
            RemoteSubtitleLanguagePickerContent(
                selectedCode = state.languageCode,
                languages = languageSettings.availableLanguages,
                isLoading = languageSettings.isLoading,
                isTv = isTv,
                onSelect = { code ->
                    showLanguagePicker = false
                    onSelectLanguage(code)
                },
                onBack = { showLanguagePicker = false },
            )
        } else {
            RemoteSubtitleSearchContent(
                state = state,
                languageDisplayName = languageDisplayName,
                canDismiss = canDismiss,
                isDownloading = isDownloading,
                isTv = isTv,
                languageButtonFocus = languageButtonFocus,
                firstResultFocus = firstResultFocus,
                downloadingRowFocus = downloadingRowFocus,
                retryButtonFocus = retryButtonFocus,
                onOpenLanguagePicker = {
                    if (canDismiss) {
                        showLanguagePicker = true
                    }
                },
                onRetrySearch = onRetrySearch,
                onDownload = onDownload,
                onDismiss = onDismiss,
            )
        }
    }

    if (isTv) {
        Box(
            modifier =
                modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.60f))
                    .padding(horizontal = 48.dp, vertical = 24.dp),
        ) {
            Column(
                modifier =
                    Modifier
                        .align(Alignment.CenterEnd)
                        .width(520.dp)
                        .heightIn(max = 520.dp)
                        .testTag(REMOTE_SUBTITLES_OVERLAY_TEST_TAG)
                        .clip(TV_SHEET_SHAPE)
                        .background(colors.railSurface.copy(alpha = 0.97f))
                        .border(1.dp, colors.subtleBorder.copy(alpha = 0.72f), TV_SHEET_SHAPE)
                        .onFocusChanged { overlayFocusHolder.hasFocus = it.hasFocus }
                        .focusGroup()
                        .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                panelContent()
            }
        }
    } else {
        Box(
            modifier = modifier.fillMaxSize(),
        ) {
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.56f))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { if (canDismiss) onDismiss() },
                        ),
            )
            Column(
                modifier =
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .imePadding()
                        .heightIn(max = 560.dp)
                        .testTag(REMOTE_SUBTITLES_OVERLAY_TEST_TAG)
                        .clip(MOBILE_SHEET_SHAPE)
                        .background(colors.railSurface)
                        .topRoundedSheetBorder(
                            color = colors.subtleBorder.copy(alpha = 0.65f),
                            cornerRadius = MOBILE_SHEET_CORNER_RADIUS,
                        ).pointerInput(Unit) {
                            detectTapGestures {}
                        }.windowInsetsPadding(
                            WindowInsets.displayCutout.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal),
                        ).navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                panelContent()
            }
        }
    }
}

@Composable
private fun RemoteSubtitleSearchContent(
    state: RemoteSubtitleSearchState,
    languageDisplayName: String,
    canDismiss: Boolean,
    isDownloading: Boolean,
    isTv: Boolean,
    languageButtonFocus: FocusRequester,
    firstResultFocus: FocusRequester,
    downloadingRowFocus: FocusRequester,
    retryButtonFocus: FocusRequester,
    onOpenLanguagePicker: () -> Unit,
    onRetrySearch: () -> Unit,
    onDownload: (RemoteSubtitleResult) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = ButterfinTheme.colors
    val showResultsList = !state.isSearching && !state.isPermissionDenied && state.results.isNotEmpty()
    val hasRetry = !state.isSearching && !state.isPermissionDenied && state.error != null && state.results.isEmpty()

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = stringResource(R.string.remote_subtitles_title),
                style = MaterialTheme.typography.titleMedium,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (state.itemTitle.isNotBlank()) {
                Text(
                    text = state.itemTitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.mutedText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LanguageSwitcherPill(
                label = languageDisplayName,
                enabled = canDismiss,
                isTv = isTv,
                onClick = onOpenLanguagePicker,
                modifier =
                    Modifier
                        .testTag(REMOTE_SUBTITLES_LANGUAGE_BUTTON_TEST_TAG)
                        .then(
                            if (isTv) {
                                Modifier
                                    .focusRequester(languageButtonFocus)
                                    .focusProperties {
                                        up = FocusRequester.Cancel
                                        left = FocusRequester.Cancel
                                        right = FocusRequester.Cancel
                                        down =
                                            when {
                                                isDownloading -> FocusRequester.Cancel
                                                showResultsList -> firstResultFocus
                                                hasRetry -> retryButtonFocus
                                                else -> FocusRequester.Cancel
                                            }
                                    }
                            } else {
                                Modifier
                            },
                        ),
            )
            if (!isTv) {
                IconButton(
                    onClick = onDismiss,
                    enabled = canDismiss,
                    modifier = Modifier.size(38.dp),
                ) {
                    M3Icon(
                        imageVector = ButterfinIcons.Close,
                        contentDescription = stringResource(R.string.action_close),
                        tint = if (canDismiss) colors.mutedText else colors.mutedText.copy(alpha = 0.4f),
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }

    val statusMessage = state.statusMessage
    if (!statusMessage.isNullOrBlank()) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(STATUS_BANNER_SHAPE)
                    .background(colors.accent.copy(alpha = 0.16f))
                    .border(1.dp, colors.accent.copy(alpha = 0.45f), STATUS_BANNER_SHAPE)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            M3Icon(
                imageVector = ButterfinIcons.Check,
                contentDescription = null,
                tint = colors.accent,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = statusMessage,
                style = MaterialTheme.typography.bodySmall,
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }

    val inlineDownloadError = state.error?.takeIf { showResultsList }
    if (!inlineDownloadError.isNullOrBlank()) {
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(STATUS_BANNER_SHAPE)
                    .background(MaterialTheme.colorScheme.error.copy(alpha = 0.16f))
                    .border(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.48f), STATUS_BANNER_SHAPE)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            Text(
                text = inlineDownloadError,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }

    when {
        state.isSearching -> {
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CircularProgressIndicator(
                    color = colors.accent,
                    modifier = Modifier.size(28.dp),
                    strokeWidth = 2.5.dp,
                )
                Text(
                    text = stringResource(R.string.remote_subtitles_searching),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.mutedText,
                )
            }
        }

        state.isPermissionDenied -> {
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp, horizontal = 4.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = stringResource(R.string.remote_subtitles_permission_denied_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.error,
                )
                Text(
                    text = stringResource(R.string.remote_subtitles_permission_denied_message),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.mutedText,
                )
            }
        }

        hasRetry -> {
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp, horizontal = 4.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = state.error.orEmpty(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
                RetryPillButton(
                    label = stringResource(R.string.action_retry),
                    isTv = isTv,
                    onClick = onRetrySearch,
                    modifier =
                        Modifier
                            .testTag(REMOTE_SUBTITLES_RETRY_BUTTON_TEST_TAG)
                            .then(
                                if (isTv) {
                                    Modifier
                                        .focusRequester(retryButtonFocus)
                                        .focusProperties {
                                            up = languageButtonFocus
                                            down = FocusRequester.Cancel
                                            left = FocusRequester.Cancel
                                            right = FocusRequester.Cancel
                                        }
                                } else {
                                    Modifier
                                },
                            ),
                )
            }
        }

        state.hasSearched && state.results.isEmpty() -> {
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp, horizontal = 4.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = stringResource(R.string.remote_subtitles_empty_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = Color.White,
                )
                Text(
                    text = stringResource(R.string.remote_subtitles_empty_message),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.mutedText,
                )
            }
        }

        else -> {
            val tvRowStyle = if (isTv) rememberTvClickableRowStyle(colors) else null
            val locale = currentDisplayLocale()
            val numberFormatter = remember(locale) { NumberFormat.getIntegerInstance(locale) }
            val sideLockedModifier =
                remember {
                    Modifier.focusProperties {
                        left = FocusRequester.Cancel
                        right = FocusRequester.Cancel
                    }
                }
            val lastRowModifier =
                remember {
                    Modifier.focusProperties {
                        left = FocusRequester.Cancel
                        right = FocusRequester.Cancel
                        down = FocusRequester.Cancel
                    }
                }
            val allLockedModifier =
                remember {
                    Modifier.focusProperties {
                        up = FocusRequester.Cancel
                        down = FocusRequester.Cancel
                        left = FocusRequester.Cancel
                        right = FocusRequester.Cancel
                    }
                }

            LazyColumn(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                itemsIndexed(
                    items = state.results,
                    key = { _, item -> item.id },
                    contentType = { _, _ -> "remote-subtitle-result" },
                ) { index, result ->
                    val isDownloadingThis = state.downloadingSubtitleId == result.id
                    val rowEnabled = !isDownloading
                    val isFirst = index == 0
                    val isLast = index == state.results.lastIndex
                    val requesterModifier =
                        if (isTv) {
                            Modifier
                                .then(if (isFirst) Modifier.focusRequester(firstResultFocus) else Modifier)
                                .then(if (isDownloadingThis) Modifier.focusRequester(downloadingRowFocus) else Modifier)
                        } else {
                            Modifier
                        }
                    val directionModifier =
                        if (isTv) {
                            when {
                                isDownloading -> {
                                    allLockedModifier
                                }

                                isFirst && isLast -> {
                                    Modifier.focusProperties {
                                        up = languageButtonFocus
                                        down = FocusRequester.Cancel
                                        left = FocusRequester.Cancel
                                        right = FocusRequester.Cancel
                                    }
                                }

                                isFirst -> {
                                    Modifier.focusProperties {
                                        up = languageButtonFocus
                                        left = FocusRequester.Cancel
                                        right = FocusRequester.Cancel
                                    }
                                }

                                isLast -> {
                                    lastRowModifier
                                }

                                else -> {
                                    sideLockedModifier
                                }
                            }
                        } else {
                            Modifier
                        }
                    RemoteSubtitleResultRow(
                        result = result,
                        isDownloading = isDownloadingThis,
                        enabled = rowEnabled,
                        isTv = isTv,
                        tvRowStyle = tvRowStyle,
                        numberFormatter = numberFormatter,
                        onClick = { onDownload(result) },
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .testTag("$REMOTE_SUBTITLES_RESULT_TAG_PREFIX${result.id}")
                                .then(requesterModifier)
                                .then(directionModifier),
                    )
                }
            }
        }
    }
}

@Composable
private fun LanguageSwitcherPill(
    label: String,
    enabled: Boolean,
    isTv: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = ButterfinTheme.colors
    val pillAlpha = if (enabled) 1f else 0.45f
    if (isTv) {
        val defaultBorder =
            remember(colors.subtleBorder) {
                Border(BorderStroke(1.dp, colors.subtleBorder.copy(alpha = 0.8f)), shape = PILL_SHAPE)
            }
        Surface(
            onClick = { if (enabled) onClick() },
            shape = ClickableSurfaceDefaults.shape(shape = PILL_SHAPE),
            colors =
                ClickableSurfaceDefaults.colors(
                    containerColor = Color.White.copy(alpha = 0.08f),
                    contentColor = Color.White,
                    focusedContainerColor = colors.accent,
                    focusedContentColor = colors.onAccent,
                ),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.03f),
            border =
                ClickableSurfaceDefaults.border(
                    border = defaultBorder,
                    focusedBorder = PILL_FOCUSED_BORDER,
                ),
            glow = ClickableSurfaceDefaults.glow(),
            modifier = modifier,
        ) {
            Row(
                modifier =
                    Modifier
                        .graphicsLayer { alpha = pillAlpha }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TvText(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                TvIcon(
                    imageVector = ButterfinIcons.ArrowDropDown,
                    contentDescription = stringResource(R.string.remote_subtitles_language_label),
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    } else {
        M3Surface(
            onClick = onClick,
            enabled = enabled,
            shape = PILL_SHAPE,
            color = Color.White.copy(alpha = 0.08f),
            contentColor = Color.White,
            border = BorderStroke(1.dp, colors.subtleBorder.copy(alpha = 0.8f)),
            modifier = modifier.graphicsLayer { alpha = pillAlpha },
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                M3Icon(
                    imageVector = ButterfinIcons.ArrowDropDown,
                    contentDescription = stringResource(R.string.remote_subtitles_language_label),
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun RetryPillButton(
    label: String,
    isTv: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = ButterfinTheme.colors
    if (isTv) {
        Surface(
            onClick = onClick,
            shape = ClickableSurfaceDefaults.shape(shape = PILL_SHAPE),
            colors =
                ClickableSurfaceDefaults.colors(
                    containerColor = colors.accent,
                    contentColor = colors.onAccent,
                    focusedContainerColor = colors.accent,
                    focusedContentColor = colors.onAccent,
                ),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.04f),
            border = ClickableSurfaceDefaults.border(focusedBorder = PILL_FOCUSED_BORDER),
            glow = ClickableSurfaceDefaults.glow(),
            modifier = modifier,
        ) {
            TvText(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp),
            )
        }
    } else {
        M3Surface(
            onClick = onClick,
            shape = PILL_SHAPE,
            color = colors.accent,
            contentColor = colors.onAccent,
            modifier = modifier,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 9.dp),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RemoteSubtitleResultRow(
    result: RemoteSubtitleResult,
    isDownloading: Boolean,
    enabled: Boolean,
    isTv: Boolean,
    tvRowStyle: TvClickableRowStyle?,
    numberFormatter: NumberFormat,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = ButterfinTheme.colors
    val separator = stringResource(R.string.metadata_separator)
    val formatText = result.format?.uppercase(Locale.ROOT)
    val downloadsText =
        result.downloadCount?.let { count ->
            val countInt = count.coerceAtMost(Int.MAX_VALUE.toUInt()).toInt()
            val formatted = numberFormatter.format(count.toLong())
            pluralStringResource(R.plurals.remote_subtitles_downloads, countInt, formatted)
        }
    val ratingText =
        result.communityRating
            ?.takeIf { it.isFinite() && it > 0f }
            ?.let { rating -> stringResource(R.string.metadata_rating, rating) }
    val detailLine =
        listOfNotNull(
            result.providerName,
            formatText,
            downloadsText,
            ratingText,
        ).takeIf { it.isNotEmpty() }?.joinToString(separator)
    val hasBadges = result.isHashMatch || result.isForced || result.isHearingImpaired
    val rowAlpha = if (enabled || isDownloading) 1f else 0.5f

    val rowContent: @Composable () -> Unit = {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .then(
                        if (tvRowStyle != null) {
                            Modifier.graphicsLayer { alpha = rowAlpha }
                        } else {
                            Modifier
                        },
                    ).padding(horizontal = 12.dp, vertical = if (isTv) 10.dp else 11.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (isTv) {
                    TvText(
                        text = result.name,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                } else {
                    Text(
                        text = result.name,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                if (!detailLine.isNullOrBlank()) {
                    Text(
                        text = detailLine,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.mutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                if (hasBadges) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (result.isHashMatch) {
                            SubtitleResultBadge(
                                label = stringResource(R.string.remote_subtitles_badge_hash_match),
                                accented = true,
                            )
                        }
                        if (result.isForced) {
                            SubtitleResultBadge(
                                label = stringResource(R.string.remote_subtitles_badge_forced),
                                accented = false,
                            )
                        }
                        if (result.isHearingImpaired) {
                            SubtitleResultBadge(
                                label = stringResource(R.string.remote_subtitles_badge_hi),
                                accented = false,
                            )
                        }
                    }
                }
            }

            if (isDownloading) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(
                        color = colors.accent,
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                    )
                    Text(
                        text = stringResource(R.string.remote_subtitles_downloading),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.accent,
                        maxLines = 1,
                    )
                }
            } else if (isTv) {
                TvIcon(
                    imageVector = ButterfinIcons.Download,
                    contentDescription = stringResource(R.string.remote_subtitles_download_action),
                    tint = colors.mutedText,
                    modifier = Modifier.size(18.dp),
                )
            } else {
                M3Icon(
                    imageVector = ButterfinIcons.Download,
                    contentDescription = stringResource(R.string.remote_subtitles_download_action),
                    tint = colors.mutedText,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }

    if (tvRowStyle != null) {
        Surface(
            onClick = { if (enabled) onClick() },
            shape = tvRowStyle.shape,
            colors = tvRowStyle.colors,
            scale = tvRowStyle.scale,
            border = tvRowStyle.border,
            glow = tvRowStyle.glow,
            modifier = modifier,
        ) {
            rowContent()
        }
    } else {
        M3Surface(
            onClick = onClick,
            enabled = enabled,
            shape = ROW_SHAPE,
            color = Color.White.copy(alpha = 0.05f),
            contentColor = Color.White,
            modifier = modifier.graphicsLayer { alpha = rowAlpha },
        ) {
            rowContent()
        }
    }
}

@Composable
private fun SubtitleResultBadge(
    label: String,
    accented: Boolean,
) {
    val colors = ButterfinTheme.colors
    val containerColor = if (accented) colors.accent.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.10f)
    val contentColor = if (accented) colors.accent else Color.White.copy(alpha = 0.86f)
    val borderColor = if (accented) colors.accent.copy(alpha = 0.55f) else colors.subtleBorder.copy(alpha = 0.6f)
    Box(
        modifier =
            Modifier
                .clip(BADGE_SHAPE)
                .background(containerColor)
                .border(1.dp, borderColor, BADGE_SHAPE)
                .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Text(
            text = label,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            color = contentColor,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun RemoteSubtitleLanguagePickerContent(
    selectedCode: String,
    languages: List<LanguageOption>,
    isLoading: Boolean,
    isTv: Boolean,
    onSelect: (String) -> Unit,
    onBack: () -> Unit,
) {
    val colors = ButterfinTheme.colors
    val normalizedSelected = selectedCode.trim().lowercase(Locale.ROOT)
    var filterQuery by remember { mutableStateOf("") }
    val allLanguages =
        remember(languages, normalizedSelected) {
            if (languages.none { it.code.equals(normalizedSelected, ignoreCase = true) }) {
                listOf(
                    LanguageOption(
                        code = normalizedSelected,
                        displayName = normalizedSelected.uppercase(Locale.ROOT),
                    ),
                ) + languages
            } else {
                languages
            }
        }
    val trimmedQuery = filterQuery.trim()
    val displayedLanguages =
        remember(allLanguages, trimmedQuery, isTv) {
            if (isTv || trimmedQuery.isEmpty()) {
                allLanguages
            } else {
                allLanguages.filter { option ->
                    option.displayName.contains(trimmedQuery, ignoreCase = true) ||
                        option.code.contains(trimmedQuery, ignoreCase = true)
                }
            }
        }
    val activeIndex =
        remember(displayedLanguages, normalizedSelected) {
            displayedLanguages
                .indexOfFirst { it.code.equals(normalizedSelected, ignoreCase = true) }
                .coerceAtLeast(0)
        }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = activeIndex)
    val activeItemFocus = remember { FocusRequester() }

    LaunchedEffect(isTv, languages.isNotEmpty()) {
        if (!isTv) return@LaunchedEffect
        if (listState.firstVisibleItemIndex != activeIndex) {
            listState.scrollToItem(activeIndex)
        }
        if (!activeItemFocus.requestFocusSafely()) {
            withFrameNanos {}
            activeItemFocus.requestFocusSafely()
        }
    }

    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .testTag(REMOTE_SUBTITLES_LANGUAGE_PICKER_TEST_TAG),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.remote_subtitles_language_picker_title),
                style = MaterialTheme.typography.titleMedium,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!isTv) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.size(38.dp),
                ) {
                    M3Icon(
                        imageVector = ButterfinIcons.ArrowBack,
                        contentDescription = stringResource(R.string.action_back),
                        tint = colors.mutedText,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }

        if (!isTv) {
            OutlinedTextField(
                value = filterQuery,
                onValueChange = { filterQuery = it },
                singleLine = true,
                placeholder = {
                    Text(stringResource(R.string.settings_language_search_placeholder))
                },
                leadingIcon = {
                    M3Icon(
                        imageVector = ButterfinIcons.Search,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                },
                trailingIcon =
                    if (filterQuery.isNotEmpty()) {
                        {
                            TextButton(onClick = { filterQuery = "" }) {
                                Text(stringResource(R.string.action_clear))
                            }
                        }
                    } else {
                        null
                    },
                modifier = Modifier.fillMaxWidth(),
            )
        }

        if (isLoading && languages.isEmpty()) {
            Text(
                text = stringResource(R.string.settings_language_loading),
                style = MaterialTheme.typography.bodySmall,
                color = colors.mutedText,
            )
        }

        if (!isTv && trimmedQuery.isNotEmpty() && displayedLanguages.isEmpty()) {
            Text(
                text = stringResource(R.string.settings_language_no_matches, trimmedQuery),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.mutedText,
                modifier = Modifier.padding(vertical = 8.dp),
            )
        } else if (isTv) {
            val tvRowStyle = rememberTvSelectableRowStyle(colors)
            val sideLockedFocus =
                remember {
                    Modifier.focusProperties {
                        left = FocusRequester.Cancel
                        right = FocusRequester.Cancel
                    }
                }
            val firstRowFocus =
                remember {
                    Modifier.focusProperties {
                        left = FocusRequester.Cancel
                        right = FocusRequester.Cancel
                        up = FocusRequester.Cancel
                    }
                }
            val lastRowFocus =
                remember {
                    Modifier.focusProperties {
                        left = FocusRequester.Cancel
                        right = FocusRequester.Cancel
                        down = FocusRequester.Cancel
                    }
                }
            val singleRowFocus =
                remember {
                    Modifier.focusProperties {
                        left = FocusRequester.Cancel
                        right = FocusRequester.Cancel
                        up = FocusRequester.Cancel
                        down = FocusRequester.Cancel
                    }
                }

            LazyColumn(
                state = listState,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 390.dp),
                contentPadding = PaddingValues(vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                itemsIndexed(
                    items = displayedLanguages,
                    key = { _, option -> "remote-lang-${option.code}" },
                    contentType = { _, _ -> "remote-language-option" },
                ) { index, option ->
                    val isSelected = option.code.equals(normalizedSelected, ignoreCase = true)
                    val isFirst = index == 0
                    val isLast = index == displayedLanguages.lastIndex
                    val edgeModifier =
                        when {
                            isFirst && isLast -> singleRowFocus
                            isFirst -> firstRowFocus
                            isLast -> lastRowFocus
                            else -> sideLockedFocus
                        }
                    Surface(
                        selected = isSelected,
                        onClick = { onSelect(option.code) },
                        shape = tvRowStyle.shape,
                        colors = tvRowStyle.colors,
                        scale = tvRowStyle.scale,
                        border = tvRowStyle.border,
                        glow = tvRowStyle.glow,
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .then(
                                    if (index == activeIndex) {
                                        Modifier.focusRequester(activeItemFocus)
                                    } else {
                                        Modifier
                                    },
                                ).then(edgeModifier),
                    ) {
                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            TvText(
                                text = option.displayName,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (isSelected) {
                                Spacer(Modifier.width(8.dp))
                                TvIcon(
                                    imageVector = ButterfinIcons.Check,
                                    contentDescription = null,
                                    tint = colors.accent,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }
        } else {
            val selectedBorder =
                remember(colors.accent) {
                    BorderStroke(1.dp, colors.accent.copy(alpha = 0.55f))
                }
            LazyColumn(
                state = listState,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                items(
                    items = displayedLanguages,
                    key = { option -> "remote-lang-${option.code}" },
                    contentType = { "remote-language-option" },
                ) { option ->
                    val isSelected = option.code.equals(normalizedSelected, ignoreCase = true)
                    M3Surface(
                        selected = isSelected,
                        onClick = { onSelect(option.code) },
                        shape = ROW_SHAPE,
                        color = if (isSelected) colors.accent.copy(alpha = 0.18f) else Color.Transparent,
                        contentColor = if (isSelected) colors.accent else Color.White,
                        border = if (isSelected) selectedBorder else null,
                        modifier = Modifier.fillMaxWidth(),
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
                                text = option.displayName,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (isSelected) {
                                Spacer(Modifier.width(8.dp))
                                M3Icon(
                                    imageVector = ButterfinIcons.Check,
                                    contentDescription = null,
                                    tint = colors.accent,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
