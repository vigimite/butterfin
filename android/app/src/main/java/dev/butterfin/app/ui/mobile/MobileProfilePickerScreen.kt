package dev.butterfin.app.ui.mobile

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.butterfin.app.R
import dev.butterfin.app.state.AppEvent
import dev.butterfin.app.state.AppUiState
import dev.butterfin.app.ui.shared.ButterfinIcons
import dev.butterfin.app.ui.shared.ButterfinMark
import dev.butterfin.app.ui.shared.ButterfinTheme
import dev.butterfin.app.ui.shared.UserAvatar
import dev.butterfin.app.ui.shared.butterfinAmbientBackground
import uniffi.butterfin_core.SavedAccount

private val MOBILE_PROFILE_TILE_SHAPE = RoundedCornerShape(16.dp)
private val MOBILE_PROFILE_BADGE_SHAPE = RoundedCornerShape(999.dp)
private val MOBILE_PROFILE_ACTION_ROW_SHAPE = RoundedCornerShape(10.dp)
internal const val MOBILE_PROFILE_LOCK_BADGE_TAG_PREFIX = "mobile-profile-lock-"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MobileProfilePickerScreen(
    state: AppUiState.ProfilePicker,
    dispatch: (AppEvent) -> Unit,
) {
    val colors = ButterfinTheme.colors
    var menuAccount by remember { mutableStateOf<SavedAccount?>(null) }
    val showServerBadge =
        remember(state.accounts) {
            state.accounts.mapTo(HashSet()) { it.serverId }.size > 1
        }

    LaunchedEffect(state.accounts) {
        val openMenu = menuAccount
        if (openMenu != null && state.accounts.none { it.accountId == openMenu.accountId }) {
            menuAccount = null
        }
    }

    BackHandler(enabled = state.canCancel && menuAccount == null && state.pinPrompt == null) {
        if (!state.isBusy) {
            dispatch(AppEvent.CancelProfilePicker)
        }
    }

    Scaffold(
        modifier =
            Modifier
                .fillMaxSize()
                .butterfinAmbientBackground(colors),
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        contentWindowInsets = mobileScaffoldWindowInsets(),
        topBar = {
            if (state.canCancel) {
                TopAppBar(
                    title = {},
                    windowInsets = mobileTopAppBarWindowInsets(),
                    navigationIcon = {
                        MobileBackButton(
                            onClick = {
                                if (!state.isBusy) {
                                    dispatch(AppEvent.CancelProfilePicker)
                                }
                            },
                        )
                    },
                    colors =
                        TopAppBarDefaults.topAppBarColors(
                            containerColor = Color.Transparent,
                        ),
                )
            }
        },
    ) { innerPadding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(horizontal = 24.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(if (state.canCancel) 8.dp else 28.dp))

            ButterfinMark(size = 44.dp)

            Spacer(Modifier.height(14.dp))

            Text(
                text = stringResource(R.string.profile_picker_title),
                style = MaterialTheme.typography.headlineMedium,
                color = Color.White,
                textAlign = TextAlign.Center,
            )

            Spacer(Modifier.height(6.dp))

            if (state.isBusy) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(
                        color = colors.accent,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = stringResource(R.string.profile_picker_switching),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.accent,
                    )
                }
            } else {
                Text(
                    text = stringResource(R.string.profile_picker_mobile_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.mutedText,
                    textAlign = TextAlign.Center,
                )
            }

            if (state.error != null) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = state.error,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center,
                )
            }

            Spacer(Modifier.height(24.dp))

            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 144.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                contentPadding = PaddingValues(bottom = 24.dp),
                modifier =
                    Modifier
                        .weight(1f)
                        .fillMaxWidth(),
            ) {
                items(
                    items = state.accounts,
                    key = { account -> "account-${account.accountId}" },
                    contentType = { "profile-tile" },
                ) { account ->
                    MobileProfileTile(
                        account = account,
                        showServerBadge = showServerBadge,
                        enabled = !state.isBusy,
                        onSelect = { dispatch(AppEvent.SelectProfile(account.accountId)) },
                        onManage = { menuAccount = account },
                    )
                }

                item(
                    key = "add-account",
                    contentType = "add-account-tile",
                ) {
                    MobileAddAccountTile(
                        enabled = !state.isBusy,
                        onClick = { dispatch(AppEvent.OpenAddAccount) },
                    )
                }
            }
        }
    }

    val activeMenuAccount = menuAccount
    if (activeMenuAccount != null && state.pinPrompt == null) {
        MobileProfileActionsSheet(
            account = activeMenuAccount,
            onSelect = {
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
        MobilePinSheet(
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

@Composable
private fun MobileProfileTile(
    account: SavedAccount,
    showServerBadge: Boolean,
    enabled: Boolean,
    onSelect: () -> Unit,
    onManage: () -> Unit,
) {
    val colors = ButterfinTheme.colors
    val borderColor =
        if (account.isActive) {
            colors.accent.copy(alpha = 0.65f)
        } else {
            colors.subtleBorder
        }
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 172.dp)
                .clip(MOBILE_PROFILE_TILE_SHAPE)
                .background(colors.railSurface.copy(alpha = 0.88f))
                .border(
                    width = if (account.isActive) 1.5.dp else 1.dp,
                    color = borderColor,
                    shape = MOBILE_PROFILE_TILE_SHAPE,
                ).combinedClickable(
                    enabled = enabled,
                    onClick = onSelect,
                    onLongClick = onManage,
                ),
    ) {
        IconButton(
            onClick = onManage,
            enabled = enabled,
            modifier =
                Modifier
                    .align(Alignment.TopEnd)
                    .size(36.dp),
        ) {
            Icon(
                imageVector = ButterfinIcons.MoreVert,
                contentDescription = stringResource(R.string.profile_picker_manage_profile, account.username),
                tint = colors.mutedText,
                modifier = Modifier.size(18.dp),
            )
        }

        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .align(Alignment.Center)
                    .padding(horizontal = 12.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box {
                UserAvatar(
                    avatarUrl = account.avatarUrl,
                    username = account.username,
                    size = 64.dp,
                    highlighted = account.isActive,
                )
                if (account.hasPin) {
                    Box(
                        modifier =
                            Modifier
                                .align(Alignment.BottomEnd)
                                .size(22.dp)
                                .testTag("$MOBILE_PROFILE_LOCK_BADGE_TAG_PREFIX${account.accountId}")
                                .clip(CircleShape)
                                .background(colors.railSurface)
                                .border(1.dp, colors.subtleBorder, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = ButterfinIcons.Lock,
                            contentDescription = stringResource(R.string.profile_picker_locked_badge, account.username),
                            tint = colors.accent,
                            modifier = Modifier.size(12.dp),
                        )
                    }
                }
            }
            Text(
                text = account.username,
                style = MaterialTheme.typography.titleSmall,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
            if (showServerBadge) {
                Box(
                    modifier =
                        Modifier
                            .clip(MOBILE_PROFILE_BADGE_SHAPE)
                            .background(colors.background.copy(alpha = 0.72f))
                            .border(1.dp, colors.subtleBorder.copy(alpha = 0.7f), MOBILE_PROFILE_BADGE_SHAPE)
                            .padding(horizontal = 9.dp, vertical = 2.dp),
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
                            .clip(MOBILE_PROFILE_BADGE_SHAPE)
                            .background(colors.accent.copy(alpha = 0.20f))
                            .padding(horizontal = 9.dp, vertical = 2.dp),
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
}

@Composable
private fun MobileAddAccountTile(
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val colors = ButterfinTheme.colors
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = MOBILE_PROFILE_TILE_SHAPE,
        color = colors.railSurface.copy(alpha = 0.65f),
        border = BorderStroke(1.dp, colors.subtleBorder),
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 172.dp),
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
        ) {
            Box(
                modifier =
                    Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(colors.cardPlaceholder.copy(alpha = 0.7f))
                        .border(1.dp, colors.subtleBorder, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = ButterfinIcons.Add,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(28.dp),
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
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MobileProfileActionsSheet(
    account: SavedAccount,
    onSelect: () -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = ButterfinTheme.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.railSurface,
        contentColor = Color.White,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 4.dp),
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
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.mutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Surface(
                onClick = onSelect,
                shape = MOBILE_PROFILE_ACTION_ROW_SHAPE,
                color = Color.Transparent,
                contentColor = Color.White,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = ButterfinIcons.Person,
                        contentDescription = null,
                        tint = colors.accent,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = stringResource(R.string.profile_picker_action_switch),
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Surface(
                onClick = onRemove,
                shape = MOBILE_PROFILE_ACTION_ROW_SHAPE,
                color = Color.Transparent,
                contentColor = MaterialTheme.colorScheme.error,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = ButterfinIcons.Delete,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = stringResource(R.string.profile_picker_action_remove),
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
