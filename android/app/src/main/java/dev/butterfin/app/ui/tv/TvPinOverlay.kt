package dev.butterfin.app.ui.tv

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import dev.butterfin.app.R
import dev.butterfin.app.ui.shared.ButterfinIcons
import dev.butterfin.app.ui.shared.ButterfinTheme
import dev.butterfin.app.ui.shared.PIN_KEYPAD_COLUMNS
import dev.butterfin.app.ui.shared.PIN_KEYPAD_KEYS
import dev.butterfin.app.ui.shared.PIN_KEYPAD_ROWS
import dev.butterfin.app.ui.shared.PIN_LENGTH
import dev.butterfin.app.ui.shared.PIN_ZERO_KEY_INDEX
import dev.butterfin.app.ui.shared.PinDotsRow
import dev.butterfin.app.ui.shared.PinKey
import dev.butterfin.app.ui.shared.UserAvatar
import dev.butterfin.app.ui.shared.animatePinShake
import dev.butterfin.app.ui.shared.applyPinKey
import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.material3.MaterialTheme as M3MaterialTheme

private val TV_PIN_SHEET_SHAPE = RoundedCornerShape(16.dp)
private val TV_PIN_KEY_SHAPE = RoundedCornerShape(12.dp)
private val TV_PIN_ACTION_SHAPE = RoundedCornerShape(10.dp)

internal const val TV_PIN_OVERLAY_TEST_TAG = "tv-pin-overlay"
internal const val TV_PIN_DOTS_TEST_TAG = "tv-pin-dots"

internal fun mapHardwarePinKey(keyCode: Int): PinKey? =
    when (keyCode) {
        AndroidKeyEvent.KEYCODE_0, AndroidKeyEvent.KEYCODE_NUMPAD_0 -> PinKey.Digit('0')
        AndroidKeyEvent.KEYCODE_1, AndroidKeyEvent.KEYCODE_NUMPAD_1 -> PinKey.Digit('1')
        AndroidKeyEvent.KEYCODE_2, AndroidKeyEvent.KEYCODE_NUMPAD_2 -> PinKey.Digit('2')
        AndroidKeyEvent.KEYCODE_3, AndroidKeyEvent.KEYCODE_NUMPAD_3 -> PinKey.Digit('3')
        AndroidKeyEvent.KEYCODE_4, AndroidKeyEvent.KEYCODE_NUMPAD_4 -> PinKey.Digit('4')
        AndroidKeyEvent.KEYCODE_5, AndroidKeyEvent.KEYCODE_NUMPAD_5 -> PinKey.Digit('5')
        AndroidKeyEvent.KEYCODE_6, AndroidKeyEvent.KEYCODE_NUMPAD_6 -> PinKey.Digit('6')
        AndroidKeyEvent.KEYCODE_7, AndroidKeyEvent.KEYCODE_NUMPAD_7 -> PinKey.Digit('7')
        AndroidKeyEvent.KEYCODE_8, AndroidKeyEvent.KEYCODE_NUMPAD_8 -> PinKey.Digit('8')
        AndroidKeyEvent.KEYCODE_9, AndroidKeyEvent.KEYCODE_NUMPAD_9 -> PinKey.Digit('9')
        AndroidKeyEvent.KEYCODE_DEL, AndroidKeyEvent.KEYCODE_FORWARD_DEL -> PinKey.Backspace
        else -> null
    }

@Composable
internal fun TvPinOverlay(
    title: String,
    subtitle: String?,
    onSubmitPin: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    username: String? = null,
    avatarUrl: String? = null,
    isVerifying: Boolean = false,
    error: String? = null,
    errorNonce: Int = 0,
    stepKey: Any = Unit,
    onForgotPin: (() -> Unit)? = null,
) {
    val colors = ButterfinTheme.colors
    val density = LocalDensity.current
    var digits by remember(stepKey) { mutableStateOf("") }
    val shakeOffset = remember { Animatable(0f) }
    val confirmKeyGuard = remember { ConfirmKeyGuard() }
    val keyRequesters = remember { List(PIN_KEYPAD_KEYS.size) { FocusRequester() } }
    val forgotPinFocus = remember { FocusRequester() }

    val handleKey: (PinKey) -> Unit = { key ->
        if (!isVerifying) {
            val next = applyPinKey(digits, key)
            if (next != digits) {
                digits = next
                if (key is PinKey.Digit && next.length == PIN_LENGTH) {
                    onSubmitPin(next)
                }
            }
        }
    }

    LaunchedEffect(errorNonce) {
        if (errorNonce > 0) {
            digits = ""
            shakeOffset.animatePinShake(density)
        }
    }

    LaunchedEffect(stepKey) {
        requestFocusWithRetry(keyRequesters[0])
    }

    BackHandler(enabled = true) {
        if (!isVerifying) {
            onDismiss()
        }
    }

    val keyShape = ClickableSurfaceDefaults.shape(shape = TV_PIN_KEY_SHAPE)
    val keyColors =
        ClickableSurfaceDefaults.colors(
            containerColor = colors.cardPlaceholder.copy(alpha = 0.72f),
            contentColor = Color.White,
            focusedContainerColor = colors.accent.copy(alpha = 0.28f),
            focusedContentColor = Color.White,
        )
    val keyScale = ClickableSurfaceDefaults.scale(focusedScale = 1.05f)
    val restingKeyBorder =
        remember(colors.subtleBorder) {
            Border(BorderStroke(1.dp, colors.subtleBorder.copy(alpha = 0.65f)), shape = TV_PIN_KEY_SHAPE)
        }
    val focusedKeyBorder =
        remember(colors.accent) {
            Border(BorderStroke(2.dp, colors.accent), shape = TV_PIN_KEY_SHAPE)
        }
    val keyBorder =
        ClickableSurfaceDefaults.border(
            border = restingKeyBorder,
            focusedBorder = focusedKeyBorder,
        )
    val keyGlow = ClickableSurfaceDefaults.glow()

    val actionShape = ClickableSurfaceDefaults.shape(shape = TV_PIN_ACTION_SHAPE)
    val actionColors =
        ClickableSurfaceDefaults.colors(
            containerColor = Color.Transparent,
            contentColor = colors.mutedText,
            focusedContainerColor = colors.cardPlaceholder,
            focusedContentColor = Color.White,
        )
    val actionScale = ClickableSurfaceDefaults.scale(focusedScale = 1.0f)
    val focusedActionBorder =
        remember(colors.accent) {
            Border(BorderStroke(2.dp, colors.accent), shape = TV_PIN_ACTION_SHAPE)
        }
    val actionBorder = ClickableSurfaceDefaults.border(focusedBorder = focusedActionBorder)
    val actionGlow = ClickableSurfaceDefaults.glow()

    val hasForgotAction = onForgotPin != null
    val keyFocusModifiers =
        remember(keyRequesters, forgotPinFocus, hasForgotAction) {
            List(PIN_KEYPAD_KEYS.size) { index ->
                val row = index / PIN_KEYPAD_COLUMNS
                val col = index % PIN_KEYPAD_COLUMNS
                Modifier
                    .focusRequester(keyRequesters[index])
                    .focusProperties {
                        up =
                            if (row > 0) {
                                keyRequesters[(row - 1) * PIN_KEYPAD_COLUMNS + col]
                            } else {
                                FocusRequester.Cancel
                            }
                        down =
                            if (row < PIN_KEYPAD_ROWS - 1) {
                                keyRequesters[(row + 1) * PIN_KEYPAD_COLUMNS + col]
                            } else if (hasForgotAction) {
                                forgotPinFocus
                            } else {
                                FocusRequester.Cancel
                            }
                        left =
                            if (col > 0) {
                                keyRequesters[row * PIN_KEYPAD_COLUMNS + (col - 1)]
                            } else {
                                FocusRequester.Cancel
                            }
                        right =
                            if (col < PIN_KEYPAD_COLUMNS - 1) {
                                keyRequesters[row * PIN_KEYPAD_COLUMNS + (col + 1)]
                            } else {
                                FocusRequester.Cancel
                            }
                    }
            }
        }

    val showError = error != null && digits.isEmpty()
    val keypadAlpha = if (isVerifying) 0.55f else 1f

    Box(
        modifier =
            modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.72f))
                .onPreviewKeyEvent { keyEvent ->
                    if (confirmKeyGuard.handle(keyEvent)) {
                        return@onPreviewKeyEvent true
                    }
                    val mapped = mapHardwarePinKey(keyEvent.nativeKeyEvent.keyCode) ?: return@onPreviewKeyEvent false
                    when (keyEvent.type) {
                        KeyEventType.KeyDown -> {
                            if (keyEvent.nativeKeyEvent.repeatCount == 0) {
                                handleKey(mapped)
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
                },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier =
                Modifier
                    .width(388.dp)
                    .testTag(TV_PIN_OVERLAY_TEST_TAG)
                    .clip(TV_PIN_SHEET_SHAPE)
                    .background(colors.railSurface.copy(alpha = 0.97f))
                    .border(1.dp, colors.subtleBorder.copy(alpha = 0.75f), TV_PIN_SHEET_SHAPE)
                    .focusGroup()
                    .padding(horizontal = 24.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (!username.isNullOrBlank()) {
                UserAvatar(
                    avatarUrl = avatarUrl,
                    username = username,
                    size = 52.dp,
                    highlighted = true,
                )
                Spacer(Modifier.height(10.dp))
            }

            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )

            if (!subtitle.isNullOrBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.mutedText,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
            }

            Spacer(Modifier.height(18.dp))

            PinDotsRow(
                enteredCount = digits.length,
                hasError = showError,
                errorColor = M3MaterialTheme.colorScheme.error,
                shakeOffsetProvider = { shakeOffset.value },
                testTag = TV_PIN_DOTS_TEST_TAG,
            )

            Spacer(Modifier.height(10.dp))

            Box(
                modifier = Modifier.heightIn(min = 20.dp),
                contentAlignment = Alignment.Center,
            ) {
                when {
                    isVerifying -> {
                        Text(
                            text = stringResource(R.string.pin_verifying),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.accent,
                            maxLines = 1,
                        )
                    }

                    showError -> {
                        Text(
                            text = error.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = M3MaterialTheme.colorScheme.error,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                for (row in 0 until PIN_KEYPAD_ROWS) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        for (col in 0 until PIN_KEYPAD_COLUMNS) {
                            val index = row * PIN_KEYPAD_COLUMNS + col
                            val key = PIN_KEYPAD_KEYS[index]
                            Surface(
                                onClick = { handleKey(key) },
                                shape = keyShape,
                                colors = keyColors,
                                scale = keyScale,
                                border = keyBorder,
                                glow = keyGlow,
                                modifier =
                                    Modifier
                                        .weight(1f)
                                        .height(50.dp)
                                        .then(keyFocusModifiers[index]),
                            ) {
                                Box(
                                    modifier =
                                        Modifier
                                            .fillMaxSize()
                                            .graphicsLayer { alpha = keypadAlpha },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    TvPinKeyContent(key = key)
                                }
                            }
                        }
                    }
                }
            }

            if (onForgotPin != null) {
                Spacer(Modifier.height(14.dp))
                Surface(
                    onClick = {
                        if (!isVerifying) {
                            onForgotPin()
                        }
                    },
                    shape = actionShape,
                    colors = actionColors,
                    scale = actionScale,
                    border = actionBorder,
                    glow = actionGlow,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .focusRequester(forgotPinFocus)
                            .focusProperties {
                                up = keyRequesters[PIN_ZERO_KEY_INDEX]
                                down = FocusRequester.Cancel
                                left = FocusRequester.Cancel
                                right = FocusRequester.Cancel
                            },
                ) {
                    Text(
                        text = stringResource(R.string.pin_forgot_action),
                        style = MaterialTheme.typography.labelLarge,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .graphicsLayer { alpha = keypadAlpha }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                    )
                }
            }
        }
    }
}

@Composable
internal fun TvPinKeyContent(
    key: PinKey,
    digitStyle: TextStyle = MaterialTheme.typography.titleLarge,
    backspaceIconSize: Dp = 20.dp,
) {
    val colors = ButterfinTheme.colors
    when (key) {
        is PinKey.Digit -> {
            Text(
                text = key.value.toString(),
                style = digitStyle,
                color = Color.White,
                maxLines = 1,
            )
        }

        PinKey.Clear -> {
            Text(
                text = stringResource(R.string.pin_key_clear),
                style = MaterialTheme.typography.labelLarge,
                color = colors.mutedText,
                maxLines = 1,
            )
        }

        PinKey.Backspace -> {
            Icon(
                imageVector = ButterfinIcons.Backspace,
                contentDescription = stringResource(R.string.pin_key_backspace),
                tint = Color.White,
                modifier = Modifier.size(backspaceIconSize),
            )
        }
    }
}
