package dev.butterfin.app.ui.player

import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.ContentFrame
import androidx.media3.ui.compose.SURFACE_TYPE_SURFACE_VIEW
import androidx.tv.material3.Button as TvButton
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.Text as TvText
import dev.butterfin.app.state.AppEvent
import dev.butterfin.app.ui.shared.ButterfinTheme
import dev.butterfin.app.ui.shared.requestFocusSafely
import uniffi.butterfin_core.PlaybackPlan

private const val MS_PER_SECOND = 1_000L
private const val SECONDS_PER_MINUTE = 60L
private const val SECONDS_PER_HOUR = 3_600L

@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(
    plan: PlaybackPlan,
    isTv: Boolean,
    dispatch: (AppEvent) -> Unit,
) {
    val controller = rememberPlayerController(
        plan = plan,
        isTv = isTv,
        dispatch = dispatch,
    )
    val hudState = controller.hudState
    val accentColor = ButterfinTheme.colors.accent
    val playPauseFocus = remember { FocusRequester() }

    BackHandler {
        controller.finish()
    }

    LaunchedEffect(hudState.showHud, isTv) {
        if (hudState.showHud && isTv) {
            playPauseFocus.requestFocusSafely()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onPreviewKeyEvent(controller::handleKeyEvent)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) {
                controller.toggleHudVisibility()
            },
    ) {
        ContentFrame(
            player = controller.player,
            modifier = Modifier.fillMaxSize(),
            surfaceType = SURFACE_TYPE_SURFACE_VIEW,
            contentScale = ContentScale.Fit,
        )

        if (hudState.isBuffering && hudState.playbackError == null) {
            CircularProgressIndicator(
                modifier = Modifier.align(Alignment.Center),
                color = accentColor,
            )
        }

        val playbackError = hudState.playbackError
        if (playbackError != null) {
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .background(Color.Black.copy(alpha = 0.8f))
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "Playback failed",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.error,
                )
                Text(
                    text = playbackError,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White,
                )
            }
        }

        if (hudState.showHud) {
            PlayerHud(
                plan = plan,
                hudState = hudState,
                isTv = isTv,
                playPauseFocus = playPauseFocus,
                onBack = controller::finish,
                onSeekBack = { controller.seekBy(SEEK_BACK_MS) },
                onTogglePlayPause = controller::togglePlayPause,
                onSeekForward = { controller.seekBy(SEEK_FORWARD_MS) },
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }
}

@Composable
private fun PlayerHud(
    plan: PlaybackPlan,
    hudState: PlayerHudState,
    isTv: Boolean,
    playPauseFocus: FocusRequester,
    onBack: () -> Unit,
    onSeekBack: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeekForward: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val horizontalPad = if (isTv) 56.dp else 20.dp
    val bottomPad = if (isTv) 40.dp else 28.dp
    val fraction = if (hudState.durationMs > 0L) {
        (hudState.positionMs.toFloat() / hudState.durationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.88f)),
                ),
            )
            .padding(
                start = horizontalPad,
                end = horizontalPad,
                top = 48.dp,
                bottom = bottomPad,
            ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = plan.title,
                    style = if (isTv) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleMedium,
                    color = Color.White,
                )
                val subtitle = plan.subtitle
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.78f),
                    )
                }
            }
            Text(
                text = "${plan.methodLabel} · ${formatDuration(hudState.positionMs)} / ${formatDuration(hudState.durationMs)}",
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.8f),
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
                .background(Color.White.copy(alpha = 0.28f)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction)
                    .height(4.dp)
                    .background(ButterfinTheme.colors.accent),
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PlayerControlButton(
                label = "Back",
                isTv = isTv,
                onClick = onBack,
            )
            PlayerControlButton(
                label = "-10s",
                isTv = isTv,
                onClick = onSeekBack,
            )
            PlayerControlButton(
                label = if (hudState.isPlaying) "Pause" else "Play",
                isTv = isTv,
                onClick = onTogglePlayPause,
                modifier = Modifier.focusRequester(playPauseFocus),
            )
            PlayerControlButton(
                label = "+30s",
                isTv = isTv,
                onClick = onSeekForward,
            )
        }
    }
}

@Composable
private fun PlayerControlButton(
    label: String,
    isTv: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (isTv) {
        TvButton(
            onClick = onClick,
            glow = ButtonDefaults.glow(),
            modifier = modifier,
        ) {
            TvText(label)
        }
    } else {
        Button(
            onClick = onClick,
            modifier = modifier,
        ) {
            Text(label)
        }
    }
}

private fun formatDuration(ms: Long): String {
    val totalSeconds = (ms / MS_PER_SECOND).coerceAtLeast(0L)
    val hours = totalSeconds / SECONDS_PER_HOUR
    val minutes = (totalSeconds % SECONDS_PER_HOUR) / SECONDS_PER_MINUTE
    val seconds = totalSeconds % SECONDS_PER_MINUTE
    val sec = seconds.toString().padStart(2, '0')
    return if (hours > 0L) {
        val min = minutes.toString().padStart(2, '0')
        "$hours:$min:$sec"
    } else {
        "$minutes:$sec"
    }
}
