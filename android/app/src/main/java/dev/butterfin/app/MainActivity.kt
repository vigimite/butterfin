package dev.butterfin.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Rect
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import android.util.Rational
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import dev.butterfin.app.downloads.EXTRA_OPEN_DOWNLOADS
import dev.butterfin.app.state.AppEvent
import dev.butterfin.app.state.ButterfinViewModel
import dev.butterfin.app.ui.mobile.MobileRoot
import dev.butterfin.app.ui.player.DEFAULT_SEEK_BACK_SECONDS
import dev.butterfin.app.ui.player.DEFAULT_SEEK_FORWARD_SECONDS
import dev.butterfin.app.ui.player.LocalRemotePlaystateEvents
import dev.butterfin.app.ui.shared.AppLocaleManager
import dev.butterfin.app.ui.shared.ButterfinTheme
import dev.butterfin.app.ui.shared.butterfinColors
import dev.butterfin.app.ui.tv.IdleTracker
import dev.butterfin.app.ui.tv.TvRoot
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import android.graphics.Color as AndroidColor

private const val TAG = "MainActivity"
private const val ANDROID_LOCAL_NETWORK_API_LEVEL = 37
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

internal fun isTelevisionUiMode(uiMode: Int): Boolean =
    (uiMode and Configuration.UI_MODE_TYPE_MASK) == Configuration.UI_MODE_TYPE_TELEVISION

internal fun shouldNotifyBackgroundOnStop(isChangingConfigurations: Boolean): Boolean = !isChangingConfigurations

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
        rawRatio <= PIP_MIN_ASPECT_DOUBLE -> {
            Rational(PIP_MIN_ASPECT_NUM, PIP_MIN_ASPECT_DEN)
        }

        rawRatio >= PIP_MAX_ASPECT_DOUBLE -> {
            Rational(PIP_MAX_ASPECT_NUM, PIP_MAX_ASPECT_DEN)
        }

        pixelWidthHeightRatio == 1f -> {
            Rational(width, height)
        }

        else -> {
            val adjustedWidth =
                (width.toDouble() * pixelWidthHeightRatio.toDouble())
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

class MainActivity : ComponentActivity() {
    private var viewModel: ButterfinViewModel? = null
    private var idleTracker: IdleTracker? = null
    private var isTv = false
    private var supportsPip = false
    private var pipState = PlayerPipState()
    private var isInPipMode by mutableStateOf(false)
    private var isEnteringPip = false
    private var pipReceiverRegistered = false
    private var pipActionHandler: ((PipAction) -> Unit)? = null
    private var pipDismissHandler: (() -> Unit)? = null
    private val localNetworkPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            viewModel?.onLocalNetworkPermissionResult(granted)
        }
    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                viewModel?.onNotificationPermissionGranted()
            }
        }

    private val pipActionReceiver =
        object : BroadcastReceiver() {
            override fun onReceive(
                context: Context?,
                intent: Intent?,
            ) {
                if (intent?.action != ACTION_PIP_CONTROL) return
                val actionName = intent.getStringExtra(EXTRA_PIP_ACTION) ?: return
                val action = PipAction.entries.firstOrNull { it.name == actionName } ?: return
                pipActionHandler?.invoke(action)
            }
        }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocaleManager.wrapBaseContext(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        isTv = isTelevisionUiMode(resources.configuration.uiMode)
        val vm = ViewModelProvider(this)[ButterfinViewModel::class.java]
        viewModel = vm
        vm.syncLocalNetworkPermission(hasLocalNetworkPermission())
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                vm.localNetworkPermissionRequests.collect { openSettingsIfBlocked ->
                    requestLocalNetworkPermission(openSettingsIfBlocked)
                }
            }
        }
        if (!isTv) {
            lifecycleScope.launch {
                repeatOnLifecycle(Lifecycle.State.STARTED) {
                    vm.notificationPermissionRequests.collect {
                        requestNotificationPermissionIfNeeded()
                    }
                }
            }
        }
        vm.bootstrap(isTv)
        handleDownloadIntent(intent, vm)
        supportsPip = !isTv && packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
        isInPipMode = !isTv && isInPictureInPictureMode
        if (isInPipMode) {
            registerPipActionReceiver()
        }
        if (!isTv) {
            enableEdgeToEdge(
                statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
                navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            )
        } else {
            idleTracker = IdleTracker()
        }

        setContent {
            val state by vm.state.collectAsStateWithLifecycle()

            CompositionLocalProvider(
                LocalRemotePlaystateEvents provides vm.remotePlaystateEvents,
            ) {
                ButterfinTheme(colors = butterfinColors(state.settings.accent)) {
                    if (isTv) {
                        TvRoot(
                            state = state,
                            dispatch = vm::dispatch,
                            idleTracker = idleTracker,
                            loadIdleBackdrops = vm::loadIdleBackdrops,
                            onExitApp = ::finish,
                        )
                    } else {
                        MobileRoot(
                            state = state,
                            dispatch = vm::dispatch,
                            remoteControl = vm.remoteControl,
                            downloads = vm.downloads,
                            isInPictureInPictureMode = isInPipMode,
                            shouldSuppressAutoPauseOnStop = ::shouldSuppressAutoPauseOnStop,
                            onPipStateChanged = ::updatePipState,
                            onRegisterPipHandlers = ::registerPipHandlers,
                        )
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        viewModel?.syncLocalNetworkPermission(hasLocalNetworkPermission())
        viewModel?.onAppForegrounded()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        viewModel?.let { vm -> handleDownloadIntent(intent, vm) }
    }

    private fun handleDownloadIntent(
        intent: Intent?,
        vm: ButterfinViewModel,
    ) {
        if (isTv || intent == null) return
        if (intent.getBooleanExtra(EXTRA_OPEN_DOWNLOADS, false)) {
            intent.removeExtra(EXTRA_OPEN_DOWNLOADS)
            vm.dispatch(AppEvent.OpenDownloads)
        }
    }

    private fun hasLocalNetworkPermission(): Boolean {
        if (Build.VERSION.SDK_INT < ANDROID_LOCAL_NETWORK_API_LEVEL) return true
        return ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_LOCAL_NETWORK,
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun requestLocalNetworkPermission(openSettingsIfBlocked: Boolean) {
        if (Build.VERSION.SDK_INT < ANDROID_LOCAL_NETWORK_API_LEVEL || hasLocalNetworkPermission()) {
            viewModel?.onLocalNetworkPermissionResult(granted = true)
            return
        }
        if (
            openSettingsIfBlocked &&
            !shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_LOCAL_NETWORK)
        ) {
            openAppPermissionSettings()
            return
        }
        localNetworkPermissionLauncher.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (isTv || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        ) {
            viewModel?.onNotificationPermissionGranted()
            return
        }
        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    private fun openAppPermissionSettings() {
        val detailsIntent =
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", packageName, null),
            )
        try {
            startActivity(detailsIntent)
        } catch (_: ActivityNotFoundException) {
            try {
                startActivity(Intent(Settings.ACTION_SETTINGS))
            } catch (e: ActivityNotFoundException) {
                Log.w(TAG, "Unable to open system settings for local network permission", e)
                viewModel?.onLocalNetworkPermissionResult(granted = false)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        isEnteringPip = false
        idleTracker?.recordInteraction()
    }

    override fun onStop() {
        if (shouldNotifyBackgroundOnStop(isChangingConfigurations)) {
            viewModel?.onAppBackgrounded()
        }
        super.onStop()
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (
            Build.VERSION.SDK_INT < Build.VERSION_CODES.S &&
            supportsPip &&
            isPipEligible(isTv = isTv, pipState = pipState)
        ) {
            try {
                val entered =
                    enterPictureInPictureMode(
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
                    val builder =
                        PictureInPictureParams
                            .Builder()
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
        val builder =
            PictureInPictureParams
                .Builder()
                .setAspectRatio(
                    computePipAspectRatio(
                        width = state.videoWidth,
                        height = state.videoHeight,
                        pixelWidthHeightRatio = state.pixelWidthHeightRatio,
                    ),
                ).setActions(buildPipRemoteActions(state))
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
        val playPauseLabel =
            getString(
                if (state.isPlaying) R.string.action_pause else R.string.action_play,
            )
        val playPauseIcon =
            if (state.isPlaying) {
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
        val intent =
            Intent(ACTION_PIP_CONTROL)
                .setPackage(packageName)
                .putExtra(EXTRA_PIP_ACTION, action.name)
        val pendingIntent =
            PendingIntent.getBroadcast(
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
        val tracker = idleTracker
        if (tracker != null && tracker.onKeyEvent(event)) {
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        val tracker = idleTracker
        if (tracker != null && tracker.onTouchEvent(ev)) {
            return true
        }
        return super.dispatchTouchEvent(ev)
    }

    override fun dispatchGenericMotionEvent(ev: MotionEvent): Boolean {
        val tracker = idleTracker
        if (tracker != null && tracker.onGenericMotionEvent(ev)) {
            return true
        }
        return super.dispatchGenericMotionEvent(ev)
    }

    override fun onPause() {
        idleTracker?.clearPendingWakeConsumption()
        idleTracker?.dismiss()
        super.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        if (hasFocus) {
            idleTracker?.recordInteraction()
        } else {
            idleTracker?.clearPendingWakeConsumption()
        }
        super.onWindowFocusChanged(hasFocus)
    }

    override fun onDestroy() {
        unregisterPipActionReceiver()
        pipActionHandler = null
        pipDismissHandler = null
        viewModel = null
        idleTracker?.clearPendingWakeConsumption()
        super.onDestroy()
    }
}
