package dev.butterfin.app.ui.tv

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import dev.butterfin.app.R
import dev.butterfin.app.state.AppEvent
import dev.butterfin.app.state.AppUiState
import dev.butterfin.app.ui.shared.ButterfinIcons
import dev.butterfin.app.ui.shared.ButterfinMark
import dev.butterfin.app.ui.shared.ButterfinTheme
import dev.butterfin.app.ui.shared.UserAvatar
import dev.butterfin.app.ui.shared.butterfinAmbientBackground
import dev.butterfin.app.ui.shared.requestFocusSafely
import uniffi.butterfin_core.SavedAccount
import androidx.compose.material3.MaterialTheme as M3MaterialTheme

private val PROFILE_TILE_SHAPE = RoundedCornerShape(16.dp)
private val PROFILE_BADGE_SHAPE = RoundedCornerShape(999.dp)
private val PROFILE_MENU_SHEET_SHAPE = RoundedCornerShape(14.dp)
private val PROFILE_MENU_ROW_SHAPE = RoundedCornerShape(10.dp)
internal const val TV_PROFILE_CONTEXT_MENU_TEST_TAG = "tv-profile-context-menu"
internal const val TV_PROFILE_LOCK_BADGE_TAG_PREFIX = "tv-profile-lock-"

@Composable
internal fun TvProfilePickerScreen(
    state: AppUiState.ProfilePicker,
    dispatch: (AppEvent) -> Unit,
) {
    val colors = ButterfinTheme.colors
    var menuAccount by remember { mutableStateOf<SavedAccount?>(null) }
    var lastMenuAccountId by remember { mutableStateOf<String?>(null) }
    var lastPinAccountId by remember { mutableStateOf(state.pinPrompt?.account?.accountId) }
    val addAccountFocus = remember { FocusRequester() }
    val tileRequesters = remember { mutableMapOf<String, FocusRequester>() }
    val tileFocusFor =
        remember(tileRequesters) {
            { accountId: String -> tileRequesters.getOrPut(accountId) { FocusRequester() } }
        }
    val showServerBadge =
        remember(state.accounts) {
            state.accounts.mapTo(HashSet()) { it.serverId }.size > 1
        }
    val initialAccountId =
        remember(state.accounts) {
            state.accounts.firstOrNull { it.isActive }?.accountId
                ?: state.accounts.firstOrNull()?.accountId
        }
    val gridColumns = (state.accounts.size + 1).coerceIn(2, 4)
    val maxGridWidth = (gridColumns * 176 + (gridColumns - 1) * 18 + 16).dp

    val tileCardShape = CardDefaults.shape(shape = PROFILE_TILE_SHAPE)
    val tileCardColors =
        CardDefaults.colors(
            containerColor = colors.railSurface.copy(alpha = 0.88f),
            contentColor = Color.White,
            focusedContainerColor = colors.accent.copy(alpha = 0.22f),
            focusedContentColor = Color.White,
        )
    val tileCardScale = CardDefaults.scale(focusedScale = 1.04f)
    val restingTileBorder =
        remember(colors.subtleBorder) {
            Border(BorderStroke(1.dp, colors.subtleBorder), shape = PROFILE_TILE_SHAPE)
        }
    val activeTileBorder =
        remember(colors.accent) {
            Border(BorderStroke(1.5.dp, colors.accent.copy(alpha = 0.65f)), shape = PROFILE_TILE_SHAPE)
        }
    val focusedTileBorder =
        remember(colors.accent) {
            Border(BorderStroke(2.dp, colors.accent), shape = PROFILE_TILE_SHAPE)
        }
    val restingTileCardBorder =
        CardDefaults.border(
            border = restingTileBorder,
            focusedBorder = focusedTileBorder,
        )
    val activeTileCardBorder =
        CardDefaults.border(
            border = activeTileBorder,
            focusedBorder = focusedTileBorder,
        )
    val tileCardGlow = CardDefaults.glow()

    val addTileShape = ClickableSurfaceDefaults.shape(shape = PROFILE_TILE_SHAPE)
    val addTileColors =
        ClickableSurfaceDefaults.colors(
            containerColor = colors.railSurface.copy(alpha = 0.65f),
            contentColor = colors.mutedText,
            focusedContainerColor = colors.accent.copy(alpha = 0.22f),
            focusedContentColor = Color.White,
        )
    val addTileScale = ClickableSurfaceDefaults.scale(focusedScale = 1.04f)
    val addTileBorder =
        ClickableSurfaceDefaults.border(
            border = restingTileBorder,
            focusedBorder = focusedTileBorder,
        )
    val addTileGlow = ClickableSurfaceDefaults.glow()

    LaunchedEffect(state.accounts) {
        val validIds = state.accounts.mapTo(HashSet()) { it.accountId }
        val removedAny = tileRequesters.keys.retainAll(validIds)
        val openMenu = menuAccount
        if (openMenu != null && openMenu.accountId !in validIds) {
            menuAccount = null
        }
        if (removedAny && menuAccount == null && state.pinPrompt == null) {
            val target = initialAccountId?.let(tileFocusFor) ?: addAccountFocus
            requestFocusWithRetry(target)
        }
    }

    LaunchedEffect(Unit) {
        if (state.pinPrompt == null) {
            val target = initialAccountId?.let(tileFocusFor) ?: addAccountFocus
            requestFocusWithRetry(target)
        }
    }

    LaunchedEffect(state.pinPrompt?.account?.accountId) {
        val promptAccountId = state.pinPrompt?.account?.accountId
        if (promptAccountId != null) {
            lastPinAccountId = promptAccountId
            menuAccount = null
        } else {
            val restoreId = lastPinAccountId
            if (restoreId != null) {
                lastPinAccountId = null
                val target =
                    if (state.accounts.any { it.accountId == restoreId }) {
                        tileFocusFor(restoreId)
                    } else {
                        initialAccountId?.let(tileFocusFor) ?: addAccountFocus
                    }
                requestFocusWithRetry(target)
            }
        }
    }

    LaunchedEffect(menuAccount == null) {
        val restoreId = lastMenuAccountId
        if (menuAccount == null && restoreId != null && state.pinPrompt == null) {
            lastMenuAccountId = null
            val target =
                if (state.accounts.any { it.accountId == restoreId }) {
                    tileFocusFor(restoreId)
                } else {
                    initialAccountId?.let(tileFocusFor) ?: addAccountFocus
                }
            requestFocusWithRetry(target)
        }
    }

    BackHandler(enabled = state.canCancel && menuAccount == null && state.pinPrompt == null) {
        if (!state.isBusy) {
            dispatch(AppEvent.CancelProfilePicker)
        }
    }

    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .butterfinAmbientBackground(colors),
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(horizontal = 58.dp, vertical = 42.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ButterfinMark(size = 42.dp)
                Text(
                    text = stringResource(R.string.profile_picker_title),
                    style = MaterialTheme.typography.headlineLarge,
                    color = Color.White,
                )
            }

            Spacer(Modifier.height(8.dp))

            Text(
                text =
                    stringResource(
                        if (state.isBusy) {
                            R.string.profile_picker_switching
                        } else {
                            R.string.profile_picker_tv_hint
                        },
                    ),
                style = MaterialTheme.typography.bodyMedium,
                color = if (state.isBusy) colors.accent else colors.mutedText,
            )

            if (state.error != null) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = state.error,
                    style = MaterialTheme.typography.bodyMedium,
                    color = M3MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center,
                )
            }

            Spacer(Modifier.height(28.dp))

            ProvideTvPivotScroll(parentFraction = 0.35f) {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(gridColumns),
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                    modifier =
                        Modifier
                            .widthIn(max = maxGridWidth)
                            .fillMaxWidth()
                            .heightIn(max = 360.dp)
                            .focusRestorer()
                            .focusGroup(),
                ) {
                    items(
                        items = state.accounts,
                        key = { account -> "account-${account.accountId}" },
                        contentType = { "profile-tile" },
                    ) { account ->
                        val longPressKeyHandler = remember { TvLongPressKeyHandler() }
                        val openAccountMenu = {
                            if (!state.isBusy) {
                                lastMenuAccountId = account.accountId
                                menuAccount = account
                            }
                        }
                        Card(
                            onClick = {
                                if (!state.isBusy) {
                                    dispatch(AppEvent.SelectProfile(account.accountId))
                                }
                            },
                            onLongClick = openAccountMenu,
                            shape = tileCardShape,
                            colors = tileCardColors,
                            scale = tileCardScale,
                            border = if (account.isActive) activeTileCardBorder else restingTileCardBorder,
                            glow = tileCardGlow,
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .onPreviewKeyEvent { keyEvent ->
                                        longPressKeyHandler.handle(
                                            keyEvent = keyEvent,
                                            enabled = !state.isBusy,
                                            onLongPress = openAccountMenu,
                                        )
                                    }.focusRequester(tileFocusFor(account.accountId)),
                        ) {
                            TvProfileTileContent(
                                account = account,
                                showServerBadge = showServerBadge,
                            )
                        }
                    }

                    item(
                        key = "add-account",
                        contentType = "add-account-tile",
                    ) {
                        Surface(
                            onClick = {
                                if (!state.isBusy) {
                                    dispatch(AppEvent.OpenAddAccount)
                                }
                            },
                            shape = addTileShape,
                            colors = addTileColors,
                            scale = addTileScale,
                            border = addTileBorder,
                            glow = addTileGlow,
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .focusRequester(addAccountFocus),
                        ) {
                            TvAddAccountTileContent()
                        }
                    }
                }
            }
        }

        val activeMenuAccount = menuAccount
        if (activeMenuAccount != null && state.pinPrompt == null) {
            TvProfileContextMenuOverlay(
                account = activeMenuAccount,
                onSelect = {
                    lastMenuAccountId = null
                    menuAccount = null
                    dispatch(AppEvent.SelectProfile(activeMenuAccount.accountId))
                },
                onRemove = {
                    menuAccount = null
                    dispatch(AppEvent.RemoveProfile(activeMenuAccount.accountId))
                },
                onDismiss = { menuAccount = null },
            )
        }

        val activePinPrompt = state.pinPrompt
        if (activePinPrompt != null) {
            TvPinOverlay(
                title = stringResource(R.string.pin_unlock_title, activePinPrompt.account.username),
                subtitle = stringResource(R.string.pin_unlock_subtitle),
                username = activePinPrompt.account.username,
                avatarUrl = activePinPrompt.account.avatarUrl,
                isVerifying = activePinPrompt.isVerifying,
                error = activePinPrompt.error,
                errorNonce = activePinPrompt.errorNonce,
                stepKey = activePinPrompt.account.accountId,
                onSubmitPin = { pin ->
                    dispatch(AppEvent.SubmitProfilePin(activePinPrompt.account.accountId, pin))
                },
                onDismiss = { dispatch(AppEvent.DismissProfilePin) },
                onForgotPin = {
                    dispatch(AppEvent.RecoverForgottenPin(activePinPrompt.account.accountId))
                },
            )
        }
    }
}

@Composable
private fun TvProfileTileContent(
    account: SavedAccount,
    showServerBadge: Boolean,
) {
    val colors = ButterfinTheme.colors
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 176.dp)
                .padding(horizontal = 14.dp, vertical = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
    ) {
        Box {
            UserAvatar(
                avatarUrl = account.avatarUrl,
                username = account.username,
                size = 72.dp,
                highlighted = account.isActive,
            )
            if (account.hasPin) {
                Box(
                    modifier =
                        Modifier
                            .align(Alignment.BottomEnd)
                            .size(24.dp)
                            .testTag("$TV_PROFILE_LOCK_BADGE_TAG_PREFIX${account.accountId}")
                            .clip(CircleShape)
                            .background(colors.railSurface)
                            .border(1.dp, colors.subtleBorder, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = ButterfinIcons.Lock,
                        contentDescription = stringResource(R.string.profile_picker_locked_badge, account.username),
                        tint = colors.accent,
                        modifier = Modifier.size(13.dp),
                    )
                }
            }
        }
        Text(
            text = account.username,
            style = MaterialTheme.typography.titleMedium,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
        if (showServerBadge) {
            Box(
                modifier =
                    Modifier
                        .clip(PROFILE_BADGE_SHAPE)
                        .background(colors.background.copy(alpha = 0.72f))
                        .border(1.dp, colors.subtleBorder.copy(alpha = 0.7f), PROFILE_BADGE_SHAPE)
                        .padding(horizontal = 10.dp, vertical = 3.dp),
            ) {
                Text(
                    text = account.serverName,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.mutedText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (account.isActive) {
            Box(
                modifier =
                    Modifier
                        .clip(PROFILE_BADGE_SHAPE)
                        .background(colors.accent.copy(alpha = 0.20f))
                        .padding(horizontal = 10.dp, vertical = 3.dp),
            ) {
                Text(
                    text = stringResource(R.string.profile_picker_active),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.accent,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

@Composable
private fun TvAddAccountTileContent() {
    val colors = ButterfinTheme.colors
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 176.dp)
                .padding(horizontal = 14.dp, vertical = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
    ) {
        Box(
            modifier =
                Modifier
                    .size(72.dp)
                    .clip(CircleShape)
                    .background(colors.cardPlaceholder.copy(alpha = 0.7f))
                    .border(1.dp, colors.subtleBorder, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = ButterfinIcons.Add,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(32.dp),
            )
        }
        Text(
            text = stringResource(R.string.profile_picker_add_account),
            style = MaterialTheme.typography.titleSmall,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun TvProfileContextMenuOverlay(
    account: SavedAccount,
    onSelect: () -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = ButterfinTheme.colors
    val firstOptionFocus = remember(account.accountId) { FocusRequester() }
    val confirmKeyGuard = remember(account.accountId) { ConfirmKeyGuard() }
    val rowShape = ClickableSurfaceDefaults.shape(shape = PROFILE_MENU_ROW_SHAPE)
    val rowColors =
        ClickableSurfaceDefaults.colors(
            containerColor = Color.Transparent,
            contentColor = Color.White,
            focusedContainerColor = colors.cardPlaceholder,
            focusedContentColor = Color.White,
        )
    val destructiveRowColors =
        ClickableSurfaceDefaults.colors(
            containerColor = Color.Transparent,
            contentColor = M3MaterialTheme.colorScheme.error,
            focusedContainerColor = colors.cardPlaceholder,
            focusedContentColor = M3MaterialTheme.colorScheme.error,
        )
    val rowScale = ClickableSurfaceDefaults.scale(focusedScale = 1.0f)
    val focusedBorder =
        remember(colors.accent) {
            Border(BorderStroke(2.dp, colors.accent), shape = PROFILE_MENU_ROW_SHAPE)
        }
    val rowBorder = ClickableSurfaceDefaults.border(focusedBorder = focusedBorder)
    val rowGlow = ClickableSurfaceDefaults.glow()

    BackHandler(onBack = onDismiss)

    LaunchedEffect(account.accountId) {
        withFrameNanos {}
        firstOptionFocus.requestFocusSafely()
    }

    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.56f))
                .onPreviewKeyEvent(confirmKeyGuard::handle),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier =
                Modifier
                    .width(360.dp)
                    .testTag(TV_PROFILE_CONTEXT_MENU_TEST_TAG)
                    .clip(PROFILE_MENU_SHEET_SHAPE)
                    .background(colors.railSurface.copy(alpha = 0.96f))
                    .border(1.dp, colors.subtleBorder.copy(alpha = 0.7f), PROFILE_MENU_SHEET_SHAPE)
                    .focusGroup()
                    .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                UserAvatar(
                    avatarUrl = account.avatarUrl,
                    username = account.username,
                    size = 44.dp,
                    highlighted = account.isActive,
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = account.username,
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = account.serverName,
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.mutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Surface(
                onClick = onSelect,
                shape = rowShape,
                colors = rowColors,
                scale = rowScale,
                border = rowBorder,
                glow = rowGlow,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .focusRequester(firstOptionFocus)
                        .focusProperties {
                            left = FocusRequester.Cancel
                            right = FocusRequester.Cancel
                            up = FocusRequester.Cancel
                        },
            ) {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = ButterfinIcons.Person,
                        contentDescription = null,
                        tint = colors.accent,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = stringResource(R.string.profile_picker_action_switch),
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Surface(
                onClick = onRemove,
                shape = rowShape,
                colors = destructiveRowColors,
                scale = rowScale,
                border = rowBorder,
                glow = rowGlow,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .focusProperties {
                            left = FocusRequester.Cancel
                            right = FocusRequester.Cancel
                            down = FocusRequester.Cancel
                        },
            ) {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = ButterfinIcons.Delete,
                        contentDescription = null,
                        tint = M3MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = stringResource(R.string.profile_picker_action_remove),
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
