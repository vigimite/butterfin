package dev.butterfin.app.ui.mobile

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.butterfin.app.R
import dev.butterfin.app.ui.shared.ButterfinIcons
import dev.butterfin.app.ui.shared.ButterfinTheme
import dev.butterfin.app.ui.shared.PIN_KEYPAD_COLUMNS
import dev.butterfin.app.ui.shared.PIN_KEYPAD_KEYS
import dev.butterfin.app.ui.shared.PIN_KEYPAD_ROWS
import dev.butterfin.app.ui.shared.PIN_LENGTH
import dev.butterfin.app.ui.shared.PinDotsRow
import dev.butterfin.app.ui.shared.PinKey
import dev.butterfin.app.ui.shared.UserAvatar
import dev.butterfin.app.ui.shared.animatePinShake
import dev.butterfin.app.ui.shared.applyPinKey

private val MOBILE_PIN_KEY_SHAPE = RoundedCornerShape(12.dp)

internal const val MOBILE_PIN_SHEET_TEST_TAG = "mobile-pin-sheet"
internal const val MOBILE_PIN_DOTS_TEST_TAG = "mobile-pin-dots"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MobilePinSheet(
    title: String,
    subtitle: String?,
    onSubmitPin: (String) -> Unit,
    onDismiss: () -> Unit,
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
    val currentIsVerifying by rememberUpdatedState(isVerifying)
    val sheetState =
        rememberModalBottomSheetState(
            skipPartiallyExpanded = true,
            confirmValueChange = { target -> target != SheetValue.Hidden || !currentIsVerifying },
        )
    var digits by remember(stepKey) { mutableStateOf("") }
    val shakeOffset = remember { Animatable(0f) }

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

    val showError = error != null && digits.isEmpty()

    ModalBottomSheet(
        onDismissRequest = {
            if (!currentIsVerifying) {
                onDismiss()
            }
        },
        sheetState = sheetState,
        sheetGesturesEnabled = !isVerifying,
        properties = ModalBottomSheetProperties(shouldDismissOnBackPress = !isVerifying),
        containerColor = colors.railSurface,
        contentColor = Color.White,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .testTag(MOBILE_PIN_SHEET_TEST_TAG)
                    .navigationBarsPadding()
                    .padding(horizontal = 24.dp)
                    .padding(bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (!username.isNullOrBlank()) {
                UserAvatar(
                    avatarUrl = avatarUrl,
                    username = username,
                    size = 48.dp,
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
                errorColor = MaterialTheme.colorScheme.error,
                shakeOffsetProvider = { shakeOffset.value },
                testTag = MOBILE_PIN_DOTS_TEST_TAG,
            )

            Spacer(Modifier.height(10.dp))

            Box(
                modifier = Modifier.heightIn(min = 22.dp),
                contentAlignment = Alignment.Center,
            ) {
                when {
                    isVerifying -> {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CircularProgressIndicator(
                                color = colors.accent,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = stringResource(R.string.pin_verifying),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.accent,
                            )
                        }
                    }

                    showError -> {
                        Text(
                            text = error.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            val keypadAlpha = if (isVerifying) 0.55f else 1f
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .graphicsLayer { alpha = keypadAlpha },
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                for (row in 0 until PIN_KEYPAD_ROWS) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        for (col in 0 until PIN_KEYPAD_COLUMNS) {
                            val key = PIN_KEYPAD_KEYS[row * PIN_KEYPAD_COLUMNS + col]
                            Surface(
                                onClick = { handleKey(key) },
                                enabled = !isVerifying,
                                shape = MOBILE_PIN_KEY_SHAPE,
                                color = colors.cardPlaceholder.copy(alpha = 0.72f),
                                contentColor = Color.White,
                                border = BorderStroke(1.dp, colors.subtleBorder.copy(alpha = 0.65f)),
                                modifier =
                                    Modifier
                                        .weight(1f)
                                        .height(54.dp),
                            ) {
                                Box(
                                    modifier = Modifier.fillMaxSize(),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    MobilePinKeyContent(key = key)
                                }
                            }
                        }
                    }
                }
            }

            if (onForgotPin != null) {
                Spacer(Modifier.height(12.dp))
                TextButton(
                    onClick = onForgotPin,
                    enabled = !isVerifying,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(R.string.pin_forgot_action),
                        color = colors.accent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun MobilePinKeyContent(key: PinKey) {
    val colors = ButterfinTheme.colors
    when (key) {
        is PinKey.Digit -> {
            Text(
                text = key.value.toString(),
                style = MaterialTheme.typography.titleLarge,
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
                modifier = Modifier.size(20.dp),
            )
        }
    }
}
