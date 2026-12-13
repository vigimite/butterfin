package dev.butterfin.app.ui.tv

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import dev.butterfin.app.state.AppEvent
import dev.butterfin.app.state.ItemContextMenu
import dev.butterfin.app.ui.shared.AnchoredOverlayLayout
import dev.butterfin.app.ui.shared.ButterfinTheme
import dev.butterfin.app.ui.shared.MediaArtwork
import dev.butterfin.app.ui.shared.buildContextMenuActions
import dev.butterfin.app.ui.shared.itemSubtitleText
import dev.butterfin.app.ui.shared.requestFocusSafely
import android.view.KeyEvent as AndroidKeyEvent

private val MENU_SHEET_SHAPE = RoundedCornerShape(14.dp)
private val MENU_ROW_SHAPE = RoundedCornerShape(10.dp)
private val MENU_THUMBNAIL_SHAPE = RoundedCornerShape(6.dp)
private val MENU_ANCHOR_GAP = 14.dp
private val MENU_SAFE_MARGIN = 48.dp

internal class ConfirmKeyGuard {
    private var hasFreshDown: Boolean = false

    fun handle(keyEvent: KeyEvent): Boolean {
        if (!isConfirmKeyCode(keyEvent.nativeKeyEvent.keyCode)) {
            return false
        }
        return when (keyEvent.type) {
            KeyEventType.KeyDown -> {
                if (keyEvent.nativeKeyEvent.repeatCount == 0) {
                    hasFreshDown = true
                    false
                } else {
                    true
                }
            }

            KeyEventType.KeyUp -> {
                if (hasFreshDown) {
                    hasFreshDown = false
                    false
                } else {
                    true
                }
            }

            else -> {
                false
            }
        }
    }
}

internal class TvLongPressKeyHandler {
    private var suppressConfirmUp: Boolean = false

    fun handle(
        keyEvent: KeyEvent,
        enabled: Boolean = true,
        onLongPress: () -> Unit,
    ): Boolean {
        val native = keyEvent.nativeKeyEvent
        if (native.keyCode == AndroidKeyEvent.KEYCODE_MENU) {
            return when (keyEvent.type) {
                KeyEventType.KeyDown -> {
                    if (enabled && native.repeatCount == 0) {
                        onLongPress()
                    }
                    true
                }

                KeyEventType.KeyUp -> {
                    true
                }

                else -> {
                    false
                }
            }
        }
        if (!isConfirmKeyCode(native.keyCode)) {
            return false
        }
        return when (keyEvent.type) {
            KeyEventType.KeyDown -> {
                when (native.repeatCount) {
                    0 -> {
                        suppressConfirmUp = false
                        false
                    }

                    1 -> {
                        if (!enabled) {
                            false
                        } else {
                            suppressConfirmUp = true
                            onLongPress()
                            true
                        }
                    }

                    else -> {
                        suppressConfirmUp
                    }
                }
            }

            KeyEventType.KeyUp -> {
                if (suppressConfirmUp) {
                    suppressConfirmUp = false
                    true
                } else {
                    false
                }
            }

            else -> {
                false
            }
        }
    }
}

private fun isConfirmKeyCode(keyCode: Int): Boolean =
    when (keyCode) {
        AndroidKeyEvent.KEYCODE_DPAD_CENTER,
        AndroidKeyEvent.KEYCODE_ENTER,
        AndroidKeyEvent.KEYCODE_NUMPAD_ENTER,
        AndroidKeyEvent.KEYCODE_BUTTON_A,
        -> true

        else -> false
    }

@Composable
internal fun TvContextMenuOverlay(
    menu: ItemContextMenu,
    dispatch: (AppEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = ButterfinTheme.colors
    val actions = buildContextMenuActions(menu, dispatch)
    val firstOptionFocus = remember(menu.itemId) { FocusRequester() }
    val confirmKeyGuard = remember(menu.itemId) { ConfirmKeyGuard() }

    val rowShape = ClickableSurfaceDefaults.shape(shape = MENU_ROW_SHAPE)
    val rowColors =
        ClickableSurfaceDefaults.colors(
            containerColor = Color.Transparent,
            contentColor = Color.White,
            focusedContainerColor = colors.cardPlaceholder,
            focusedContentColor = Color.White,
        )
    val rowScale = ClickableSurfaceDefaults.scale(focusedScale = 1.0f)
    val focusedBorder =
        remember(colors.accent) {
            Border(BorderStroke(2.dp, colors.accent), shape = MENU_ROW_SHAPE)
        }
    val rowBorder = ClickableSurfaceDefaults.border(focusedBorder = focusedBorder)
    val rowGlow = ClickableSurfaceDefaults.glow()

    BackHandler { dispatch(AppEvent.DismissContextMenu) }

    LaunchedEffect(menu.itemId) {
        withFrameNanos {}
        firstOptionFocus.requestFocusSafely()
    }

    AnchoredOverlayLayout(
        anchorBounds = menu.anchorBounds,
        gap = MENU_ANCHOR_GAP,
        safeMargin = MENU_SAFE_MARGIN,
        preferVerticalPlacement = false,
        modifier =
            modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.36f))
                .onPreviewKeyEvent(confirmKeyGuard::handle),
    ) {
        Column(
            modifier =
                Modifier
                    .width(360.dp)
                    .heightIn(max = 460.dp)
                    .clip(MENU_SHEET_SHAPE)
                    .background(colors.railSurface.copy(alpha = 0.96f))
                    .border(1.dp, colors.subtleBorder.copy(alpha = 0.7f), MENU_SHEET_SHAPE)
                    .focusGroup()
                    .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val imageUrl = menu.imageUrl
                if (imageUrl != null) {
                    MediaArtwork(
                        url = imageUrl,
                        contentDescription = menu.title,
                        mediaKind = menu.kind,
                        compactPlaceholder = true,
                        crossfadeMs = 0,
                        modifier =
                            Modifier
                                .size(48.dp)
                                .clip(MENU_THUMBNAIL_SHAPE),
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = menu.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val subtitle = itemSubtitleText(menu.subtitle)
                    if (!subtitle.isNullOrBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.mutedText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            LazyColumn(
                contentPadding = PaddingValues(vertical = 2.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                itemsIndexed(
                    items = actions,
                    key = { _, action -> action.key },
                    contentType = { _, _ -> "menu-action" },
                ) { index, action ->
                    val isFirst = index == 0
                    val isLast = index == actions.lastIndex
                    Surface(
                        onClick = action.onSelect,
                        shape = rowShape,
                        colors = rowColors,
                        scale = rowScale,
                        border = rowBorder,
                        glow = rowGlow,
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .then(
                                    if (isFirst) {
                                        Modifier.focusRequester(firstOptionFocus)
                                    } else {
                                        Modifier
                                    },
                                ).focusProperties {
                                    left = FocusRequester.Cancel
                                    right = FocusRequester.Cancel
                                    if (isFirst) up = FocusRequester.Cancel
                                    if (isLast) down = FocusRequester.Cancel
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
                                imageVector = action.icon,
                                contentDescription = null,
                                tint = if (action.accented) colors.accent else Color.White,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = action.label,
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
}
