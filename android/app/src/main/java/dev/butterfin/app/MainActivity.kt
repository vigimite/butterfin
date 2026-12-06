package dev.butterfin.app

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.app.UiModeManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Rect
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.util.Rational
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.WindowInsets
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.butterfin.app.state.ButterfinViewModel
import dev.butterfin.app.ui.mobile.MobileRoot
import dev.butterfin.app.ui.player.DEFAULT_SEEK_BACK_SECONDS
import dev.butterfin.app.ui.player.DEFAULT_SEEK_FORWARD_SECONDS
import dev.butterfin.app.ui.shared.ButterfinTheme
import dev.butterfin.app.ui.shared.butterfinColors
import dev.butterfin.app.ui.tv.IdleTracker
import dev.butterfin.app.ui.tv.TvRoot
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

private const val TAG = "MainActivity"
private const val ACTION_PIP_CONTROL = "dev.butterfin.app.action.PIP_CONTROL"
private const val EXTRA_PIP_ACTION = "dev.butterfin.app.extra.PIP_ACTION"
private const val PIP_MIN_ASPECT_NUM = 100
private const val PIP_MIN_ASPECT_DEN = 239
private const val PIP_MAX_ASPECT_NUM = 239
private const val PIP_MAX_ASPECT_DEN = 100
private const val PIP_MIN_ASPECT_DOUBLE = PIP_MIN_ASPECT_NUM.toDouble() / PIP_MIN_ASPECT_DEN.toDouble()
private const val PIP_MAX_ASPECT_DOUBLE = PIP_MAX_ASPECT_NUM.toDouble() / PIP_MAX_ASPECT_DEN.toDouble()

enum class PipAction {
    SeekBack,
    TogglePlayPause,
    SeekForward,
}

@Immutable
data class PlayerPipState(
    val inPlayer: Boolean = false,
    val isPlaying: Boolean = false,
    val videoWidth: Int = 0,
    val videoHeight: Int = 0,
    val pixelWidthHeightRatio: Float = 1f,
    val seekBackSeconds: Int = DEFAULT_SEEK_BACK_SECONDS,
    val seekForwardSeconds: Int = DEFAULT_SEEK_FORWARD_SECONDS,
)

internal fun isPipEligible(
    isTv: Boolean,
    pipState: PlayerPipState,
): Boolean = !isTv && pipState.inPlayer && pipState.isPlaying

internal fun computePipAspectRatio(
    width: Int,
    height: Int,
    pixelWidthHeightRatio: Float = 1f,
): Rational {
    if (width <= 0 || height <= 0 || !pixelWidthHeightRatio.isFinite() || pixelWidthHeightRatio <= 0f) {
        return Rational(16, 9)
    }
    val rawRatio = (width.toDouble() * pixelWidthHeightRatio.toDouble()) / height.toDouble()
    if (!rawRatio.isFinite() || rawRatio <= 0.0) {
        return Rational(16, 9)
    }
    return when {
        rawRatio <= PIP_MIN_ASPECT_DOUBLE -> Rational(PIP_MIN_ASPECT_NUM, PIP_MIN_ASPECT_DEN)
        rawRatio >= PIP_MAX_ASPECT_DOUBLE -> Rational(PIP_MAX_ASPECT_NUM, PIP_MAX_ASPECT_DEN)
        pixelWidthHeightRatio == 1f -> Rational(width, height)
        else -> {
            val adjustedWidth = (width.toDouble() * pixelWidthHeightRatio.toDouble())
                .roundToInt()
                .coerceAtLeast(1)
            val adjustedRatio = adjustedWidth.toDouble() / height.toDouble()
            when {
                adjustedRatio <= PIP_MIN_ASPECT_DOUBLE -> Rational(PIP_MIN_ASPECT_NUM, PIP_MIN_ASPECT_DEN)
                adjustedRatio >= PIP_MAX_ASPECT_DOUBLE -> Rational(PIP_MAX_ASPECT_NUM, PIP_MAX_ASPECT_DEN)
                else -> Rational(adjustedWidth, height)
            }
        }
    }
}

internal class TvBackPressHandler(
    private val longPressTimeoutMs: Long,
    private val scheduleTimeout: (Long, Runnable) -> Unit,
    private val cancelTimeout: (Runnable) -> Unit,
    private val onShortBackPress: () -> Unit,
    private val onLongBackPress: () -> Unit,
) {
    private var isTracking = false
    private var longPressTriggered = false

    private val timeoutRunnable = Runnable {
        if (!isTracking || longPressTriggered) return@Runnable
        longPressTriggered = true
        onLongBackPress()
    }

    fun handle(event: KeyEvent): Boolean {
        if (event.keyCode != KeyEvent.KEYCODE_BACK) return false
        return when (event.action) {
            KeyEvent.ACTION_DOWN -> {
                if (event.repeatCount == 0) {
                    cancelTimeout(timeoutRunnable)
                    isTracking = true
                    longPressTriggered = false
                    scheduleTimeout(longPressTimeoutMs, timeoutRunnable)
                } else if (isTracking && !longPressTriggered && event.isLongPress) {
                    cancelTimeout(timeoutRunnable)
                    longPressTriggered = true
                    onLongBackPress()
                }
                true
            }

            KeyEvent.ACTION_UP -> {
                cancelTimeout(timeoutRunnable)
                if (!isTracking) return false
                val wasLongPress = longPressTriggered
                isTracking = false
                longPressTriggered = false
                if (!wasLongPress && !event.isCanceled) {
                    onShortBackPress()
                }
                true
            }

            else -> false
        }
    }

    fun cancel() {
        cancelTimeout(timeoutRunnable)
        isTracking = false
        longPressTriggered = false
    }
}

class MainActivity : ComponentActivity() {
    private var backPressHandler: TvBackPressHandler? = null
    private var idleTracker: IdleTracker? = null
    private var showExitDialog by mutableStateOf(false)
    private var isExiting = false
    private var isTv = false
    private var supportsPip = false
    private var pipState = PlayerPipState()
    private var isInPipMode by mutableStateOf(false)
    private var isEnteringPip = false
    private var pipReceiverRegistered = false
    private var pipActionHandler: ((PipAction) -> Unit)? = null
    private var pipDismissHandler: (() -> Unit)? = null

    private val pipActionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != ACTION_PIP_CONTROL) return
            val actionName = intent.getStringExtra(EXTRA_PIP_ACTION) ?: return
            val action = PipAction.entries.firstOrNull { it.name == actionName } ?: return
            pipActionHandler?.invoke(action)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val uiModeManager = getSystemService(UiModeManager::class.java)
        isTv = uiModeManager?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
        supportsPip = !isTv && packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
        isInPipMode = !isTv && isInPictureInPictureMode
        if (isInPipMode) {
            registerPipActionReceiver()
        }
        if (!isTv) {
            enableEdgeToEdge()
        } else {
            val mainHandler = Handler(Looper.getMainLooper())
            idleTracker = IdleTracker()
            backPressHandler = TvBackPressHandler(
                longPressTimeoutMs = ViewConfiguration.getLongPressTimeout().toLong(),
                scheduleTimeout = { delay, runnable -> mainHandler.postDelayed(runnable, delay) },
                cancelTimeout = { runnable -> mainHandler.removeCallbacks(runnable) },
                onShortBackPress = { onBackPressedDispatcher.onBackPressed() },
                onLongBackPress = {
                    if (!isExiting) {
                        showExitDialog = true
                    }
                },
            )
        }

        setContent {
            val vm: ButterfinViewModel = viewModel()
            LaunchedEffect(isTv) {
                vm.bootstrap(isTv)
            }
            val state by vm.state.collectAsStateWithLifecycle()

            ButterfinTheme(colors = butterfinColors(state.settings.accent)) {
                if (isTv) {
                    TvRoot(
                        state = state,
                        dispatch = vm::dispatch,
                        idleTracker = idleTracker,
                        loadIdleBackdrops = vm::loadIdleBackdrops,
                        showExitDialog = showExitDialog,
                        onDismissExitDialog = {
                            if (!isExiting) {
                                showExitDialog = false
                            }
                        },
                        onConfirmExit = { stopped ->
                            if (!isExiting) {
                                isExiting = true
                                lifecycleScope.launch {
                                    try {
                                        if (stopped != null) {
                                            vm.reportPlaybackStoppedForExit(stopped)
                                        }
                                    } finally {
                                        finish()
                                    }
                                }
                            }
                        },
                    )
                } else {
                    MobileRoot(
                        state = state,
                        dispatch = vm::dispatch,
                        isInPictureInPictureMode = isInPipMode,
                        shouldSuppressAutoPauseOnStop = ::shouldSuppressAutoPauseOnStop,
                        onPipStateChanged = ::updatePipState,
                        onRegisterPipHandlers = ::registerPipHandlers,
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        isEnteringPip = false
        idleTracker?.recordInteraction()
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (
            Build.VERSION.SDK_INT < Build.VERSION_CODES.S &&
            supportsPip &&
            isPipEligible(isTv = isTv, pipState = pipState)
        ) {
            try {
                val entered = enterPictureInPictureMode(
                    buildPictureInPictureParams(pipState, autoEnter = false),
                )
                if (entered) {
                    isEnteringPip = true
                }
            } catch (e: IllegalStateException) {
                Log.w(TAG, "Unable to enter picture-in-picture mode", e)
            } catch (e: UnsupportedOperationException) {
                Log.w(TAG, "Picture-in-picture unsupported", e)
            }
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration,
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        isEnteringPip = false
        isInPipMode = isInPictureInPictureMode
        if (isInPictureInPictureMode) {
            registerPipActionReceiver()
        } else {
            unregisterPipActionReceiver()
            if (!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                pipDismissHandler?.invoke()
            } else {
                syncPipParams()
            }
        }
    }

    private fun shouldSuppressAutoPauseOnStop(): Boolean = isEnteringPip

    private fun registerPipHandlers(
        actionHandler: ((PipAction) -> Unit)?,
        dismissHandler: (() -> Unit)?,
    ) {
        pipActionHandler = actionHandler
        pipDismissHandler = dismissHandler
    }

    private fun updatePipState(nextState: PlayerPipState) {
        if (isTv || !supportsPip) return
        if (pipState == nextState) return
        pipState = nextState
        syncPipParams()
    }

    private fun syncPipParams() {
        if (isTv || !supportsPip || isFinishing || isDestroyed) return
        try {
            when {
                isPipEligible(isTv = false, pipState = pipState) -> {
                    setPictureInPictureParams(buildPictureInPictureParams(pipState, autoEnter = true))
                }

                isInPipMode && pipState.inPlayer -> {
                    setPictureInPictureParams(buildPictureInPictureParams(pipState, autoEnter = false))
                }

                isInPipMode || Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
                    val builder = PictureInPictureParams.Builder()
                        .setActions(emptyList())
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        builder.setAutoEnterEnabled(false)
                    }
                    setPictureInPictureParams(builder.build())
                }
            }
        } catch (e: IllegalStateException) {
            Log.w(TAG, "Unable to update picture-in-picture parameters", e)
        } catch (e: UnsupportedOperationException) {
            Log.w(TAG, "Picture-in-picture unsupported", e)
        }
    }

    private fun buildPictureInPictureParams(
        state: PlayerPipState,
        autoEnter: Boolean,
    ): PictureInPictureParams {
        val builder = PictureInPictureParams.Builder()
            .setAspectRatio(
                computePipAspectRatio(
                    width = state.videoWidth,
                    height = state.videoHeight,
                    pixelWidthHeightRatio = state.pixelWidthHeightRatio,
                ),
            )
            .setActions(buildPipRemoteActions(state))
        val sourceRect = Rect()
        if (window.decorView.getGlobalVisibleRect(sourceRect) && !sourceRect.isEmpty) {
            builder.setSourceRectHint(sourceRect)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setAutoEnterEnabled(autoEnter)
            builder.setSeamlessResizeEnabled(true)
        }
        return builder.build()
    }

    private fun buildPipRemoteActions(state: PlayerPipState): List<RemoteAction> {
        val backLabel = getString(R.string.player_seek_back, state.seekBackSeconds)
        val playPauseLabel = getString(
            if (state.isPlaying) R.string.action_pause else R.string.action_play,
        )
        val playPauseIcon = if (state.isPlaying) {
            R.drawable.ic_pip_pause
        } else {
            R.drawable.ic_pip_play
        }
        val forwardLabel = getString(R.string.player_seek_forward, state.seekForwardSeconds)
        return listOf(
            buildPipRemoteAction(
                action = PipAction.SeekBack,
                iconRes = R.drawable.ic_pip_seek_back,
                label = backLabel,
            ),
            buildPipRemoteAction(
                action = PipAction.TogglePlayPause,
                iconRes = playPauseIcon,
                label = playPauseLabel,
            ),
            buildPipRemoteAction(
                action = PipAction.SeekForward,
                iconRes = R.drawable.ic_pip_seek_forward,
                label = forwardLabel,
            ),
        )
    }

    private fun buildPipRemoteAction(
        action: PipAction,
        iconRes: Int,
        label: String,
    ): RemoteAction {
        val intent = Intent(ACTION_PIP_CONTROL)
            .setPackage(packageName)
            .putExtra(EXTRA_PIP_ACTION, action.name)
        val pendingIntent = PendingIntent.getBroadcast(
            this,
            action.ordinal,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return RemoteAction(
            Icon.createWithResource(this, iconRes),
            label,
            label,
            pendingIntent,
        )
    }

    private fun registerPipActionReceiver() {
        if (pipReceiverRegistered || isTv) return
        ContextCompat.registerReceiver(
            this,
            pipActionReceiver,
            IntentFilter(ACTION_PIP_CONTROL),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        pipReceiverRegistered = true
    }

    private fun unregisterPipActionReceiver() {
        if (!pipReceiverRegistered) return
        pipReceiverRegistered = false
        try {
            unregisterReceiver(pipActionReceiver)
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "PiP action receiver already unregistered", e)
        }
    }

    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (isExiting) return true
        val tracker = idleTracker
        if (tracker != null && tracker.onKeyEvent(event)) {
            backPressHandler?.cancel()
            return true
        }
        val handler = backPressHandler
        if (handler != null && event.keyCode == KeyEvent.KEYCODE_BACK) {
            if (isImeVisible()) {
                handler.cancel()
                return super.dispatchKeyEvent(event)
            }
            if (handler.handle(event)) return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (isExiting) return true
        val tracker = idleTracker
        if (tracker != null && tracker.onTouchEvent(ev)) {
            return true
        }
        return super.dispatchTouchEvent(ev)
    }

    override fun dispatchGenericMotionEvent(ev: MotionEvent): Boolean {
        if (isExiting) return true
        val tracker = idleTracker
        if (tracker != null && tracker.onGenericMotionEvent(ev)) {
            return true
        }
        return super.dispatchGenericMotionEvent(ev)
    }

    private fun isImeVisible(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            window.decorView.rootWindowInsets?.isVisible(WindowInsets.Type.ime()) == true

    override fun onPause() {
        backPressHandler?.cancel()
        idleTracker?.clearPendingWakeConsumption()
        idleTracker?.dismiss()
        super.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        if (hasFocus) {
            idleTracker?.recordInteraction()
        } else {
            backPressHandler?.cancel()
            idleTracker?.clearPendingWakeConsumption()
        }
        super.onWindowFocusChanged(hasFocus)
    }

    override fun onDestroy() {
        unregisterPipActionReceiver()
        pipActionHandler = null
        pipDismissHandler = null
        backPressHandler?.cancel()
        idleTracker?.clearPendingWakeConsumption()
        super.onDestroy()
    }
}
