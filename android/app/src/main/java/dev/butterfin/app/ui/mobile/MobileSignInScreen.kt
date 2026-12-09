package dev.butterfin.app.ui.mobile

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.butterfin.app.R
import dev.butterfin.app.state.AppEvent
import dev.butterfin.app.state.AppUiState
import dev.butterfin.app.state.LocalNetworkPermissionStatus
import dev.butterfin.app.state.SignInAuthMode
import dev.butterfin.app.state.canCancelSignInToProfiles
import dev.butterfin.app.ui.shared.ButterfinIcons
import dev.butterfin.app.ui.shared.ButterfinMark
import dev.butterfin.app.ui.shared.ButterfinTheme
import dev.butterfin.app.ui.shared.PasswordSignInFields
import dev.butterfin.app.ui.shared.PersonAvatar
import dev.butterfin.app.ui.shared.ServerUrlFormFields
import dev.butterfin.app.ui.shared.butterfinAmbientBackground
import dev.butterfin.app.ui.shared.formatQuickConnectCode
import dev.butterfin.app.ui.shared.userMonogram
import uniffi.butterfin_core.PublicUser
import uniffi.butterfin_core.SavedServer
import uniffi.butterfin_core.ServerConnectionInfo

private val MOBILE_SERVER_CARD_SHAPE = RoundedCornerShape(12.dp)
private val MOBILE_USER_TILE_SHAPE = RoundedCornerShape(14.dp)
private val MOBILE_QUICK_CONNECT_CARD_SHAPE = RoundedCornerShape(16.dp)
private val MOBILE_QUICK_CONNECT_CODE_SHAPE = RoundedCornerShape(12.dp)

@Composable
internal fun MobileSignInScreen(
    state: AppUiState.SignIn,
    dispatch: (AppEvent) -> Unit,
) {
    val connection = state.connection

    BackHandler(enabled = connection != null || state.canCancelToProfiles) {
        if (!state.isSubmitting) {
            if (connection != null) {
                dispatch(AppEvent.SignInBack)
            } else {
                dispatch(AppEvent.CancelAddAccount)
            }
        }
    }

    Scaffold(
        modifier =
            Modifier
                .fillMaxSize()
                .butterfinAmbientBackground(ButterfinTheme.colors),
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        contentWindowInsets = mobileScaffoldWindowInsets(),
    ) { innerPadding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            if (connection == null) {
                MobileServerConnectStep(
                    state = state,
                    dispatch = dispatch,
                )
            } else {
                MobileAccountSignInStep(
                    state = state,
                    connection = connection,
                    dispatch = dispatch,
                )
            }
        }
    }
}

@Composable
private fun MobileServerConnectStep(
    state: AppUiState.SignIn,
    dispatch: (AppEvent) -> Unit,
) {
    val colors = ButterfinTheme.colors
    var pendingRemoveServer by remember { mutableStateOf<SavedServer?>(null) }
    val uniqueDiscoveredServers =
        remember(state.savedServers, state.discoveredServers) {
            state.uniqueDiscoveredServers
        }
    val isBusy = state.isConnecting || state.removingServerId != null

    LaunchedEffect(state.savedServers) {
        val currentTarget = pendingRemoveServer
        if (currentTarget != null && state.savedServers.none { it.serverId == currentTarget.serverId }) {
            pendingRemoveServer = null
        }
    }
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (state.canCancelToProfiles) {
            MobileBackButton(
                onClick = {
                    if (canCancelSignInToProfiles(state)) {
                        dispatch(AppEvent.CancelAddAccount)
                    }
                },
            )
        }
        ButterfinMark(size = 34.dp)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.headlineMedium,
                color = Color.White,
            )
            Text(
                text = stringResource(R.string.sign_in_connect_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = colors.mutedText,
            )
        }
    }

    ServerUrlFormFields(
        initialUrl = state.serverUrl,
        isConnecting = isBusy,
        error = state.error,
        onConnect = { url -> dispatch(AppEvent.ConnectServer(url)) },
        connectButton = { enabled, onClick ->
            Button(
                onClick = onClick,
                enabled = enabled,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    stringResource(
                        if (state.isConnecting) R.string.sign_in_connecting else R.string.sign_in_connect,
                    ),
                )
            }
        },
        modifier = Modifier.fillMaxWidth(),
    )

    if (state.savedServers.isNotEmpty()) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = stringResource(R.string.sign_in_saved_servers),
                style = MaterialTheme.typography.titleMedium,
                color = Color.White,
            )
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                for (server in state.savedServers) {
                    MobileServerTile(
                        name = server.serverName,
                        url = server.serverUrl,
                        enabled = !isBusy,
                        onClick = { dispatch(AppEvent.ConnectServer(server.serverUrl)) },
                        onRemove = { pendingRemoveServer = server },
                    )
                }
            }
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.sign_in_local_servers),
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                )
                if (state.isDiscovering) {
                    CircularProgressIndicator(
                        color = colors.accent,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            TextButton(
                onClick = { dispatch(AppEvent.DiscoverServers) },
                enabled = !state.isDiscovering && !isBusy,
            ) {
                Icon(
                    imageVector = ButterfinIcons.Replay,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.sign_in_rescan))
            }
        }

        if (state.localNetworkPermission != LocalNetworkPermissionStatus.Granted) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = stringResource(R.string.sign_in_local_network_permission_required),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.mutedText,
                )
                OutlinedButton(
                    onClick = { dispatch(AppEvent.RequestLocalNetworkPermission) },
                    enabled = !isBusy,
                ) {
                    Text(stringResource(R.string.sign_in_allow_local_network))
                }
            }
        } else if (uniqueDiscoveredServers.isEmpty()) {
            Text(
                text =
                    stringResource(
                        when {
                            state.isDiscovering -> R.string.sign_in_scanning_servers
                            state.discoveredServers.isEmpty() -> R.string.sign_in_no_local_servers
                            else -> R.string.sign_in_local_servers_already_saved
                        },
                    ),
                style = MaterialTheme.typography.bodySmall,
                color = colors.mutedText,
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                for (server in uniqueDiscoveredServers) {
                    MobileServerTile(
                        name = server.name,
                        url = server.url,
                        enabled = !isBusy,
                        onClick = { dispatch(AppEvent.ConnectServer(server.url)) },
                    )
                }
            }
        }
    }

    val confirmRemoveServer = pendingRemoveServer
    if (confirmRemoveServer != null) {
        AlertDialog(
            onDismissRequest = { pendingRemoveServer = null },
            containerColor = colors.railSurface,
            titleContentColor = Color.White,
            textContentColor = colors.mutedText,
            title = {
                Text(stringResource(R.string.server_remove_confirm_title, confirmRemoveServer.serverName))
            },
            text = {
                Text(stringResource(R.string.server_remove_confirm_message))
            },
            dismissButton = {
                TextButton(onClick = { pendingRemoveServer = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingRemoveServer = null
                        dispatch(AppEvent.RemoveServer(confirmRemoveServer.serverId))
                    },
                ) {
                    Text(
                        text = stringResource(R.string.action_remove),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
        )
    }
}

@Composable
private fun MobileServerTile(
    name: String,
    url: String,
    enabled: Boolean,
    onClick: () -> Unit,
    onRemove: (() -> Unit)? = null,
) {
    val colors = ButterfinTheme.colors
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = MOBILE_SERVER_CARD_SHAPE,
        color = colors.railSurface.copy(alpha = 0.90f),
        border = BorderStroke(1.dp, colors.subtleBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = ButterfinIcons.Server,
                contentDescription = null,
                tint = colors.accent,
                modifier = Modifier.size(20.dp),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = name,
                    style = MaterialTheme.typography.titleSmall,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = url,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.mutedText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (onRemove != null) {
                IconButton(
                    onClick = onRemove,
                    enabled = enabled,
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(
                        imageVector = ButterfinIcons.Delete,
                        contentDescription = stringResource(R.string.sign_in_remove_server, name),
                        tint = colors.mutedText,
                        modifier = Modifier.size(18.dp),
                    )
                }
            } else {
                Icon(
                    imageVector = ButterfinIcons.ChevronRight,
                    contentDescription = null,
                    tint = colors.mutedText,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun MobileAccountSignInStep(
    state: AppUiState.SignIn,
    connection: ServerConnectionInfo,
    dispatch: (AppEvent) -> Unit,
) {
    val colors = ButterfinTheme.colors

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f),
        ) {
            ButterfinMark(size = 32.dp)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = stringResource(R.string.sign_in_to_server, connection.info.serverName),
                    style = MaterialTheme.typography.titleLarge,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = connection.serverUrl,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.mutedText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        TextButton(
            onClick = { dispatch(AppEvent.SignInChangeServer) },
            enabled = !state.isSubmitting,
        ) {
            Text(stringResource(R.string.sign_in_change_server))
        }
    }

    when (val mode = state.authMode) {
        SignInAuthMode.Picker -> {
            MobileAccountPickerContent(
                connection = connection,
                error = state.error,
                dispatch = dispatch,
            )
        }

        is SignInAuthMode.QuickConnect -> {
            MobileQuickConnectContent(
                mode = mode,
                error = state.error,
                dispatch = dispatch,
            )
        }

        is SignInAuthMode.Password -> {
            MobilePasswordSignInContent(
                serverUrl = connection.serverUrl,
                mode = mode,
                isSubmitting = state.isSubmitting,
                error = state.error,
                canGoBackToPicker = state.hasAccountChoices,
                dispatch = dispatch,
            )
        }
    }
}

@Composable
private fun MobileAccountPickerContent(
    connection: ServerConnectionInfo,
    error: String?,
    dispatch: (AppEvent) -> Unit,
) {
    val colors = ButterfinTheme.colors
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (connection.publicUsers.isNotEmpty()) {
            Text(
                text = stringResource(R.string.sign_in_choose_user),
                style = MaterialTheme.typography.titleMedium,
                color = colors.mutedText,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                for (user in connection.publicUsers) {
                    MobilePublicUserTile(
                        user = user,
                        onClick = { dispatch(AppEvent.SignInSelectUser(user)) },
                    )
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (connection.quickConnectEnabled) {
                Button(
                    onClick = { dispatch(AppEvent.StartQuickConnect) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(
                        imageVector = ButterfinIcons.Devices,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.sign_in_quick_connect))
                }
            }
            OutlinedButton(
                onClick = { dispatch(AppEvent.SignInUsePassword) },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    imageVector = ButterfinIcons.Lock,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.sign_in_use_password))
            }
        }

        if (error != null) {
            Text(
                text = error,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun MobilePublicUserTile(
    user: PublicUser,
    onClick: () -> Unit,
) {
    val colors = ButterfinTheme.colors
    val initials = remember(user.name) { userMonogram(user.name) }
    Surface(
        onClick = onClick,
        shape = MOBILE_USER_TILE_SHAPE,
        color = colors.railSurface.copy(alpha = 0.88f),
        border = BorderStroke(1.dp, colors.subtleBorder),
        modifier = Modifier.width(104.dp),
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PersonAvatar(
                imageUrl = user.avatarUrl,
                name = user.name,
                initials = initials,
                size = 56.dp,
            )
            Text(
                text = user.name,
                style = MaterialTheme.typography.labelLarge,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun MobileQuickConnectContent(
    mode: SignInAuthMode.QuickConnect,
    error: String?,
    dispatch: (AppEvent) -> Unit,
) {
    val colors = ButterfinTheme.colors
    val showNewCode = mode.isExpired || (mode.session == null && !mode.isStarting)

    Surface(
        shape = MOBILE_QUICK_CONNECT_CARD_SHAPE,
        color = colors.railSurface.copy(alpha = 0.92f),
        border = BorderStroke(1.dp, colors.subtleBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = ButterfinIcons.Devices,
                    contentDescription = null,
                    tint = colors.accent,
                    modifier = Modifier.size(22.dp),
                )
                Text(
                    text = stringResource(R.string.sign_in_quick_connect),
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                )
            }

            if (mode.isStarting) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(
                        color = colors.accent,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = stringResource(R.string.sign_in_quick_connect_starting),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.mutedText,
                    )
                }
            } else if (mode.session != null) {
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clip(MOBILE_QUICK_CONNECT_CODE_SHAPE)
                            .background(colors.background)
                            .border(1.5.dp, colors.accent.copy(alpha = 0.65f), MOBILE_QUICK_CONNECT_CODE_SHAPE)
                            .padding(vertical = 18.dp, horizontal = 16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = formatQuickConnectCode(mode.session.code),
                        color = Color.White,
                        fontSize = 36.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        letterSpacing = 5.sp,
                        maxLines = 1,
                    )
                }
                Text(
                    text = stringResource(R.string.sign_in_quick_connect_instructions),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.90f),
                )
                Text(
                    text =
                        stringResource(
                            when {
                                mode.isCompleting -> R.string.sign_in_submitting
                                mode.isExpired -> R.string.sign_in_quick_connect_expired
                                else -> R.string.sign_in_quick_connect_waiting
                            },
                        ),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (mode.isExpired) MaterialTheme.colorScheme.error else colors.accent,
                )
            }

            if (error != null) {
                Text(
                    text = error,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (showNewCode) {
                    Button(
                        onClick = { dispatch(AppEvent.StartQuickConnect) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(
                            imageVector = ButterfinIcons.Replay,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.sign_in_quick_connect_new_code))
                    }
                }
                OutlinedButton(
                    onClick = { dispatch(AppEvent.CancelQuickConnect) },
                    enabled = !mode.isCompleting,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        }
    }
}

@Composable
private fun MobilePasswordSignInContent(
    serverUrl: String,
    mode: SignInAuthMode.Password,
    isSubmitting: Boolean,
    error: String?,
    canGoBackToPicker: Boolean,
    dispatch: (AppEvent) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val selectedUser = mode.selectedUser
        if (selectedUser != null) {
            val initials = remember(selectedUser.name) { userMonogram(selectedUser.name) }
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PersonAvatar(
                    imageUrl = selectedUser.avatarUrl,
                    name = selectedUser.name,
                    initials = initials,
                    size = 40.dp,
                )
                Text(
                    text = selectedUser.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        PasswordSignInFields(
            initialUsername = mode.username,
            usernameKey = "$serverUrl:${selectedUser?.id.orEmpty()}",
            isSubmitting = isSubmitting,
            error = error,
            onSubmit = { username, password ->
                dispatch(AppEvent.SignIn(serverUrl, username, password))
            },
            submitButton = { enabled, onClick ->
                Button(
                    onClick = onClick,
                    enabled = enabled,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        stringResource(
                            if (isSubmitting) R.string.sign_in_submitting else R.string.sign_in_submit,
                        ),
                    )
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )

        if (canGoBackToPicker) {
            TextButton(
                onClick = { dispatch(AppEvent.SignInBackToPicker) },
                enabled = !isSubmitting,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    imageVector = ButterfinIcons.ArrowBack,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.action_back))
            }
        }
    }
}
