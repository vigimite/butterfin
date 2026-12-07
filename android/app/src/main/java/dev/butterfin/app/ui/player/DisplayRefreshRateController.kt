package dev.butterfin.app.ui.player

import android.app.Activity
import android.os.Build
import android.util.Log
import android.view.Display
import uniffi.butterfin_core.MatchFrameRateMode
import kotlin.math.abs

private const val TAG = "DisplayRefreshRate"
private const val EXACT_MATCH_TOLERANCE_HZ = 0.05f
private const val NORMALIZED_ERROR_TIE_EPSILON_HZ = 0.0005f
private const val MIN_INTEGER_MULTIPLE = 2
private const val MAX_INTEGER_MULTIPLE = 5
private const val DEFAULT_DISPLAY_MODE_ID = 0

internal data class DisplayModeCandidate(
    val modeId: Int,
    val physicalWidth: Int,
    val physicalHeight: Int,
    val refreshRateHz: Float,
)

internal interface DisplayModeHost {
    fun currentMode(): DisplayModeCandidate?

    fun supportedModes(): List<DisplayModeCandidate>

    fun preferredDisplayModeId(): Int

    fun setPreferredDisplayModeId(modeId: Int)
}

internal fun selectBestDisplayMode(
    currentMode: DisplayModeCandidate,
    supportedModes: List<DisplayModeCandidate>,
    contentFrameRateHz: Float,
): DisplayModeCandidate? {
    if (!contentFrameRateHz.isFinite() || contentFrameRateHz <= 0f) return null

    val sameResolutionModes =
        supportedModes.filter { mode ->
            mode.physicalWidth == currentMode.physicalWidth &&
                mode.physicalHeight == currentMode.physicalHeight &&
                mode.refreshRateHz.isFinite() &&
                mode.refreshRateHz > 0f
        }
    if (sameResolutionModes.isEmpty()) return null

    var bestExact: DisplayModeCandidate? = null
    var bestExactDelta = Float.POSITIVE_INFINITY
    for (mode in sameResolutionModes) {
        val delta = abs(mode.refreshRateHz - contentFrameRateHz)
        if (delta > EXACT_MATCH_TOLERANCE_HZ) continue
        val isBetter =
            when {
                bestExact == null -> true

                delta < bestExactDelta - NORMALIZED_ERROR_TIE_EPSILON_HZ -> true

                abs(delta - bestExactDelta) <= NORMALIZED_ERROR_TIE_EPSILON_HZ -> {
                    mode.modeId == currentMode.modeId && bestExact.modeId != currentMode.modeId
                }

                else -> false
            }
        if (isBetter) {
            bestExact = mode
            bestExactDelta = delta
        }
    }
    if (bestExact != null) return bestExact

    var bestMultiple: DisplayModeCandidate? = null
    var bestMultipleError = Float.POSITIVE_INFINITY
    var bestMultipleFactor = Int.MAX_VALUE
    for (mode in sameResolutionModes) {
        for (factor in MIN_INTEGER_MULTIPLE..MAX_INTEGER_MULTIPLE) {
            val delta = abs(mode.refreshRateHz - contentFrameRateHz * factor)
            if (delta > EXACT_MATCH_TOLERANCE_HZ * factor) continue
            val normalizedError = delta / factor
            val isBetter =
                when {
                    bestMultiple == null -> true

                    normalizedError < bestMultipleError - NORMALIZED_ERROR_TIE_EPSILON_HZ -> true

                    abs(normalizedError - bestMultipleError) <= NORMALIZED_ERROR_TIE_EPSILON_HZ -> {
                        val candidateIsCurrent = mode.modeId == currentMode.modeId
                        val bestIsCurrent = bestMultiple.modeId == currentMode.modeId
                        if (candidateIsCurrent != bestIsCurrent) {
                            candidateIsCurrent
                        } else {
                            factor < bestMultipleFactor
                        }
                    }

                    else -> false
                }
            if (isBetter) {
                bestMultiple = mode
                bestMultipleError = normalizedError
                bestMultipleFactor = factor
            }
        }
    }
    return bestMultiple
}

internal class DisplayRefreshRateController(
    private val host: DisplayModeHost,
) {
    constructor(activityProvider: () -> Activity?) : this(ActivityDisplayModeHost(activityProvider))

    private var appliedModeId: Int? = null
    private var appliedFrameRateHz: Float? = null
    private var pendingRestoreModeId: Int? = null

    fun applyForVideoFrameRate(
        mode: MatchFrameRateMode,
        frameRateHz: Float,
        forceApply: Boolean = false,
    ) {
        when (mode) {
            MatchFrameRateMode.OFF,
            MatchFrameRateMode.SEAMLESS_ONLY,
            -> {
                restore()
                return
            }

            MatchFrameRateMode.ALWAYS -> Unit
        }
        if (!frameRateHz.isFinite() || frameRateHz <= 0f) {
            restore()
            return
        }
        val activeAppliedModeId = appliedModeId
        if (
            !forceApply &&
            activeAppliedModeId != null &&
            appliedFrameRateHz == frameRateHz &&
            host.preferredDisplayModeId() == activeAppliedModeId
        ) {
            return
        }
        val currentMode = host.currentMode() ?: return
        if (pendingRestoreModeId != null && currentMode.modeId != pendingRestoreModeId) {
            pendingRestoreModeId = null
        }
        val selected = selectBestDisplayMode(currentMode, host.supportedModes(), frameRateHz)
        if (selected == null) {
            restore()
            return
        }
        val currentPreferred = host.preferredDisplayModeId()
        if (
            !forceApply &&
            appliedModeId == null &&
            selected.modeId == currentMode.modeId &&
            currentPreferred == DEFAULT_DISPLAY_MODE_ID &&
            pendingRestoreModeId != selected.modeId
        ) {
            return
        }
        if (appliedModeId == selected.modeId && currentPreferred == selected.modeId) {
            appliedFrameRateHz = frameRateHz
            return
        }
        host.setPreferredDisplayModeId(selected.modeId)
        appliedModeId = selected.modeId
        appliedFrameRateHz = frameRateHz
        pendingRestoreModeId = null
    }

    fun restore() {
        val previousAppliedModeId = appliedModeId ?: return
        appliedModeId = null
        appliedFrameRateHz = null
        if (host.preferredDisplayModeId() != DEFAULT_DISPLAY_MODE_ID) {
            host.setPreferredDisplayModeId(DEFAULT_DISPLAY_MODE_ID)
            pendingRestoreModeId = previousAppliedModeId
        }
    }
}

private class ActivityDisplayModeHost(
    private val activityProvider: () -> Activity?,
) : DisplayModeHost {
    override fun currentMode(): DisplayModeCandidate? {
        val activity = activityProvider() ?: return null
        if (activity.isDestroyed || activity.window == null) return null
        return try {
            val display = currentDisplay(activity)
            if (display != null) display.mode.toCandidate() else null
        } catch (e: RuntimeException) {
            Log.w(TAG, "Failed to read current display mode", e)
            null
        }
    }

    override fun supportedModes(): List<DisplayModeCandidate> {
        val activity = activityProvider() ?: return emptyList()
        if (activity.isDestroyed) return emptyList()
        return try {
            val display = currentDisplay(activity)
            if (display != null) display.supportedModes.map { it.toCandidate() } else emptyList()
        } catch (e: RuntimeException) {
            Log.w(TAG, "Failed to read supported display modes", e)
            emptyList()
        }
    }

    override fun preferredDisplayModeId(): Int {
        val activity = activityProvider() ?: return DEFAULT_DISPLAY_MODE_ID
        if (activity.isDestroyed) return DEFAULT_DISPLAY_MODE_ID
        return try {
            val window = activity.window
            if (window != null) window.attributes.preferredDisplayModeId else DEFAULT_DISPLAY_MODE_ID
        } catch (e: RuntimeException) {
            Log.w(TAG, "Failed to read preferred display mode", e)
            DEFAULT_DISPLAY_MODE_ID
        }
    }

    override fun setPreferredDisplayModeId(modeId: Int) {
        val activity = activityProvider() ?: return
        if (activity.isDestroyed) return
        try {
            val window = activity.window ?: return
            val params = window.attributes
            if (params.preferredDisplayModeId == modeId) return
            params.preferredDisplayModeId = modeId
            window.attributes = params
        } catch (e: RuntimeException) {
            Log.w(TAG, "Failed to update preferred display mode", e)
        }
    }
}

private fun currentDisplay(activity: Activity): Display? =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        activity.display
    } else {
        @Suppress("DEPRECATION")
        activity.windowManager.defaultDisplay
    }

private fun Display.Mode.toCandidate(): DisplayModeCandidate =
    DisplayModeCandidate(
        modeId = modeId,
        physicalWidth = physicalWidth,
        physicalHeight = physicalHeight,
        refreshRateHz = refreshRate,
    )
