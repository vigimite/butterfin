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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import dev.butterfin.app.ui.shared.requestFocusSafely
import dev.butterfin.app.ui.shared.userMonogram
import uniffi.butterfin_core.PublicUser
import uniffi.butterfin_core.SavedServer
import uniffi.butterfin_core.ServerConnectionInfo
import androidx.compose.material3.MaterialTheme as M3MaterialTheme

private val SERVER_TILE_SHAPE = RoundedCornerShape(12.dp)
private val SERVER_MENU_SHEET_SHAPE = RoundedCornerShape(14.dp)
private val SERVER_MENU_ROW_SHAPE = RoundedCornerShape(10.dp)
private val USER_TILE_SHAPE = RoundedCornerShape(14.dp)
private val QUICK_CONNECT_PANEL_SHAPE = RoundedCornerShape(18.dp)
private val QUICK_CONNECT_CODE_SHAPE = RoundedCornerShape(12.dp)
internal const val TV_SIGN_IN_SERVER_MENU_TEST_TAG = "tv-sign-in-server-menu"

@Composable
internal fun TvSignInScreen(
    state: AppUiState.SignIn,
    dispatch: (AppEvent) -> Unit,
) {
    val connection = state.connection
    var menuServer by remember { mutableStateOf<SavedServer?>(null) }

    LaunchedEffect(connection, state.savedServers) {
        val active = menuServer
        if (connection != null || (active != null && state.savedServers.none { it.serverId == active.serverId })) {
            menuServer = null
        }
    }

    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .butterfinAmbientBackground(ButterfinTheme.colors),
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(horizontal = 58.dp, vertical = 38.dp),
        ) {
            if (connection == null) {
                TvServerConnectStep(
                    state = state,
                    hasServerMenuOpen = menuServer != null,
                    onManageSavedServer = { server -> menuServer = server },
                    dispatch = dispatch,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                TvAccountSignInStep(
                    state = state,
                    connection = connection,
                    dispatch = dispatch,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }

        val activeMenuServer = menuServer
        if (connection == null && activeMenuServer != null) {
            TvSavedServerMenuOverlay(
                server = activeMenuServer,
                onConnect = {
                    menuServer = null
                    dispatch(AppEvent.ConnectServer(activeMenuServer.serverUrl))
                },
                onRemove = {
                    menuServer = null
                    dispatch(AppEvent.RemoveServer(activeMenuServer.serverId))
                },
                onDismiss = { menuServer = null },
            )
        }
    }
}

@Composable
private fun TvServerConnectStep(
    state: AppUiState.SignIn,
    hasServerMenuOpen: Boolean,
    onManageSavedServer: (SavedServer) -> Unit,
    dispatch: (AppEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = ButterfinTheme.colors
    val connectButtonFocus = remember { FocusRequester() }
    val firstServerFocus = remember { FocusRequester() }
    var wasConnecting by remember { mutableStateOf(false) }
    var wasRemovingServer by remember { mutableStateOf(false) }
    var hadServerMenuOpen by remember { mutableStateOf(false) }
    val uniqueDiscoveredServers =
        remember(state.savedServers, state.discoveredServers) {
            state.uniqueDiscoveredServers
        }
    val hasServerChoices = state.savedServers.isNotEmpty() || uniqueDiscoveredServers.isNotEmpty()
    val isBusy = state.isConnecting || state.removingServerId != null
    val serverTileShape = ClickableSurfaceDefaults.shape(shape = SERVER_TILE_SHAPE)
    val serverTileColors =
        ClickableSurfaceDefaults.colors(
            containerColor = colors.railSurface.copy(alpha = 0.90f),
            contentColor = Color.White,
            focusedContainerColor = colors.accent.copy(alpha = 0.22f),
            focusedContentColor = Color.White,
        )
    val serverTileScale = ClickableSurfaceDefaults.scale(focusedScale = 1.0f)
    val restingServerBorder =
        remember(colors.subtleBorder) {
            Border(BorderStroke(1.dp, colors.subtleBorder), shape = SERVER_TILE_SHAPE)
        }
    val focusedServerBorder =
        remember(colors.accent) {
            Border(BorderStroke(2.dp, colors.accent), shape = SERVER_TILE_SHAPE)
        }
    val serverTileBorder =
        ClickableSurfaceDefaults.border(
            border = restingServerBorder,
            focusedBorder = focusedServerBorder,
        )
    val serverTileGlow = ClickableSurfaceDefaults.glow()
    val savedServerCardShape = CardDefaults.shape(shape = SERVER_TILE_SHAPE)
    val savedServerCardColors =
        CardDefaults.colors(
            containerColor = colors.railSurface.copy(alpha = 0.90f),
            contentColor = Color.White,
            focusedContainerColor = colors.accent.copy(alpha = 0.22f),
            focusedContentColor = Color.White,
        )
    val savedServerCardScale = CardDefaults.scale(focusedScale = 1.0f)
    val savedServerCardBorder =
        CardDefaults.border(
            border = restingServerBorder,
            focusedBorder = focusedServerBorder,
        )
    val savedServerCardGlow = CardDefaults.glow()

    BackHandler(enabled = state.canCancelToProfiles && !hasServerMenuOpen) {
        if (canCancelSignInToProfiles(state)) {
            dispatch(AppEvent.CancelAddAccount)
        }
    }

    LaunchedEffect(Unit) {
        if (hasServerChoices) {
            requestFocusWithRetry(firstServerFocus)
        } else {
            requestFocusWithRetry(connectButtonFocus)
        }
    }

    LaunchedEffect(hasServerMenuOpen) {
        if (hasServerMenuOpen) {
            hadServerMenuOpen = true
        } else if (hadServerMenuOpen) {
            hadServerMenuOpen = false
            if (state.removingServerId == null) {
                requestFocusWithRetry(if (hasServerChoices) firstServerFocus else connectButtonFocus)
            }
        }
    }

    LaunchedEffect(state.removingServerId) {
        if (state.removingServerId != null) {
            wasRemovingServer = true
        } else if (wasRemovingServer) {
            wasRemovingServer = false
            if (!hasServerMenuOpen) {
                requestFocusWithRetry(if (hasServerChoices) firstServerFocus else connectButtonFocus)
            }
        }
    }

    LaunchedEffect(state.isConnecting) {
        if (state.isConnecting) {
            wasConnecting = true
            return@LaunchedEffect
        }
        if (wasConnecting) {
            wasConnecting = false
            if (state.error != null) {
                requestFocusWithRetry(if (hasServerChoices) firstServerFocus else connectButtonFocus)
            }
        }
    }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ButterfinMark(size = 38.dp)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = stringResource(R.string.app_name_tv),
                    style = MaterialTheme.typography.headlineLarge,
                    color = Color.White,
                )
                Text(
                    text = stringResource(R.string.sign_in_connect_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.mutedText,
                )
            }
        }

        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .weight(1f),
            horizontalArrangement = Arrangement.spacedBy(42.dp),
            verticalAlignment = Alignment.Top,
        ) {
            ServerUrlFormFields(
                initialUrl = state.serverUrl,
                isConnecting = isBusy,
                error = state.error,
                onConnect = { url -> dispatch(AppEvent.ConnectServer(url)) },
                connectButton = { enabled, onClick ->
                    TvActionButton(
                        label =
                            stringResource(
                                if (state.isConnecting) R.string.sign_in_connecting else R.string.sign_in_connect,
                            ),
                        onClick = onClick,
                        primary = true,
                        enabled = enabled,
                        modifier = Modifier.focusRequester(connectButtonFocus),
                    )
                },
                modifier =
                    Modifier
                        .weight(1f)
                        .widthIn(max = 460.dp),
            )

            ProvideTvPivotScroll {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding =
                        PaddingValues(
                            start = 6.dp,
                            top = 6.dp,
                            end = 6.dp,
                            bottom = 24.dp,
                        ),
                    modifier =
                        Modifier
                            .weight(1f)
                            .widthIn(max = 460.dp),
                ) {
                    if (state.savedServers.isNotEmpty()) {
                        item(key = "header-saved-servers", contentType = "server-header") {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = stringResource(R.string.sign_in_saved_servers),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    text = stringResource(R.string.sign_in_saved_servers_tv_hint),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.mutedText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        itemsIndexed(
                            items = state.savedServers,
                            key = { _, server -> "saved-${server.serverId}" },
                            contentType = { _, _ -> "saved-server" },
                        ) { index, server ->
                            val longPressKeyHandler = remember { TvLongPressKeyHandler() }
                            val openServerMenu = {
                                if (!isBusy) {
                                    onManageSavedServer(server)
                                }
                            }
                            Card(
                                onClick = {
                                    if (!isBusy) {
                                        dispatch(AppEvent.ConnectServer(server.serverUrl))
                                    }
                                },
                                onLongClick = openServerMenu,
                                shape = savedServerCardShape,
                                colors = savedServerCardColors,
                                scale = savedServerCardScale,
                                border = savedServerCardBorder,
                                glow = savedServerCardGlow,
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .onPreviewKeyEvent { keyEvent ->
                                            longPressKeyHandler.handle(
                                                keyEvent = keyEvent,
                                                enabled = !isBusy,
                                                onLongPress = openServerMenu,
                                            )
                                        }.then(
                                            if (index == 0) {
                                                Modifier.focusRequester(firstServerFocus)
                                            } else {
                                                Modifier
                                            },
                                        ),
                            ) {
                                TvServerTileContent(
                                    name = server.serverName,
                                    url = server.serverUrl,
                                )
                            }
                        }
                        item(key = "spacer-servers", contentType = "server-spacer") {
                            Spacer(Modifier.height(6.dp))
                        }
                    }

                    item(key = "header-local-servers", contentType = "server-header") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = stringResource(R.string.sign_in_local_servers),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = Color.White,
                                )
                                if (state.isDiscovering) {
                                    Text(
                                        text = stringResource(R.string.sign_in_scanning_servers),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.accent,
                                    )
                                }
                            }
                            TvActionButton(
                                label = stringResource(R.string.sign_in_rescan),
                                onClick = { dispatch(AppEvent.DiscoverServers) },
                                primary = false,
                                enabled = !state.isDiscovering && !isBusy,
                                icon = ButterfinIcons.Replay,
                            )
                        }
                    }

                    if (state.localNetworkPermission != LocalNetworkPermissionStatus.Granted) {
                        item(key = "local-network-permission", contentType = "server-permission") {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(
                                    text = stringResource(R.string.sign_in_local_network_permission_required),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.mutedText,
                                )
                                TvActionButton(
                                    label = stringResource(R.string.sign_in_allow_local_network),
                                    onClick = { dispatch(AppEvent.RequestLocalNetworkPermission) },
                                    primary = false,
                                    enabled = !isBusy,
                                )
                            }
                        }
                    } else if (uniqueDiscoveredServers.isEmpty()) {
                        if (!state.isDiscovering) {
                            item(key = "empty-local-servers", contentType = "server-empty") {
                                Text(
                                    text =
                                        stringResource(
                                            if (state.discoveredServers.isEmpty()) {
                                                R.string.sign_in_no_local_servers
                                            } else {
                                                R.string.sign_in_local_servers_already_saved
                                            },
                                        ),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.mutedText,
                                )
                            }
                        }
                    } else {
                        itemsIndexed(
                            items = uniqueDiscoveredServers,
                            key = { _, server -> "discovered-${server.id}" },
                            contentType = { _, _ -> "discovered-server" },
                        ) { index, server ->
                            Surface(
                                onClick = {
                                    if (!isBusy) {
                                        dispatch(AppEvent.ConnectServer(server.url))
                                    }
                                },
                                shape = serverTileShape,
                                colors = serverTileColors,
                                scale = serverTileScale,
                                border = serverTileBorder,
                                glow = serverTileGlow,
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .then(
                                            if (index == 0 && state.savedServers.isEmpty()) {
                                                Modifier.focusRequester(firstServerFocus)
                                            } else {
                                                Modifier
                                            },
                                        ),
                            ) {
                                TvServerTileContent(
                                    name = server.name,
                                    url = server.url,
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
private fun TvSavedServerMenuOverlay(
    server: SavedServer,
    onConnect: () -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = ButterfinTheme.colors
    var confirmingRemove by remember(server.serverId) { mutableStateOf(false) }
    val firstOptionFocus = remember(server.serverId, confirmingRemove) { FocusRequester() }
    val confirmKeyGuard = remember(server.serverId) { ConfirmKeyGuard() }
    val rowShape = ClickableSurfaceDefaults.shape(shape = SERVER_MENU_ROW_SHAPE)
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
            Border(BorderStroke(2.dp, colors.accent), shape = SERVER_MENU_ROW_SHAPE)
        }
    val rowBorder = ClickableSurfaceDefaults.border(focusedBorder = focusedBorder)
    val rowGlow = ClickableSurfaceDefaults.glow()

    BackHandler {
        if (confirmingRemove) {
            confirmingRemove = false
        } else {
            onDismiss()
        }
    }

    LaunchedEffect(server.serverId, confirmingRemove) {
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
                    .width(380.dp)
                    .testTag(TV_SIGN_IN_SERVER_MENU_TEST_TAG)
                    .clip(SERVER_MENU_SHEET_SHAPE)
                    .background(colors.railSurface.copy(alpha = 0.96f))
                    .border(1.dp, colors.subtleBorder.copy(alpha = 0.7f), SERVER_MENU_SHEET_SHAPE)
                    .focusGroup()
                    .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!confirmingRemove) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = ButterfinIcons.Server,
                        contentDescription = null,
                        tint = colors.accent,
                        modifier = Modifier.size(24.dp),
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = server.serverName,
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = server.serverUrl,
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.mutedText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                Surface(
                    onClick = onConnect,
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
                            imageVector = ButterfinIcons.Server,
                            contentDescription = null,
                            tint = colors.accent,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = stringResource(R.string.sign_in_connect),
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                Surface(
                    onClick = { confirmingRemove = true },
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
                            text = stringResource(R.string.server_action_remove),
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            } else {
                Text(
                    text = stringResource(R.string.server_remove_confirm_title, server.serverName),
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                )
                Text(
                    text = stringResource(R.string.server_remove_confirm_message),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.mutedText,
                )

                Surface(
                    onClick = { confirmingRemove = false },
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
                    Text(
                        text = stringResource(R.string.action_cancel),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    )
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
                            text = stringResource(R.string.action_remove),
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TvServerTileContent(
    name: String,
    url: String,
) {
    val palette = ButterfinTheme.colors
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = ButterfinIcons.Server,
            contentDescription = null,
            tint = palette.accent,
            modifier = Modifier.size(22.dp),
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
                color = palette.mutedText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(
            imageVector = ButterfinIcons.ChevronRight,
            contentDescription = null,
            tint = palette.mutedText,
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
private fun TvAccountSignInStep(
    state: AppUiState.SignIn,
    connection: ServerConnectionInfo,
    dispatch: (AppEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = ButterfinTheme.colors

    BackHandler(enabled = true) {
        if (!state.isSubmitting) {
            dispatch(AppEvent.SignInBack)
        }
    }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(22.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f),
            ) {
                ButterfinMark(size = 36.dp)
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = stringResource(R.string.sign_in_to_server, connection.info.serverName),
                        style = MaterialTheme.typography.headlineMedium,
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
            TvActionButton(
                label = stringResource(R.string.sign_in_change_server),
                onClick = { dispatch(AppEvent.SignInChangeServer) },
                primary = false,
                enabled = !state.isSubmitting,
                icon = ButterfinIcons.ArrowBack,
            )
        }

        when (val mode = state.authMode) {
            SignInAuthMode.Picker -> {
                TvAccountPickerContent(
                    connection = connection,
                    error = state.error,
                    dispatch = dispatch,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .weight(1f),
                )
            }

            is SignInAuthMode.QuickConnect -> {
                TvQuickConnectContent(
                    mode = mode,
                    error = state.error,
                    dispatch = dispatch,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            is SignInAuthMode.Password -> {
                TvPasswordSignInContent(
                    serverUrl = connection.serverUrl,
                    mode = mode,
                    isSubmitting = state.isSubmitting,
                    error = state.error,
                    dispatch = dispatch,
                    modifier =
                        Modifier
                            .widthIn(max = 460.dp)
                            .fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun TvAccountPickerContent(
    connection: ServerConnectionInfo,
    error: String?,
    dispatch: (AppEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = ButterfinTheme.colors
    val quickConnectFocus = remember { FocusRequester() }
    val firstUserFocus = remember { FocusRequester() }
    val passwordOptionFocus = remember { FocusRequester() }
    val userTileShape = ClickableSurfaceDefaults.shape(shape = USER_TILE_SHAPE)
    val userTileColors =
        ClickableSurfaceDefaults.colors(
            containerColor = colors.railSurface.copy(alpha = 0.88f),
            contentColor = Color.White,
            focusedContainerColor = colors.accent.copy(alpha = 0.22f),
            focusedContentColor = Color.White,
        )
    val userTileScale = ClickableSurfaceDefaults.scale(focusedScale = 1.04f)
    val restingUserBorder =
        remember(colors.subtleBorder) {
            Border(BorderStroke(1.dp, colors.subtleBorder), shape = USER_TILE_SHAPE)
        }
    val focusedUserBorder =
        remember(colors.accent) {
            Border(BorderStroke(2.dp, colors.accent), shape = USER_TILE_SHAPE)
        }
    val userTileBorder =
        ClickableSurfaceDefaults.border(
            border = restingUserBorder,
            focusedBorder = focusedUserBorder,
        )
    val userTileGlow = ClickableSurfaceDefaults.glow()

    LaunchedEffect(
        connection.serverUrl,
        connection.quickConnectEnabled,
        connection.publicUsers.firstOrNull()?.id,
    ) {
        when {
            connection.quickConnectEnabled -> requestFocusWithRetry(quickConnectFocus)
            connection.publicUsers.isNotEmpty() -> requestFocusWithRetry(firstUserFocus)
            else -> requestFocusWithRetry(passwordOptionFocus)
        }
    }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (connection.quickConnectEnabled) {
                TvActionButton(
                    label = stringResource(R.string.sign_in_quick_connect),
                    onClick = { dispatch(AppEvent.StartQuickConnect) },
                    primary = true,
                    icon = ButterfinIcons.Devices,
                    modifier = Modifier.focusRequester(quickConnectFocus),
                )
            }
            TvActionButton(
                label = stringResource(R.string.sign_in_use_password),
                onClick = { dispatch(AppEvent.SignInUsePassword) },
                primary = !connection.quickConnectEnabled && connection.publicUsers.isEmpty(),
                icon = ButterfinIcons.Lock,
                modifier = Modifier.focusRequester(passwordOptionFocus),
            )
        }

        if (error != null) {
            Text(
                text = error,
                color = M3MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
            )
        }

        if (connection.publicUsers.isNotEmpty()) {
            Text(
                text = stringResource(R.string.sign_in_choose_user),
                style = MaterialTheme.typography.titleMedium,
                color = colors.mutedText,
            )
            ProvideTvPivotScroll {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 148.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    contentPadding =
                        PaddingValues(
                            start = 8.dp,
                            top = 10.dp,
                            end = 8.dp,
                            bottom = 36.dp,
                        ),
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .weight(1f),
                ) {
                    itemsIndexed(
                        items = connection.publicUsers,
                        key = { _, user -> user.id },
                        contentType = { _, _ -> "public-user" },
                    ) { index, user ->
                        Surface(
                            onClick = { dispatch(AppEvent.SignInSelectUser(user)) },
                            shape = userTileShape,
                            colors = userTileColors,
                            scale = userTileScale,
                            border = userTileBorder,
                            glow = userTileGlow,
                            modifier =
                                if (index == 0) {
                                    Modifier.focusRequester(firstUserFocus)
                                } else {
                                    Modifier
                                },
                        ) {
                            TvPublicUserTileContent(user = user)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TvPublicUserTileContent(user: PublicUser) {
    val initials = remember(user.name) { userMonogram(user.name) }
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        PersonAvatar(
            imageUrl = user.avatarUrl,
            name = user.name,
            initials = initials,
            size = 68.dp,
        )
        Text(
            text = user.name,
            style = MaterialTheme.typography.titleSmall,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun TvQuickConnectContent(
    mode: SignInAuthMode.QuickConnect,
    error: String?,
    dispatch: (AppEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = ButterfinTheme.colors
    val cancelFocus = remember { FocusRequester() }
    val newCodeFocus = remember { FocusRequester() }
    val showNewCode = mode.isExpired || (mode.session == null && !mode.isStarting)

    LaunchedEffect(showNewCode) {
        if (showNewCode) {
            requestFocusWithRetry(newCodeFocus)
        } else {
            requestFocusWithRetry(cancelFocus)
        }
    }

    Box(
        modifier = modifier,
        contentAlignment = Alignment.TopStart,
    ) {
        Column(
            modifier =
                Modifier
                    .widthIn(max = 560.dp)
                    .fillMaxWidth()
                    .clip(QUICK_CONNECT_PANEL_SHAPE)
                    .background(colors.railSurface.copy(alpha = 0.92f))
                    .border(1.dp, colors.subtleBorder, QUICK_CONNECT_PANEL_SHAPE)
                    .padding(28.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = ButterfinIcons.Devices,
                    contentDescription = null,
                    tint = colors.accent,
                    modifier = Modifier.size(24.dp),
                )
                Text(
                    text = stringResource(R.string.sign_in_quick_connect),
                    style = MaterialTheme.typography.titleLarge,
                    color = Color.White,
                )
            }

            if (mode.isStarting) {
                Text(
                    text = stringResource(R.string.sign_in_quick_connect_starting),
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.mutedText,
                )
            } else if (mode.session != null) {
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clip(QUICK_CONNECT_CODE_SHAPE)
                            .background(colors.background)
                            .border(1.5.dp, colors.accent.copy(alpha = 0.65f), QUICK_CONNECT_CODE_SHAPE)
                            .padding(vertical = 20.dp, horizontal = 24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = formatQuickConnectCode(mode.session.code),
                        color = Color.White,
                        fontSize = 44.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        letterSpacing = 6.sp,
                        maxLines = 1,
                    )
                }
                Text(
                    text = stringResource(R.string.sign_in_quick_connect_instructions),
                    style = MaterialTheme.typography.bodyLarge,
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
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (mode.isExpired) M3MaterialTheme.colorScheme.error else colors.accent,
                )
            }

            if (error != null) {
                Text(
                    text = error,
                    color = M3MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (showNewCode) {
                    TvActionButton(
                        label = stringResource(R.string.sign_in_quick_connect_new_code),
                        onClick = { dispatch(AppEvent.StartQuickConnect) },
                        primary = true,
                        icon = ButterfinIcons.Replay,
                        modifier = Modifier.focusRequester(newCodeFocus),
                    )
                }
                TvActionButton(
                    label = stringResource(R.string.action_cancel),
                    onClick = { dispatch(AppEvent.CancelQuickConnect) },
                    primary = false,
                    enabled = !mode.isCompleting,
                    modifier = Modifier.focusRequester(cancelFocus),
                )
            }
        }
    }
}

@Composable
private fun TvPasswordSignInContent(
    serverUrl: String,
    mode: SignInAuthMode.Password,
    isSubmitting: Boolean,
    error: String?,
    dispatch: (AppEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val usernameFocus = remember { FocusRequester() }
    val passwordFocus = remember { FocusRequester() }
    var wasSubmitting by remember { mutableStateOf(false) }

    LaunchedEffect(serverUrl, mode.selectedUser?.id) {
        if (mode.username.isNotBlank()) {
            requestFocusWithRetry(passwordFocus)
        } else {
            requestFocusWithRetry(usernameFocus)
        }
    }

    LaunchedEffect(isSubmitting) {
        if (isSubmitting) {
            wasSubmitting = true
            return@LaunchedEffect
        }
        if (wasSubmitting) {
            wasSubmitting = false
            if (error != null) {
                if (mode.username.isNotBlank()) {
                    requestFocusWithRetry(passwordFocus)
                } else {
                    requestFocusWithRetry(usernameFocus)
                }
            }
        }
    }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(14.dp),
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
                    size = 44.dp,
                )
                Text(
                    text = selectedUser.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(2.dp))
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
                TvActionButton(
                    label =
                        stringResource(
                            if (isSubmitting) R.string.sign_in_submitting else R.string.sign_in_submit,
                        ),
                    onClick = onClick,
                    primary = true,
                    enabled = enabled,
                )
            },
            usernameFocusRequester = usernameFocus,
            passwordFocusRequester = passwordFocus,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
