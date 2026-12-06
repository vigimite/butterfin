package dev.butterfin.app

import android.annotation.SuppressLint
import android.app.UiModeManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.WindowInsets
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.butterfin.app.state.ButterfinViewModel
import dev.butterfin.app.ui.mobile.MobileRoot
import dev.butterfin.app.ui.shared.ButterfinTheme
import dev.butterfin.app.ui.shared.butterfinColors
import dev.butterfin.app.ui.tv.IdleTracker
import dev.butterfin.app.ui.tv.TvRoot
import kotlinx.coroutines.launch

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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val uiModeManager = getSystemService(UiModeManager::class.java)
        val isTv = uiModeManager?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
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
                    MobileRoot(state = state, dispatch = vm::dispatch)
                }
            }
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

    override fun onResume() {
        super.onResume()
        idleTracker?.recordInteraction()
    }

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
        backPressHandler?.cancel()
        idleTracker?.clearPendingWakeConsumption()
        super.onDestroy()
    }
}
