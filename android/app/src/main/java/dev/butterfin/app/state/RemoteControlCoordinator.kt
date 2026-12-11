package dev.butterfin.app.state

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import uniffi.butterfin_core.ButterfinClient
import uniffi.butterfin_core.ButterfinException
import uniffi.butterfin_core.RemoteGeneralCommand
import uniffi.butterfin_core.RemoteNowPlaying
import uniffi.butterfin_core.RemotePlaystateCommand
import uniffi.butterfin_core.RemoteSession
import uniffi.butterfin_core.ServerPushEvent
import uniffi.butterfin_core.SubtitleSelection
import kotlin.math.abs

private const val TAG = "RemoteControlCoord"
internal const val REMOTE_POLL_INTERVAL_MS: Long = 5_000L
internal const val REMOTE_FOREGROUND_RETRY_DELAY_MS: Long = 1_500L
internal val REMOTE_COMMAND_SYNC_DELAYS_MS: List<Long> = listOf(300L, 700L, 1_400L)
private const val SEEK_SETTLE_TOLERANCE_MS: Long = 3_000L

internal interface RemoteControlGateway {
    suspend fun connectRemoteSession()

    suspend fun disconnectRemoteSession()

    suspend fun reconnectRemoteSession()

    suspend fun nextRemoteEvent(): ServerPushEvent?

    suspend fun listRemoteSessions(): List<RemoteSession>

    suspend fun sendRemotePlay(
        targetDeviceId: String,
        itemId: String,
        startPositionMs: ULong?,
        mediaSourceId: String?,
    )

    suspend fun sendRemotePlaystate(
        targetDeviceId: String,
        command: RemotePlaystateCommand,
        seekPositionMs: ULong?,
    )

    suspend fun sendRemoteCommand(
        targetDeviceId: String,
        command: RemoteGeneralCommand,
    )
}

internal class ButterfinRemoteControlGateway(
    private val client: ButterfinClient,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : RemoteControlGateway {
    override suspend fun connectRemoteSession() = withContext(io) { client.connectRemoteSession() }

    override suspend fun disconnectRemoteSession() = withContext(io) { client.disconnectRemoteSession() }

    override suspend fun reconnectRemoteSession() = withContext(io) { client.reconnectRemoteSession() }

    override suspend fun nextRemoteEvent(): ServerPushEvent? = withContext(io) { client.nextRemoteEvent() }

    override suspend fun listRemoteSessions(): List<RemoteSession> = withContext(io) { client.listRemoteSessions() }

    override suspend fun sendRemotePlay(
        targetDeviceId: String,
        itemId: String,
        startPositionMs: ULong?,
        mediaSourceId: String?,
    ) {
        withContext(io) {
            client.sendRemotePlay(targetDeviceId, itemId, startPositionMs, mediaSourceId)
        }
    }

    override suspend fun sendRemotePlaystate(
        targetDeviceId: String,
        command: RemotePlaystateCommand,
        seekPositionMs: ULong?,
    ) {
        withContext(io) {
            client.sendRemotePlaystate(targetDeviceId, command, seekPositionMs)
        }
    }

    override suspend fun sendRemoteCommand(
        targetDeviceId: String,
        command: RemoteGeneralCommand,
    ) {
        withContext(io) {
            client.sendRemoteCommand(targetDeviceId, command)
        }
    }
}

internal class RemoteControlCoordinator(
    private val scope: CoroutineScope,
    private val gateway: () -> RemoteControlGateway?,
    private val isTv: () -> Boolean,
    private val currentGeneration: () -> Long,
    private val onLaunchLocalPlayback: (ServerPushEvent.RemotePlay) -> Unit,
    private val onSessionAuthError: (Throwable, Long) -> Unit,
    private val onCommandFailed: () -> Unit = {},
    private val pollIntervalMs: Long = REMOTE_POLL_INTERVAL_MS,
    private val foregroundRetryDelayMs: Long = REMOTE_FOREGROUND_RETRY_DELAY_MS,
    private val commandSyncDelaysMs: List<Long> = REMOTE_COMMAND_SYNC_DELAYS_MS,
) {
    private val _remoteControl = MutableStateFlow(RemoteControlState())
    val remoteControl: StateFlow<RemoteControlState> = _remoteControl.asStateFlow()

    private val _remotePlaystateEvents =
        MutableSharedFlow<RemotePlaystateAction>(extraBufferCapacity = 16, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val remotePlaystateEvents: SharedFlow<RemotePlaystateAction> = _remotePlaystateEvents.asSharedFlow()

    private val receiverMutex = Mutex()
    private val commandMutex = Mutex()
    private val commandJobs = mutableSetOf<Job>()
    private var isForegrounded = true
    private var isPollingAllowed = false
    private var receiverJob: Job? = null
    private var disconnectJob: Job? = null
    private var pollJob: Job? = null
    private var refreshJob: Job? = null
    private var commandSyncJob: Job? = null
    private var receiverGeneration = 0L
    private var sessionSyncSeq = 0L
    private var lastAppliedSyncSeq = 0L
    private var pendingSeekItemId: String? = null
    private var pendingSeekTargetMs: Long? = null
    private var pendingPausedState: Boolean? = null

    fun syncReceiver(
        isReady: Boolean,
        isForegrounded: Boolean,
    ) {
        this.isForegrounded = isForegrounded
        this.isPollingAllowed = isReady && isForegrounded
        val gw = gateway()
        if (gw == null || !isReady || !isForegrounded) {
            stopReceiver(gw)
        } else if (receiverJob?.isActive != true) {
            startReceiver(gw)
        }
    }

    fun reconnectReceiver() {
        val gw = gateway() ?: return
        if (receiverJob?.isActive != true) return
        scope.launch {
            try {
                gw.reconnectRemoteSession()
            } catch (t: Throwable) {
                Log.w(TAG, "Reconnect failed: ${t.asCoreErrorOrRethrow().displayMessage()}")
            }
        }
    }

    fun onAppBackgrounded() {
        isForegrounded = false
        disconnectReceiver()
    }

    fun onAppForegrounded(isReady: Boolean) {
        isForegrounded = true
        val gw = gateway() ?: return
        if (!isReady) return
        syncReceiver(isReady = true, isForegrounded = true)
        if (isTv()) return
        val expectedId = activeDeviceId()
        val pickerOpen = _remoteControl.value.isPickerOpen
        if (expectedId == null && !pickerOpen) return
        if (expectedId != null) syncPoll(gw)
        refreshJob?.cancel()
        refreshJob =
            scope.launch {
                var ok = fetchAndApplySessions(gw, expectedId = expectedId, writeError = false)
                if (
                    !ok &&
                    isActive &&
                    isForegrounded &&
                    commandSyncJob?.isActive != true &&
                    !commandMutex.isLocked &&
                    (expectedId == null || activeDeviceId() == expectedId)
                ) {
                    delay(foregroundRetryDelayMs)
                    if (
                        isActive &&
                        isForegrounded &&
                        commandSyncJob?.isActive != true &&
                        !commandMutex.isLocked &&
                        (expectedId == null || activeDeviceId() == expectedId)
                    ) {
                        ok =
                            fetchAndApplySessions(
                                gw,
                                expectedId = expectedId,
                                writeError = _remoteControl.value.isPickerOpen,
                            )
                    }
                }
                if (!ok && _remoteControl.value.isLoadingSessions) {
                    _remoteControl.value = _remoteControl.value.copy(isLoadingSessions = false)
                }
                syncPoll(gw)
            }
    }

    fun disconnectReceiver() {
        isPollingAllowed = false
        stopReceiver(gateway())
        pollJob?.cancel()
        pollJob = null
        refreshJob?.cancel()
        refreshJob = null
        commandSyncJob?.cancel()
        commandSyncJob = null
        clearPendingInputState()
    }

    fun resetForSessionChange() {
        disconnectReceiver()
        cancelControllerJobs()
        clearPendingInputState()
        advanceSyncBarrier()
        _remoteControl.value = RemoteControlState()
    }

    fun clearError() {
        if (_remoteControl.value.error != null) _remoteControl.value = _remoteControl.value.copy(error = null)
    }

    fun openDevicePicker() {
        if (isTv() || gateway() == null) return
        _remoteControl.value = _remoteControl.value.copy(activeSheet = RemoteControlSheet.DevicePicker, error = null)
        refreshSessions(showLoading = true)
    }

    fun openControls() {
        if (isTv() || gateway() == null || activeDeviceId() == null) return
        _remoteControl.value = _remoteControl.value.copy(activeSheet = RemoteControlSheet.Controls, error = null)
        refreshSessions(showLoading = false)
    }

    fun dismissSheet() {
        val cur = _remoteControl.value
        if (cur.activeSheet != RemoteControlSheet.None || cur.error != null) {
            _remoteControl.value = cur.copy(activeSheet = RemoteControlSheet.None, error = null)
        }
    }

    fun refreshSessions(showLoading: Boolean = true) {
        val gw = mobileGateway() ?: return
        val expectedId = activeDeviceId()
        refreshJob?.cancel()
        refreshJob =
            scope.launch {
                if (showLoading) _remoteControl.value = _remoteControl.value.copy(isLoadingSessions = true, error = null)
                fetchAndApplySessions(gw, expectedId = expectedId, writeError = true)
            }
    }

    fun selectDevice(deviceId: String?) {
        if (isTv()) return
        if (deviceId == null) {
            clearActiveTarget()
            return
        }
        val cur = _remoteControl.value
        val matched =
            cur.availableSessions.firstOrNull { it.deviceId == deviceId }
                ?: cur.activeTarget?.takeIf { it.deviceId == deviceId }
                ?: return
        val switched = cur.activeTarget?.deviceId != matched.deviceId
        if (switched) {
            pollJob?.cancel()
            pollJob = null
            cancelControllerJobs()
            clearPendingInputState()
            advanceSyncBarrier()
        }
        _remoteControl.value =
            cur.copy(
                activeTarget = matched,
                activeSheet = RemoteControlSheet.None,
                isLoadingSessions = false,
                error = null,
            )
        if (isForegrounded) isPollingAllowed = true
        gateway()?.let(::syncPoll)
    }

    fun tryRoutePlayItem(
        itemId: String,
        resume: Boolean,
        mediaSourceId: String?,
    ): Boolean {
        val gw = mobileGateway() ?: return false
        val targetId = activeDeviceId() ?: return false
        clearPendingInputState()
        enqueueCommand(
            gw = gw,
            targetId = targetId,
            isSettled = { it?.nowPlaying?.itemId == itemId },
        ) { gw.sendRemotePlay(targetId, itemId, if (resume) null else 0uL, mediaSourceId) }
        return true
    }

    fun sendPlay() {
        pendingPausedState = false
        sendPlaystate(
            command = RemotePlaystateCommand.UNPAUSE,
            seekPositionMs = null,
            applyImmediate = { np -> np.copy(isPaused = false) },
            isSettled = { it?.nowPlaying?.isPaused == false },
        )
    }

    fun sendPause(anchorPositionMs: Long? = null) {
        pendingPausedState = true
        sendPlaystate(
            command = RemotePlaystateCommand.PAUSE,
            seekPositionMs = null,
            applyImmediate = { np ->
                val anchored =
                    anchorPositionMs?.let { pos ->
                        val durMs = np.durationMs?.toSafeLong()
                        val clamped =
                            if (durMs != null && durMs > 0L) {
                                pos.coerceIn(0L, durMs)
                            } else {
                                pos.coerceAtLeast(0L)
                            }
                        clamped.toULong()
                    } ?: np.positionMs
                np.copy(isPaused = true, positionMs = anchored)
            },
            isSettled = { it?.nowPlaying?.isPaused == true },
        )
    }

    fun sendPlayPause() {
        val effectivePaused =
            pendingPausedState ?: _remoteControl.value.activeTarget
                ?.nowPlaying
                ?.isPaused
        val (cmd, targetPaused) =
            when (effectivePaused) {
                true -> RemotePlaystateCommand.UNPAUSE to false
                false -> RemotePlaystateCommand.PAUSE to true
                null -> RemotePlaystateCommand.PLAY_PAUSE to null
            }
        pendingPausedState = targetPaused
        sendPlaystate(
            command = cmd,
            seekPositionMs = null,
            applyImmediate = { np -> targetPaused?.let { np.copy(isPaused = it) } ?: np },
            isSettled = { targetPaused == null || it?.nowPlaying?.isPaused == targetPaused },
        )
    }

    fun sendSeekBy(deltaMs: Long) {
        val playing = _remoteControl.value.activeTarget?.nowPlaying ?: return
        val baseMs =
            if (pendingSeekItemId == playing.itemId) {
                pendingSeekTargetMs ?: playing.positionMs.toSafeLong()
            } else {
                playing.positionMs.toSafeLong()
            }
        sendSeekTo(saturatingAdd(baseMs, deltaMs))
    }

    fun sendSeekTo(positionMs: Long) {
        val playing = _remoteControl.value.activeTarget?.nowPlaying ?: return
        val durMs = playing.durationMs?.toSafeLong()
        val clamped = if (durMs != null && durMs > 0L) positionMs.coerceIn(0L, durMs) else positionMs.coerceAtLeast(0L)
        pendingSeekItemId = playing.itemId
        pendingSeekTargetMs = clamped
        sendPlaystate(
            command = RemotePlaystateCommand.SEEK,
            seekPositionMs = clamped.toULong(),
            applyImmediate = { np -> if (np.itemId == playing.itemId) np.copy(positionMs = clamped.toULong()) else np },
            isSettled = { target ->
                val np = target?.nowPlaying ?: return@sendPlaystate false
                np.itemId == playing.itemId && abs(np.positionMs.toSafeLong() - clamped) <= SEEK_SETTLE_TOLERANCE_MS
            },
        )
    }

    fun sendPreviousTrack() {
        val previousItemId =
            _remoteControl.value.activeTarget
                ?.nowPlaying
                ?.itemId
        clearPendingInputState()
        sendPlaystate(
            command = RemotePlaystateCommand.PREVIOUS_TRACK,
            seekPositionMs = null,
            isSettled = { it?.nowPlaying?.itemId != previousItemId },
            allowBackgroundOneShotSync = true,
        )
    }

    fun sendNextTrack() {
        val previousItemId =
            _remoteControl.value.activeTarget
                ?.nowPlaying
                ?.itemId
        clearPendingInputState()
        sendPlaystate(
            command = RemotePlaystateCommand.NEXT_TRACK,
            seekPositionMs = null,
            isSettled = { it?.nowPlaying?.itemId != previousItemId },
            allowBackgroundOneShotSync = true,
        )
    }

    fun sendStop() {
        clearPendingInputState()
        sendPlaystate(
            command = RemotePlaystateCommand.STOP,
            seekPositionMs = null,
            applyImmediate = { null },
            isSettled = { it?.nowPlaying == null },
        )
    }

    fun sendSelectAudioTrack(index: UInt) =
        sendCommand(
            command = RemoteGeneralCommand.SetAudioStreamIndex(index),
            applyImmediate = { np -> np.copy(selectedAudioIndex = index) },
            isSettled = { it?.nowPlaying?.selectedAudioIndex == index },
        )

    fun sendSelectSubtitleTrack(selection: SubtitleSelection) =
        sendCommand(
            command = RemoteGeneralCommand.SetSubtitleStreamIndex(selection),
            applyImmediate = { np -> np.copy(selectedSubtitle = selection) },
            isSettled = { it?.nowPlaying?.selectedSubtitle == selection },
        )

    private fun sendPlaystate(
        command: RemotePlaystateCommand,
        seekPositionMs: ULong?,
        applyImmediate: (RemoteNowPlaying) -> RemoteNowPlaying? = { it },
        isSettled: (RemoteSession?) -> Boolean,
        allowBackgroundOneShotSync: Boolean = false,
    ) {
        val gw = mobileGateway() ?: return
        val targetId = activeDeviceId() ?: return
        enqueueCommand(
            gw = gw,
            targetId = targetId,
            applyImmediate = applyImmediate,
            isSettled = isSettled,
            allowBackgroundOneShotSync = allowBackgroundOneShotSync,
        ) { gw.sendRemotePlaystate(targetId, command, seekPositionMs) }
    }

    private fun sendCommand(
        command: RemoteGeneralCommand,
        applyImmediate: (RemoteNowPlaying) -> RemoteNowPlaying? = { it },
        isSettled: (RemoteSession?) -> Boolean,
    ) {
        val gw = mobileGateway() ?: return
        val targetId = activeDeviceId() ?: return
        enqueueCommand(gw, targetId, applyImmediate, isSettled) { gw.sendRemoteCommand(targetId, command) }
    }

    private fun enqueueCommand(
        gw: RemoteControlGateway,
        targetId: String,
        applyImmediate: (RemoteNowPlaying) -> RemoteNowPlaying? = { it },
        isSettled: (RemoteSession?) -> Boolean,
        allowBackgroundOneShotSync: Boolean = false,
        action: suspend () -> Unit,
    ) {
        clearError()
        val expectedGen = currentGeneration()
        val job =
            scope.launch {
                val self = currentCoroutineContext()[Job]
                try {
                    commandMutex.withLock {
                        if (!isActive || activeDeviceId() != targetId) return@withLock
                        commandSyncJob?.cancel()
                        commandSyncJob = null
                        pollJob?.cancel()
                        pollJob = null
                        refreshJob?.cancel()
                        refreshJob = null
                        advanceSyncBarrier()
                        try {
                            action()
                        } catch (t: Throwable) {
                            val e = t.asCoreErrorOrRethrow()
                            clearPendingInputState()
                            if (isAuthFailure(e)) {
                                onSessionAuthError(e, expectedGen)
                            } else if (activeDeviceId() == targetId) {
                                _remoteControl.value = _remoteControl.value.copy(error = e.displayMessage())
                            }
                            onCommandFailed()
                            syncPoll(gw)
                            return@withLock
                        }
                        advanceSyncBarrier()
                        val cur = _remoteControl.value
                        val active = cur.activeTarget
                        if (active != null && active.deviceId == targetId) {
                            active.nowPlaying?.let { np ->
                                val updated = applyImmediate(np)
                                if (updated != np) {
                                    _remoteControl.value = cur.copy(activeTarget = active.copy(nowPlaying = updated))
                                }
                            }
                        }
                        val canSyncAfterCommand = isPollingAllowed || allowBackgroundOneShotSync
                        if (commandSyncDelaysMs.isEmpty()) {
                            if (isActive && canSyncAfterCommand && activeDeviceId() == targetId) {
                                fetchAndApplySessions(gw, expectedId = targetId, writeError = false)
                            }
                            clearPendingInputState()
                        } else if (isActive && canSyncAfterCommand && activeDeviceId() == targetId) {
                            schedulePostCommandSync(
                                gw = gw,
                                targetId = targetId,
                                isSettled = isSettled,
                                requireForeground = !allowBackgroundOneShotSync,
                            )
                        } else {
                            clearPendingInputState()
                        }
                    }
                } finally {
                    if (self != null) commandJobs.remove(self)
                }
            }
        if (job.isActive) commandJobs.add(job)
    }

    private fun schedulePostCommandSync(
        gw: RemoteControlGateway,
        targetId: String,
        isSettled: (RemoteSession?) -> Boolean,
        requireForeground: Boolean = true,
    ) {
        commandSyncJob?.cancel()
        commandSyncJob =
            scope.launch {
                try {
                    val lastIndex = commandSyncDelaysMs.lastIndex
                    commandSyncDelaysMs.forEachIndexed { index, waitMs ->
                        delay(waitMs)
                        if (!isActive || (requireForeground && !isPollingAllowed) || activeDeviceId() != targetId) return@launch
                        if (commandMutex.isLocked) return@launch
                        val isFinal = index == lastIndex
                        val applied =
                            fetchAndApplySessions(
                                gw = gw,
                                expectedId = targetId,
                                writeError = false,
                                accept = if (isFinal) null else { sessions -> isSettled(sessions.firstOrNull { it.deviceId == targetId }) },
                            )
                        if (applied) {
                            clearPendingInputState()
                            return@launch
                        }
                    }
                    clearPendingInputState()
                } finally {
                    if (isActive && isPollingAllowed && !commandMutex.isLocked && activeDeviceId() == targetId) {
                        syncPoll(gw)
                    }
                }
            }
    }

    private fun startReceiver(gw: RemoteControlGateway) {
        val gen = ++receiverGeneration
        val expectedSessionGen = currentGeneration()
        val pendingDisconnect = disconnectJob
        receiverJob?.cancel()
        receiverJob =
            scope.launch {
                try {
                    pendingDisconnect?.join()
                    val connected =
                        receiverMutex.withLock {
                            if (!isActive || receiverGeneration != gen) false else true.also { gw.connectRemoteSession() }
                        }
                    if (!connected) return@launch
                    while (isActive && receiverGeneration == gen) {
                        val event = gw.nextRemoteEvent() ?: break
                        if (!isActive || receiverGeneration != gen) break
                        when (event) {
                            is ServerPushEvent.RemotePlay -> {
                                if (_remoteControl.value.activeTarget != null) clearActiveTarget()
                                onLaunchLocalPlayback(event)
                            }

                            is ServerPushEvent.RemotePlaystate -> {
                                mapRemotePlaystateAction(event.command, event.seekPositionMs)?.let(_remotePlaystateEvents::tryEmit)
                            }

                            is ServerPushEvent.RemoteCommand -> {
                                val action =
                                    when (val cmd = event.command) {
                                        is RemoteGeneralCommand.SetAudioStreamIndex -> {
                                            RemotePlaystateAction.SetAudioStreamIndex(cmd.index)
                                        }

                                        is RemoteGeneralCommand.SetSubtitleStreamIndex -> {
                                            RemotePlaystateAction.SetSubtitleStreamIndex(cmd.selection)
                                        }
                                    }
                                _remotePlaystateEvents.tryEmit(action)
                            }
                        }
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (t: Throwable) {
                    val e = t.asCoreErrorOrRethrow()
                    if (isAuthFailure(e)) {
                        onSessionAuthError(e, expectedSessionGen)
                    } else {
                        Log.w(TAG, "Remote loop stopped: ${e.displayMessage()}")
                    }
                }
            }
    }

    private fun stopReceiver(gw: RemoteControlGateway?) {
        receiverGeneration += 1L
        val prevJob = receiverJob?.also(Job::cancel)
        receiverJob = null
        if (gw == null || prevJob == null) return
        val prevDisconnect = disconnectJob
        disconnectJob =
            scope.launch {
                prevDisconnect?.join()
                prevJob.join()
                receiverMutex.withLock {
                    try {
                        gw.disconnectRemoteSession()
                    } catch (t: Throwable) {
                        Log.w(TAG, "Disconnect failed: ${t.asCoreErrorOrRethrow().displayMessage()}")
                    }
                }
            }
    }

    private suspend fun fetchAndApplySessions(
        gw: RemoteControlGateway,
        expectedId: String?,
        writeError: Boolean,
        accept: ((List<RemoteSession>) -> Boolean)? = null,
    ): Boolean {
        val expectedGen = currentGeneration()
        val seq = ++sessionSyncSeq
        return try {
            val sessions = gw.listRemoteSessions()
            if (seq >= lastAppliedSyncSeq && (expectedId == null || activeDeviceId() == expectedId)) {
                if (accept != null && !accept(sessions)) {
                    return false
                }
                lastAppliedSyncSeq = seq
                if (!commandMutex.isLocked) clearPendingInputState()
                _remoteControl.value = _remoteControl.value.withRefreshedSessions(sessions)
                true
            } else {
                if (_remoteControl.value.isLoadingSessions && seq == sessionSyncSeq) {
                    _remoteControl.value = _remoteControl.value.copy(isLoadingSessions = false)
                }
                false
            }
        } catch (t: Throwable) {
            val e = t.asCoreErrorOrRethrow()
            if (isAuthFailure(e)) {
                if (_remoteControl.value.isLoadingSessions) {
                    _remoteControl.value = _remoteControl.value.copy(isLoadingSessions = false)
                }
                onSessionAuthError(e, expectedGen)
            } else if (writeError && seq >= lastAppliedSyncSeq) {
                val cur = _remoteControl.value
                val canShow = cur.activeSheet != RemoteControlSheet.None || (expectedId != null && cur.activeTarget?.deviceId == expectedId)
                _remoteControl.value = cur.copy(isLoadingSessions = false, error = if (canShow) e.displayMessage() else cur.error)
            } else {
                if (_remoteControl.value.isLoadingSessions && seq == sessionSyncSeq) {
                    _remoteControl.value = _remoteControl.value.copy(isLoadingSessions = false)
                }
                Log.w(TAG, "Remote sessions sync error: ${e.displayMessage()}")
            }
            false
        } finally {
            if (isPollingAllowed && !commandMutex.isLocked && activeDeviceId() != null && commandSyncJob?.isActive != true) {
                syncPoll(gw)
            }
        }
    }

    private fun syncPoll(gw: RemoteControlGateway) {
        if (!isPollingAllowed || _remoteControl.value.activeTarget == null) {
            pollJob?.cancel()
            pollJob = null
            return
        }
        if (pollJob?.isActive == true) return
        pollJob =
            scope.launch {
                while (isActive && isPollingAllowed) {
                    val activeId = activeDeviceId() ?: break
                    delay(pollIntervalMs)
                    if (!isActive || !isPollingAllowed) break
                    val currentId = activeDeviceId() ?: break
                    if (currentId != activeId) continue
                    if (commandMutex.isLocked || commandSyncJob?.isActive == true) continue
                    fetchAndApplySessions(gw, expectedId = currentId, writeError = false)
                }
            }
    }

    private fun clearActiveTarget() {
        pollJob?.cancel()
        pollJob = null
        cancelControllerJobs()
        clearPendingInputState()
        advanceSyncBarrier()
        _remoteControl.value =
            _remoteControl.value.copy(
                activeTarget = null,
                activeSheet = RemoteControlSheet.None,
                isLoadingSessions = false,
                error = null,
            )
    }

    private fun cancelControllerJobs() {
        refreshJob?.cancel()
        refreshJob = null
        commandSyncJob?.cancel()
        commandSyncJob = null
        commandJobs.toList().also { commandJobs.clear() }.forEach(Job::cancel)
    }

    private fun advanceSyncBarrier() {
        sessionSyncSeq += 1L
        lastAppliedSyncSeq = sessionSyncSeq
    }

    private fun clearPendingInputState() {
        pendingSeekItemId = null
        pendingSeekTargetMs = null
        pendingPausedState = null
    }

    private fun mobileGateway(): RemoteControlGateway? = if (isTv()) null else gateway()

    private fun activeDeviceId(): String? = _remoteControl.value.activeTarget?.deviceId

    private fun isAuthFailure(error: Throwable): Boolean = error is ButterfinException.Auth
}

internal fun saturatingAdd(
    a: Long,
    b: Long,
): Long =
    when {
        b > 0L && a > Long.MAX_VALUE - b -> Long.MAX_VALUE
        b < 0L && a < Long.MIN_VALUE - b -> Long.MIN_VALUE
        else -> a + b
    }
