package dev.butterfin.app.remote

import android.app.Application
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import androidx.annotation.OptIn
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import dev.butterfin.app.R
import dev.butterfin.app.ui.player.DEFAULT_SEEK_BACK_SECONDS
import dev.butterfin.app.ui.player.DEFAULT_SEEK_FORWARD_SECONDS
import dev.butterfin.app.ui.player.buildMediaSessionBitmapLoader
import dev.butterfin.app.ui.player.buildSessionActivityPendingIntent
import dev.butterfin.app.ui.shared.AppLocaleManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

private const val TAG = "RemotePlaybackService"
internal const val REMOTE_MEDIA_SESSION_ID = "butterfin-remote"
internal const val REMOTE_NOTIFICATION_CHANNEL_ID = "butterfin_remote_playback"
internal const val REMOTE_NOTIFICATION_ID = 1002

internal object RemotePlaybackBridge {
    private val _snapshot = MutableStateFlow<RemotePlaybackSnapshot?>(null)
    val snapshot: StateFlow<RemotePlaybackSnapshot?> = _snapshot.asStateFlow()

    @Volatile
    private var commands: RemotePlaybackCommands? = null

    @Volatile
    private var activeService: RemotePlaybackService? = null

    fun attachController(commands: RemotePlaybackCommands) {
        this.commands = commands
    }

    fun detachController(commands: RemotePlaybackCommands) {
        if (this.commands === commands) {
            this.commands = null
            _snapshot.value = null
            activeService?.stopRemoteSession()
        }
    }

    fun updateSnapshot(snapshot: RemotePlaybackSnapshot?) {
        _snapshot.value = snapshot
        if (snapshot == null) {
            activeService?.stopRemoteSession()
        }
    }

    fun reconcilePlayerState() {
        activeService?.reconcilePlayerState()
    }

    fun requestNotificationRefresh() {
        activeService?.refreshNotification()
    }

    internal fun clearSnapshotOnTaskRemoved() {
        _snapshot.value = null
    }

    internal fun registerService(service: RemotePlaybackService) {
        activeService = service
    }

    internal fun unregisterService(service: RemotePlaybackService) {
        if (activeService === service) {
            activeService = null
        }
    }

    internal fun currentCommands(): RemotePlaybackCommands? = commands
}

internal class RemotePlaybackServiceController(
    private val app: Application,
) {
    private var lastSnapshot: RemotePlaybackSnapshot? = null
    var isBound: Boolean = false
        private set

    internal val serviceConnection =
        object : ServiceConnection {
            override fun onServiceConnected(
                name: ComponentName?,
                service: IBinder?,
            ) = Unit

            override fun onServiceDisconnected(name: ComponentName?) {
                isBound = false
            }

            override fun onBindingDied(name: ComponentName?) {
                isBound = false
            }

            override fun onNullBinding(name: ComponentName?) {
                isBound = false
            }
        }

    fun sync(
        snapshot: RemotePlaybackSnapshot?,
        isForegrounded: Boolean,
    ) {
        if (snapshot == null) {
            unbindAndStop()
            return
        }
        lastSnapshot = snapshot
        RemotePlaybackBridge.updateSnapshot(snapshot)
        if (!isBound && isForegrounded) {
            bindService()
        }
    }

    fun onForegrounded() {
        if (!isBound && lastSnapshot != null) {
            bindService()
        }
    }

    fun unbindAndStop() {
        val hadActiveState = lastSnapshot != null || isBound
        lastSnapshot = null
        RemotePlaybackBridge.updateSnapshot(null)
        if (isBound) {
            isBound = false
            try {
                app.unbindService(serviceConnection)
            } catch (e: IllegalArgumentException) {
                Log.w(TAG, "RemotePlaybackService was already unbound", e)
            }
        }
        if (hadActiveState) {
            try {
                app.stopService(Intent(app, RemotePlaybackService::class.java))
            } catch (e: IllegalStateException) {
                Log.w(TAG, "Unable to stop RemotePlaybackService", e)
            }
        }
    }

    private fun bindService() {
        val intent =
            Intent(app, RemotePlaybackService::class.java)
                .setAction(MediaSessionService.SERVICE_INTERFACE)
        isBound =
            try {
                app.bindService(intent, serviceConnection, Context.BIND_AUTO_CREATE)
            } catch (e: SecurityException) {
                Log.w(TAG, "Unable to bind RemotePlaybackService", e)
                false
            } catch (e: IllegalStateException) {
                Log.w(TAG, "Unable to bind RemotePlaybackService", e)
                false
            }
    }
}

private data class ButtonPreferencesKey(
    val seekBackSeconds: Int,
    val seekForwardSeconds: Int,
    val isEpisode: Boolean,
)

@OptIn(UnstableApi::class)
private fun buildRemoteMediaButtonPreferences(
    context: Context,
    key: ButtonPreferencesKey,
): List<CommandButton> {
    val localized = AppLocaleManager.localizedContext(context)
    val backIcon =
        when (key.seekBackSeconds) {
            5 -> CommandButton.ICON_SKIP_BACK_5
            10 -> CommandButton.ICON_SKIP_BACK_10
            15 -> CommandButton.ICON_SKIP_BACK_15
            30 -> CommandButton.ICON_SKIP_BACK_30
            else -> CommandButton.ICON_SKIP_BACK
        }
    val forwardIcon =
        when (key.seekForwardSeconds) {
            5 -> CommandButton.ICON_SKIP_FORWARD_5
            10 -> CommandButton.ICON_SKIP_FORWARD_10
            15 -> CommandButton.ICON_SKIP_FORWARD_15
            30 -> CommandButton.ICON_SKIP_FORWARD_30
            else -> CommandButton.ICON_SKIP_FORWARD
        }
    val seekBackBuilder =
        CommandButton
            .Builder(backIcon)
            .setPlayerCommand(Player.COMMAND_SEEK_BACK)
            .setDisplayName(localized.getString(R.string.player_seek_back, key.seekBackSeconds))
    val seekForwardBuilder =
        CommandButton
            .Builder(forwardIcon)
            .setPlayerCommand(Player.COMMAND_SEEK_FORWARD)
            .setDisplayName(localized.getString(R.string.player_seek_forward, key.seekForwardSeconds))
    if (key.isEpisode) {
        seekBackBuilder.setSlots(CommandButton.SLOT_BACK_SECONDARY, CommandButton.SLOT_OVERFLOW)
        seekForwardBuilder.setSlots(CommandButton.SLOT_FORWARD_SECONDARY, CommandButton.SLOT_OVERFLOW)
    } else {
        seekBackBuilder.setSlots(CommandButton.SLOT_BACK, CommandButton.SLOT_BACK_SECONDARY, CommandButton.SLOT_OVERFLOW)
        seekForwardBuilder.setSlots(
            CommandButton.SLOT_FORWARD,
            CommandButton.SLOT_FORWARD_SECONDARY,
            CommandButton.SLOT_OVERFLOW,
        )
    }
    return listOf(
        seekBackBuilder.build(),
        seekForwardBuilder.build(),
        CommandButton
            .Builder(CommandButton.ICON_STOP)
            .setPlayerCommand(Player.COMMAND_STOP)
            .setDisplayName(localized.getString(R.string.remote_control_stop))
            .setSlots(CommandButton.SLOT_OVERFLOW)
            .build(),
    )
}

@OptIn(UnstableApi::class)
class RemotePlaybackService : MediaSessionService() {
    private val mainHandler = Handler(Looper.getMainLooper())
    internal var sessionPlayer: RemoteSessionPlayer? = null
        private set
    internal var mediaSession: MediaSession? = null
        private set
    internal var foregroundStartDeniedCount: Int = 0
        private set
    private var lastButtonPreferencesKey: ButtonPreferencesKey? = null
    private var isTornDown: Boolean = false

    private val serviceListener =
        object : Listener {
            override fun onForegroundServiceStartNotAllowedException() {
                foregroundStartDeniedCount += 1
                Log.w(TAG, "Foreground start denied by system; degrading remote notification cleanly")
            }
        }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocaleManager.wrapBaseContext(newBase))
    }

    override fun onCreate() {
        super.onCreate()
        setShowNotificationForIdlePlayer(SHOW_NOTIFICATION_FOR_IDLE_PLAYER_NEVER)
        setListener(serviceListener)
        val notificationProvider =
            DefaultMediaNotificationProvider
                .Builder(this)
                .setNotificationId(REMOTE_NOTIFICATION_ID)
                .setChannelId(REMOTE_NOTIFICATION_CHANNEL_ID)
                .setChannelName(R.string.remote_control_notification_channel_name)
                .build()
                .apply {
                    setSmallIcon(R.drawable.ic_notification_cast)
                }
        setMediaNotificationProvider(notificationProvider)
        RemotePlaybackBridge.registerService(this)

        lifecycleScope.launch {
            RemotePlaybackBridge.snapshot.collect(::applySnapshotOnMain)
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        if (RemotePlaybackBridge.currentCommands() == null) return null
        val currentSnapshot = RemotePlaybackBridge.snapshot.value ?: return null
        return ensureSessionInitialized(currentSnapshot)
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        RemotePlaybackBridge.clearSnapshotOnTaskRemoved()
        forceStopRemoteSessionOnMain()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        clearListener()
        RemotePlaybackBridge.unregisterService(this)
        releaseSessionOnMain()
        cancelRemoteNotification()
        super.onDestroy()
    }

    internal fun stopRemoteSession() {
        runOnMain {
            if (RemotePlaybackBridge.snapshot.value != null && RemotePlaybackBridge.currentCommands() != null) {
                return@runOnMain
            }
            forceStopRemoteSessionOnMain()
        }
    }

    internal fun reconcilePlayerState() {
        runOnMain {
            sessionPlayer?.clearOptimisticState()
        }
    }

    internal fun refreshNotification() {
        runOnMain {
            if (mediaSession != null && RemotePlaybackBridge.snapshot.value != null) {
                triggerNotificationUpdate()
            }
        }
    }

    private fun forceStopRemoteSessionOnMain() {
        if (isTornDown && mediaSession == null && sessionPlayer == null) return
        isTornDown = true
        sessionPlayer?.clearSnapshot()
        releaseSessionOnMain()
        stopForeground(STOP_FOREGROUND_REMOVE)
        cancelRemoteNotification()
        stopSelf()
    }

    private fun cancelRemoteNotification() {
        getSystemService(NotificationManager::class.java)?.cancel(REMOTE_NOTIFICATION_ID)
    }

    private fun applySnapshotOnMain(snapshot: RemotePlaybackSnapshot?) {
        if (snapshot == null) {
            forceStopRemoteSessionOnMain()
            return
        }
        val existing = mediaSession
        if (existing == null) {
            ensureSessionInitialized(snapshot)
            return
        }
        sessionPlayer?.updateSnapshot(snapshot)
        syncMediaButtonPreferences(existing, buttonPreferencesKey(snapshot))
    }

    private fun ensureSessionInitialized(snapshot: RemotePlaybackSnapshot): MediaSession {
        mediaSession?.let { return it }
        isTornDown = false
        val player =
            RemoteSessionPlayer(
                context = applicationContext,
                commands = RemotePlaybackBridge::currentCommands,
            ).also {
                it.updateSnapshot(snapshot)
                sessionPlayer = it
            }
        val key = buttonPreferencesKey(snapshot)
        val session =
            MediaSession
                .Builder(this, player)
                .setId(REMOTE_MEDIA_SESSION_ID)
                .setSessionActivity(buildSessionActivityPendingIntent(applicationContext))
                .setBitmapLoader(buildMediaSessionBitmapLoader(applicationContext))
                .setMediaButtonPreferences(buildRemoteMediaButtonPreferences(this, key))
                .build()
        lastButtonPreferencesKey = key
        mediaSession = session
        addSession(session)
        return session
    }

    private fun buttonPreferencesKey(snapshot: RemotePlaybackSnapshot): ButtonPreferencesKey =
        ButtonPreferencesKey(
            seekBackSeconds = snapshot.seekBackSeconds.takeIf { it > 0 } ?: DEFAULT_SEEK_BACK_SECONDS,
            seekForwardSeconds = snapshot.seekForwardSeconds.takeIf { it > 0 } ?: DEFAULT_SEEK_FORWARD_SECONDS,
            isEpisode = snapshot.nowPlaying.isEpisode,
        )

    private fun syncMediaButtonPreferences(
        session: MediaSession,
        key: ButtonPreferencesKey,
    ) {
        if (lastButtonPreferencesKey == key) return
        lastButtonPreferencesKey = key
        session.setMediaButtonPreferences(buildRemoteMediaButtonPreferences(this, key))
    }

    private fun releaseSessionOnMain() {
        val session = mediaSession
        mediaSession = null
        lastButtonPreferencesKey = null
        if (session != null) {
            if (isSessionAdded(session)) {
                removeSession(session)
            }
            session.release()
        }
        sessionPlayer = null
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }
}
