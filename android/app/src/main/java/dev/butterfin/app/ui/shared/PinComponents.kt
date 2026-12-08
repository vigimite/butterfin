package dev.butterfin.app.ui.shared

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.butterfin.app.R

internal const val PIN_LENGTH = 4
internal const val PIN_KEYPAD_COLUMNS = 3
internal const val PIN_KEYPAD_ROWS = 4
internal const val PIN_ZERO_KEY_INDEX = 10

private val PIN_SHAKE_TARGETS_DP = listOf(-14f, 14f, -10f, 10f, -5f, 5f, 0f)

internal sealed interface PinKey {
    data class Digit(
        val value: Char,
    ) : PinKey

    data object Clear : PinKey

    data object Backspace : PinKey
}

internal val PIN_KEYPAD_KEYS: List<PinKey> =
    listOf(
        PinKey.Digit('1'),
        PinKey.Digit('2'),
        PinKey.Digit('3'),
        PinKey.Digit('4'),
        PinKey.Digit('5'),
        PinKey.Digit('6'),
        PinKey.Digit('7'),
        PinKey.Digit('8'),
        PinKey.Digit('9'),
        PinKey.Clear,
        PinKey.Digit('0'),
        PinKey.Backspace,
    )

internal fun applyPinKey(
    currentDigits: String,
    key: PinKey,
    maxLength: Int = PIN_LENGTH,
): String =
    when (key) {
        is PinKey.Digit -> {
            if (currentDigits.length < maxLength) {
                currentDigits + key.value
            } else {
                currentDigits
            }
        }

        PinKey.Clear -> {
            ""
        }

        PinKey.Backspace -> {
            if (currentDigits.isNotEmpty()) {
                currentDigits.dropLast(1)
            } else {
                currentDigits
            }
        }
    }

internal suspend fun Animatable<Float, AnimationVector1D>.animatePinShake(density: Density) {
    snapTo(0f)
    for (targetDp in PIN_SHAKE_TARGETS_DP) {
        val targetPx = with(density) { targetDp.dp.toPx() }
        animateTo(targetPx, animationSpec = tween(durationMillis = 36))
    }
}

@Composable
internal fun PinDotsRow(
    enteredCount: Int,
    hasError: Boolean,
    errorColor: Color,
    shakeOffsetProvider: () -> Float,
    testTag: String,
) {
    val colors = ButterfinTheme.colors
    val progressDescription = pluralStringResource(R.plurals.pin_dots_progress, PIN_LENGTH, enteredCount, PIN_LENGTH)
    Row(
        modifier =
            Modifier
                .testTag(testTag)
                .semantics { contentDescription = progressDescription }
                .graphicsLayer { translationX = shakeOffsetProvider() },
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (index in 0 until PIN_LENGTH) {
            val filled = index < enteredCount
            val borderColor =
                when {
                    hasError -> errorColor
                    filled -> colors.accent
                    else -> colors.subtleBorder
                }
            Box(
                modifier =
                    Modifier
                        .size(16.dp)
                        .clip(CircleShape)
                        .background(if (filled) colors.accent else Color.Transparent)
                        .border(1.5.dp, borderColor, CircleShape),
            )
        }
    }
}
