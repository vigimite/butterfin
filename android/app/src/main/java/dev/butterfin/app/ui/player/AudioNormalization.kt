@file:OptIn(UnstableApi::class)

package dev.butterfin.app.ui.player

import android.media.MediaCodecInfo
import android.media.MediaCodecList
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.StreamMetadata
import androidx.media3.common.audio.AudioProcessor.UnhandledAudioFormatException
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.audio.ChannelMixingMatrix
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioOutputProvider
import androidx.media3.exoplayer.audio.ForwardingAudioOutputProvider
import uniffi.butterfin_core.AudioNormalizationMode
import java.nio.ByteBuffer
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.tanh

private const val MONO_CHANNEL_COUNT = 1
private const val STEREO_CHANNEL_COUNT = 2
private const val SURROUND_5_1_CHANNEL_COUNT = 6
private const val SURROUND_7_1_CHANNEL_COUNT = 8
private const val PCM_16_BYTES_PER_SAMPLE = 2
private const val PCM_FLOAT_BYTES_PER_SAMPLE = 4
private const val PCM_16_INPUT_SCALE = 32768f
private const val PCM_16_INV_INPUT_SCALE = 1f / PCM_16_INPUT_SCALE
private const val PCM_16_OUTPUT_SCALE = 32767f
private const val PCM_16_MIN_FLOAT = -32768f
private const val PCM_16_MAX_FLOAT = 32767f

private const val FRONT_WEIGHT = 0.72f
private const val CENTER_WEIGHT = 1.00f
private const val LFE_WEIGHT = 0.00f
private const val SURROUND_5_1_WEIGHT = 0.50f
private const val SURROUND_7_1_BACK_WEIGHT = 0.35f
private const val SURROUND_7_1_SIDE_WEIGHT = 0.35f
private const val SCALE_5_1 = 1f / (FRONT_WEIGHT + CENTER_WEIGHT + LFE_WEIGHT + SURROUND_5_1_WEIGHT)
private const val SCALE_7_1 =
    1f / (FRONT_WEIGHT + CENTER_WEIGHT + LFE_WEIGHT + SURROUND_7_1_BACK_WEIGHT + SURROUND_7_1_SIDE_WEIGHT)

private const val ENVELOPE_FLOOR = 1e-6f
private const val DB_SCALE = 20.0
private const val LN_10 = 2.302585092994046
private const val DB_PER_LN = DB_SCALE / LN_10
private const val LN_PER_DB = LN_10 / DB_SCALE
private const val GAIN_RECOMPUTE_REL_TOLERANCE = 0.002f
private const val MS_TO_SECONDS = 0.001
internal const val LIMITER_CEILING = 0.89125094f
private const val LIMITER_KNEE_START = 0.75f
private const val LIMITER_HEADROOM = LIMITER_CEILING - LIMITER_KNEE_START
private const val LIMITER_INV_HEADROOM = 1.0 / LIMITER_HEADROOM

private data class CompressorPreset(
    val thresholdDb: Float,
    val ratio: Float,
    val kneeWidthDb: Float,
    val makeupGainDb: Float,
    val attackMs: Float,
    val releaseMs: Float,
) {
    val slope: Float = 1f - (1f / ratio)
    val halfKneeDb: Float = kneeWidthDb * 0.5f
    val invDoubleKneeWidth: Float = 1f / (2f * kneeWidthDb)
    val kneeStartLinear: Float = maxOf(ENVELOPE_FLOOR, exp((thresholdDb - halfKneeDb).toDouble() * LN_PER_DB).toFloat())
    val makeupGainLinear: Float = exp(makeupGainDb.toDouble() * LN_PER_DB).toFloat()
}

private val DIALOGUE_BOOST_PRESET =
    CompressorPreset(
        thresholdDb = -20f,
        ratio = 2.8f,
        kneeWidthDb = 8f,
        makeupGainDb = 5.5f,
        attackMs = 8f,
        releaseMs = 240f,
    )

private val NIGHT_MODE_PRESET =
    CompressorPreset(
        thresholdDb = -26f,
        ratio = 5.5f,
        kneeWidthDb = 10f,
        makeupGainDb = 9.5f,
        attackMs = 6f,
        releaseMs = 260f,
    )

internal val SURROUND_5_1_TO_STEREO_MATRIX: ChannelMixingMatrix =
    ChannelMixingMatrix(
        SURROUND_5_1_CHANNEL_COUNT,
        STEREO_CHANNEL_COUNT,
        floatArrayOf(
            FRONT_WEIGHT * SCALE_5_1,
            0f,
            0f,
            FRONT_WEIGHT * SCALE_5_1,
            CENTER_WEIGHT * SCALE_5_1,
            CENTER_WEIGHT * SCALE_5_1,
            LFE_WEIGHT * SCALE_5_1,
            LFE_WEIGHT * SCALE_5_1,
            SURROUND_5_1_WEIGHT * SCALE_5_1,
            0f,
            0f,
            SURROUND_5_1_WEIGHT * SCALE_5_1,
        ),
    )

internal val SURROUND_7_1_TO_STEREO_MATRIX: ChannelMixingMatrix =
    ChannelMixingMatrix(
        SURROUND_7_1_CHANNEL_COUNT,
        STEREO_CHANNEL_COUNT,
        floatArrayOf(
            FRONT_WEIGHT * SCALE_7_1,
            0f,
            0f,
            FRONT_WEIGHT * SCALE_7_1,
            CENTER_WEIGHT * SCALE_7_1,
            CENTER_WEIGHT * SCALE_7_1,
            LFE_WEIGHT * SCALE_7_1,
            LFE_WEIGHT * SCALE_7_1,
            SURROUND_7_1_BACK_WEIGHT * SCALE_7_1,
            0f,
            0f,
            SURROUND_7_1_BACK_WEIGHT * SCALE_7_1,
            SURROUND_7_1_SIDE_WEIGHT * SCALE_7_1,
            0f,
            0f,
            SURROUND_7_1_SIDE_WEIGHT * SCALE_7_1,
        ),
    )

internal fun downmixMatrixFor(channelCount: Int): ChannelMixingMatrix? =
    when (channelCount) {
        SURROUND_5_1_CHANNEL_COUNT -> SURROUND_5_1_TO_STEREO_MATRIX
        SURROUND_7_1_CHANNEL_COUNT -> SURROUND_7_1_TO_STEREO_MATRIX
        else -> null
    }

internal class DialogueDownmixAudioProcessor(
    initialMode: AudioNormalizationMode = AudioNormalizationMode.OFF,
) : BaseAudioProcessor() {
    @Volatile
    var mode: AudioNormalizationMode = initialMode

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        if (mode == AudioNormalizationMode.OFF) {
            return AudioFormat.NOT_SET
        }
        val matrix = downmixMatrixFor(inputAudioFormat.channelCount) ?: return AudioFormat.NOT_SET
        if (
            inputAudioFormat.sampleRate <= 0 ||
            (
                inputAudioFormat.encoding != C.ENCODING_PCM_16BIT &&
                    inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT
            )
        ) {
            throw UnhandledAudioFormatException(inputAudioFormat)
        }
        return AudioFormat(
            inputAudioFormat.sampleRate,
            matrix.outputChannelCount,
            inputAudioFormat.encoding,
        )
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val matrix = downmixMatrixFor(inputAudioFormat.channelCount) ?: return
        val bytesPerInputFrame = inputAudioFormat.bytesPerFrame
        if (bytesPerInputFrame <= 0) return
        val frameCount = inputBuffer.remaining() / bytesPerInputFrame
        if (frameCount <= 0) return

        val outputBuffer = replaceOutputBuffer(frameCount * outputAudioFormat.bytesPerFrame)
        if (inputAudioFormat.encoding == C.ENCODING_PCM_16BIT) {
            mixPcm16(inputBuffer, outputBuffer, matrix, frameCount)
        } else if (inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT) {
            mixPcmFloat(inputBuffer, outputBuffer, matrix, frameCount)
        }
        outputBuffer.flip()
    }

    private fun mixPcm16(
        inputBuffer: ByteBuffer,
        outputBuffer: ByteBuffer,
        matrix: ChannelMixingMatrix,
        frameCount: Int,
    ) {
        val wFl = matrix.getMixingCoefficient(0, 0)
        val wFr = matrix.getMixingCoefficient(1, 1)
        val wFcL = matrix.getMixingCoefficient(2, 0)
        val wFcR = matrix.getMixingCoefficient(2, 1)
        val wLfeL = matrix.getMixingCoefficient(3, 0)
        val wLfeR = matrix.getMixingCoefficient(3, 1)
        val wRearL = matrix.getMixingCoefficient(4, 0)
        val wRearR = matrix.getMixingCoefficient(5, 1)

        if (matrix.inputChannelCount == SURROUND_5_1_CHANNEL_COUNT) {
            for (frame in 0 until frameCount) {
                val fl = inputBuffer.short.toFloat()
                val fr = inputBuffer.short.toFloat()
                val fc = inputBuffer.short.toFloat()
                val lfe = inputBuffer.short.toFloat()
                val sl = inputBuffer.short.toFloat()
                val sr = inputBuffer.short.toFloat()
                val left = fl * wFl + fc * wFcL + lfe * wLfeL + sl * wRearL
                val right = fr * wFr + fc * wFcR + lfe * wLfeR + sr * wRearR
                outputBuffer.putShort(clampToPcm16(left))
                outputBuffer.putShort(clampToPcm16(right))
            }
        } else {
            val wSideL = matrix.getMixingCoefficient(6, 0)
            val wSideR = matrix.getMixingCoefficient(7, 1)
            for (frame in 0 until frameCount) {
                val fl = inputBuffer.short.toFloat()
                val fr = inputBuffer.short.toFloat()
                val fc = inputBuffer.short.toFloat()
                val lfe = inputBuffer.short.toFloat()
                val bl = inputBuffer.short.toFloat()
                val br = inputBuffer.short.toFloat()
                val sl = inputBuffer.short.toFloat()
                val sr = inputBuffer.short.toFloat()
                val left = fl * wFl + fc * wFcL + lfe * wLfeL + bl * wRearL + sl * wSideL
                val right = fr * wFr + fc * wFcR + lfe * wLfeR + br * wRearR + sr * wSideR
                outputBuffer.putShort(clampToPcm16(left))
                outputBuffer.putShort(clampToPcm16(right))
            }
        }
    }

    private fun mixPcmFloat(
        inputBuffer: ByteBuffer,
        outputBuffer: ByteBuffer,
        matrix: ChannelMixingMatrix,
        frameCount: Int,
    ) {
        val wFl = matrix.getMixingCoefficient(0, 0)
        val wFr = matrix.getMixingCoefficient(1, 1)
        val wFcL = matrix.getMixingCoefficient(2, 0)
        val wFcR = matrix.getMixingCoefficient(2, 1)
        val wLfeL = matrix.getMixingCoefficient(3, 0)
        val wLfeR = matrix.getMixingCoefficient(3, 1)
        val wRearL = matrix.getMixingCoefficient(4, 0)
        val wRearR = matrix.getMixingCoefficient(5, 1)

        if (matrix.inputChannelCount == SURROUND_5_1_CHANNEL_COUNT) {
            for (frame in 0 until frameCount) {
                val fl = sanitizeSample(inputBuffer.float)
                val fr = sanitizeSample(inputBuffer.float)
                val fc = sanitizeSample(inputBuffer.float)
                val lfe = sanitizeSample(inputBuffer.float)
                val sl = sanitizeSample(inputBuffer.float)
                val sr = sanitizeSample(inputBuffer.float)
                val left = (fl * wFl + fc * wFcL + lfe * wLfeL + sl * wRearL).coerceIn(-1f, 1f)
                val right = (fr * wFr + fc * wFcR + lfe * wLfeR + sr * wRearR).coerceIn(-1f, 1f)
                outputBuffer.putFloat(left)
                outputBuffer.putFloat(right)
            }
        } else {
            val wSideL = matrix.getMixingCoefficient(6, 0)
            val wSideR = matrix.getMixingCoefficient(7, 1)
            for (frame in 0 until frameCount) {
                val fl = sanitizeSample(inputBuffer.float)
                val fr = sanitizeSample(inputBuffer.float)
                val fc = sanitizeSample(inputBuffer.float)
                val lfe = sanitizeSample(inputBuffer.float)
                val bl = sanitizeSample(inputBuffer.float)
                val br = sanitizeSample(inputBuffer.float)
                val sl = sanitizeSample(inputBuffer.float)
                val sr = sanitizeSample(inputBuffer.float)
                val left = (fl * wFl + fc * wFcL + lfe * wLfeL + bl * wRearL + sl * wSideL).coerceIn(-1f, 1f)
                val right = (fr * wFr + fc * wFcR + lfe * wLfeR + br * wRearR + sr * wSideR).coerceIn(-1f, 1f)
                outputBuffer.putFloat(left)
                outputBuffer.putFloat(right)
            }
        }
    }
}

internal class DynamicRangeAudioProcessor(
    initialMode: AudioNormalizationMode = AudioNormalizationMode.OFF,
) : BaseAudioProcessor() {
    @Volatile
    var mode: AudioNormalizationMode = initialMode

    private var envelope: Float = 0f
    private var dialogueAttackCoeff: Float = 0f
    private var dialogueReleaseCoeff: Float = 0f
    private var nightAttackCoeff: Float = 0f
    private var nightReleaseCoeff: Float = 0f

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        if (mode == AudioNormalizationMode.OFF) {
            return AudioFormat.NOT_SET
        }
        if (
            inputAudioFormat.sampleRate <= 0 ||
            inputAudioFormat.channelCount <= 0 ||
            (
                inputAudioFormat.encoding != C.ENCODING_PCM_16BIT &&
                    inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT
            )
        ) {
            throw UnhandledAudioFormatException(inputAudioFormat)
        }
        val sampleRate = inputAudioFormat.sampleRate
        dialogueAttackCoeff = timeConstantCoeff(DIALOGUE_BOOST_PRESET.attackMs, sampleRate)
        dialogueReleaseCoeff = timeConstantCoeff(DIALOGUE_BOOST_PRESET.releaseMs, sampleRate)
        nightAttackCoeff = timeConstantCoeff(NIGHT_MODE_PRESET.attackMs, sampleRate)
        nightReleaseCoeff = timeConstantCoeff(NIGHT_MODE_PRESET.releaseMs, sampleRate)
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining <= 0) return

        val preset: CompressorPreset
        val attackCoeff: Float
        val releaseCoeff: Float
        when (mode) {
            AudioNormalizationMode.OFF -> {
                envelope = 0f
                val outputBuffer = replaceOutputBuffer(remaining)
                outputBuffer.put(inputBuffer)
                outputBuffer.flip()
                return
            }

            AudioNormalizationMode.DIALOGUE_BOOST -> {
                preset = DIALOGUE_BOOST_PRESET
                attackCoeff = dialogueAttackCoeff
                releaseCoeff = dialogueReleaseCoeff
            }

            AudioNormalizationMode.NIGHT_MODE -> {
                preset = NIGHT_MODE_PRESET
                attackCoeff = nightAttackCoeff
                releaseCoeff = nightReleaseCoeff
            }
        }

        val bytesPerFrame = inputAudioFormat.bytesPerFrame
        if (bytesPerFrame <= 0) return
        val frameCount = remaining / bytesPerFrame
        if (frameCount <= 0) return

        val channelCount = inputAudioFormat.channelCount
        val outputBuffer = replaceOutputBuffer(frameCount * bytesPerFrame)
        if (inputAudioFormat.encoding == C.ENCODING_PCM_16BIT) {
            processPcm16(
                inputBuffer = inputBuffer,
                outputBuffer = outputBuffer,
                frameCount = frameCount,
                channelCount = channelCount,
                bytesPerFrame = bytesPerFrame,
                preset = preset,
                attackCoeff = attackCoeff,
                releaseCoeff = releaseCoeff,
            )
        } else if (inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT) {
            processPcmFloat(
                inputBuffer = inputBuffer,
                outputBuffer = outputBuffer,
                frameCount = frameCount,
                channelCount = channelCount,
                bytesPerFrame = bytesPerFrame,
                preset = preset,
                attackCoeff = attackCoeff,
                releaseCoeff = releaseCoeff,
            )
        }
        outputBuffer.flip()
    }

    override fun onFlush(streamMetadata: StreamMetadata) {
        envelope = 0f
    }

    override fun onReset() {
        envelope = 0f
        dialogueAttackCoeff = 0f
        dialogueReleaseCoeff = 0f
        nightAttackCoeff = 0f
        nightReleaseCoeff = 0f
    }

    private fun processPcm16(
        inputBuffer: ByteBuffer,
        outputBuffer: ByteBuffer,
        frameCount: Int,
        channelCount: Int,
        bytesPerFrame: Int,
        preset: CompressorPreset,
        attackCoeff: Float,
        releaseCoeff: Float,
    ) {
        var env = envelope
        var cachedGainEnv = -1f
        var cachedGain = preset.makeupGainLinear
        val kneeStartLinear = preset.kneeStartLinear
        val makeupGainLinear = preset.makeupGainLinear

        when (channelCount) {
            STEREO_CHANNEL_COUNT -> {
                for (frame in 0 until frameCount) {
                    val left = inputBuffer.short.toFloat() * PCM_16_INV_INPUT_SCALE
                    val right = inputBuffer.short.toFloat() * PCM_16_INV_INPUT_SCALE
                    val framePeak = maxOf(abs(left), abs(right))
                    val coeff = if (framePeak > env) attackCoeff else releaseCoeff
                    env = framePeak + coeff * (env - framePeak)
                    if (!env.isFinite() || env < 0f) {
                        env = 0f
                    }
                    val gain =
                        if (env <= kneeStartLinear) {
                            cachedGainEnv = -1f
                            makeupGainLinear
                        } else {
                            if (cachedGainEnv < 0f || abs(env - cachedGainEnv) > env * GAIN_RECOMPUTE_REL_TOLERANCE) {
                                cachedGain = computeLinearGainAboveKnee(env, preset)
                                cachedGainEnv = env
                            }
                            cachedGain
                        }
                    outputBuffer.putShort(clampToPcm16(softLimit(left * gain) * PCM_16_OUTPUT_SCALE))
                    outputBuffer.putShort(clampToPcm16(softLimit(right * gain) * PCM_16_OUTPUT_SCALE))
                }
            }

            MONO_CHANNEL_COUNT -> {
                for (frame in 0 until frameCount) {
                    val sample = inputBuffer.short.toFloat() * PCM_16_INV_INPUT_SCALE
                    val framePeak = abs(sample)
                    val coeff = if (framePeak > env) attackCoeff else releaseCoeff
                    env = framePeak + coeff * (env - framePeak)
                    if (!env.isFinite() || env < 0f) {
                        env = 0f
                    }
                    val gain =
                        if (env <= kneeStartLinear) {
                            cachedGainEnv = -1f
                            makeupGainLinear
                        } else {
                            if (cachedGainEnv < 0f || abs(env - cachedGainEnv) > env * GAIN_RECOMPUTE_REL_TOLERANCE) {
                                cachedGain = computeLinearGainAboveKnee(env, preset)
                                cachedGainEnv = env
                            }
                            cachedGain
                        }
                    outputBuffer.putShort(clampToPcm16(softLimit(sample * gain) * PCM_16_OUTPUT_SCALE))
                }
            }

            else -> {
                val startPos = inputBuffer.position()
                for (frame in 0 until frameCount) {
                    val frameOffset = startPos + frame * bytesPerFrame
                    var framePeak = 0f
                    for (ch in 0 until channelCount) {
                        val sample =
                            inputBuffer.getShort(frameOffset + ch * PCM_16_BYTES_PER_SAMPLE).toFloat() *
                                PCM_16_INV_INPUT_SCALE
                        val magnitude = abs(sample)
                        if (magnitude > framePeak) {
                            framePeak = magnitude
                        }
                    }
                    val coeff = if (framePeak > env) attackCoeff else releaseCoeff
                    env = framePeak + coeff * (env - framePeak)
                    if (!env.isFinite() || env < 0f) {
                        env = 0f
                    }
                    val gain =
                        if (env <= kneeStartLinear) {
                            cachedGainEnv = -1f
                            makeupGainLinear
                        } else {
                            if (cachedGainEnv < 0f || abs(env - cachedGainEnv) > env * GAIN_RECOMPUTE_REL_TOLERANCE) {
                                cachedGain = computeLinearGainAboveKnee(env, preset)
                                cachedGainEnv = env
                            }
                            cachedGain
                        }
                    for (ch in 0 until channelCount) {
                        val sample =
                            inputBuffer.getShort(frameOffset + ch * PCM_16_BYTES_PER_SAMPLE).toFloat() *
                                PCM_16_INV_INPUT_SCALE
                        val limited = softLimit(sample * gain)
                        outputBuffer.putShort(clampToPcm16(limited * PCM_16_OUTPUT_SCALE))
                    }
                }
                inputBuffer.position(startPos + frameCount * bytesPerFrame)
            }
        }
        envelope = env
    }

    private fun processPcmFloat(
        inputBuffer: ByteBuffer,
        outputBuffer: ByteBuffer,
        frameCount: Int,
        channelCount: Int,
        bytesPerFrame: Int,
        preset: CompressorPreset,
        attackCoeff: Float,
        releaseCoeff: Float,
    ) {
        var env = envelope
        var cachedGainEnv = -1f
        var cachedGain = preset.makeupGainLinear
        val kneeStartLinear = preset.kneeStartLinear
        val makeupGainLinear = preset.makeupGainLinear

        when (channelCount) {
            STEREO_CHANNEL_COUNT -> {
                for (frame in 0 until frameCount) {
                    val left = sanitizeSample(inputBuffer.float)
                    val right = sanitizeSample(inputBuffer.float)
                    val framePeak = maxOf(abs(left), abs(right))
                    val coeff = if (framePeak > env) attackCoeff else releaseCoeff
                    env = framePeak + coeff * (env - framePeak)
                    if (!env.isFinite() || env < 0f) {
                        env = 0f
                    }
                    val gain =
                        if (env <= kneeStartLinear) {
                            cachedGainEnv = -1f
                            makeupGainLinear
                        } else {
                            if (cachedGainEnv < 0f || abs(env - cachedGainEnv) > env * GAIN_RECOMPUTE_REL_TOLERANCE) {
                                cachedGain = computeLinearGainAboveKnee(env, preset)
                                cachedGainEnv = env
                            }
                            cachedGain
                        }
                    outputBuffer.putFloat(softLimit(left * gain))
                    outputBuffer.putFloat(softLimit(right * gain))
                }
            }

            MONO_CHANNEL_COUNT -> {
                for (frame in 0 until frameCount) {
                    val sample = sanitizeSample(inputBuffer.float)
                    val framePeak = abs(sample)
                    val coeff = if (framePeak > env) attackCoeff else releaseCoeff
                    env = framePeak + coeff * (env - framePeak)
                    if (!env.isFinite() || env < 0f) {
                        env = 0f
                    }
                    val gain =
                        if (env <= kneeStartLinear) {
                            cachedGainEnv = -1f
                            makeupGainLinear
                        } else {
                            if (cachedGainEnv < 0f || abs(env - cachedGainEnv) > env * GAIN_RECOMPUTE_REL_TOLERANCE) {
                                cachedGain = computeLinearGainAboveKnee(env, preset)
                                cachedGainEnv = env
                            }
                            cachedGain
                        }
                    outputBuffer.putFloat(softLimit(sample * gain))
                }
            }

            else -> {
                val startPos = inputBuffer.position()
                for (frame in 0 until frameCount) {
                    val frameOffset = startPos + frame * bytesPerFrame
                    var framePeak = 0f
                    for (ch in 0 until channelCount) {
                        val sample = sanitizeSample(inputBuffer.getFloat(frameOffset + ch * PCM_FLOAT_BYTES_PER_SAMPLE))
                        val magnitude = abs(sample)
                        if (magnitude > framePeak) {
                            framePeak = magnitude
                        }
                    }
                    val coeff = if (framePeak > env) attackCoeff else releaseCoeff
                    env = framePeak + coeff * (env - framePeak)
                    if (!env.isFinite() || env < 0f) {
                        env = 0f
                    }
                    val gain =
                        if (env <= kneeStartLinear) {
                            cachedGainEnv = -1f
                            makeupGainLinear
                        } else {
                            if (cachedGainEnv < 0f || abs(env - cachedGainEnv) > env * GAIN_RECOMPUTE_REL_TOLERANCE) {
                                cachedGain = computeLinearGainAboveKnee(env, preset)
                                cachedGainEnv = env
                            }
                            cachedGain
                        }
                    for (ch in 0 until channelCount) {
                        val sample = sanitizeSample(inputBuffer.getFloat(frameOffset + ch * PCM_FLOAT_BYTES_PER_SAMPLE))
                        outputBuffer.putFloat(softLimit(sample * gain))
                    }
                }
                inputBuffer.position(startPos + frameCount * bytesPerFrame)
            }
        }
        envelope = env
    }
}

internal class AudioNormalizationOutputProvider(
    delegate: AudioOutputProvider,
    initialMode: AudioNormalizationMode,
) : ForwardingAudioOutputProvider(delegate) {
    @Volatile
    var mode: AudioNormalizationMode = initialMode

    private val listeners = CopyOnWriteArrayList<AudioOutputProvider.Listener>()

    override fun addListener(listener: AudioOutputProvider.Listener) {
        listeners.addIfAbsent(listener)
        super.addListener(listener)
    }

    override fun removeListener(listener: AudioOutputProvider.Listener) {
        listeners.remove(listener)
        super.removeListener(listener)
    }

    override fun getFormatSupport(formatConfig: AudioOutputProvider.FormatConfig): AudioOutputProvider.FormatSupport {
        if (
            mode != AudioNormalizationMode.OFF &&
            formatConfig.format.sampleMimeType != MimeTypes.AUDIO_RAW
        ) {
            return AudioOutputProvider.FormatSupport.UNSUPPORTED
        }
        return super.getFormatSupport(formatConfig)
    }

    fun notifyFormatSupportChanged() {
        for (listener in listeners) {
            listener.onFormatSupportChanged()
        }
    }
}

internal class AudioNormalizationPipeline(
    initialMode: AudioNormalizationMode = AudioNormalizationMode.OFF,
) {
    val downmixProcessor: DialogueDownmixAudioProcessor = DialogueDownmixAudioProcessor(initialMode)
    val compressorProcessor: DynamicRangeAudioProcessor = DynamicRangeAudioProcessor(initialMode)

    @Volatile
    var mode: AudioNormalizationMode = initialMode
        private set

    @Volatile
    private var outputProvider: AudioNormalizationOutputProvider? = null

    fun attachOutputProvider(delegate: AudioOutputProvider): AudioOutputProvider {
        val provider = AudioNormalizationOutputProvider(delegate, mode)
        outputProvider = provider
        return provider
    }

    fun setMode(nextMode: AudioNormalizationMode) {
        mode = nextMode
        downmixProcessor.mode = nextMode
        compressorProcessor.mode = nextMode
        outputProvider?.mode = nextMode
    }

    fun notifyFormatSupportChanged() {
        outputProvider?.notifyFormatSupportChanged()
    }
}

@Volatile
private var cachedLocalDecoderMimeTypes: Set<String>? = null

internal fun hasLocalAudioDecoder(
    mimeType: String,
    decoderMimes: Set<String>,
): Boolean {
    val normalized = mimeType.lowercase(Locale.ROOT)
    if (normalized == MimeTypes.AUDIO_RAW) return true
    if (normalized in decoderMimes) return true
    return normalized == MimeTypes.AUDIO_E_AC3_JOC && MimeTypes.AUDIO_E_AC3 in decoderMimes
}

internal fun cachedLocalAudioDecoderMimeTypesOrNull(): Set<String>? = cachedLocalDecoderMimeTypes

internal fun isUsableLocalDecoder(
    codecName: String,
    isEncoder: Boolean,
    mimeType: String,
    requiresSecurePlayback: Boolean,
    maxAudioInputChannelCount: Int? = null,
): Boolean {
    if (isEncoder) return false
    if (requiresSecurePlayback || codecName.endsWith(".secure", ignoreCase = true)) return false
    if (
        mimeType.startsWith("audio/", ignoreCase = true) &&
        maxAudioInputChannelCount != null &&
        maxAudioInputChannelCount < STEREO_CHANNEL_COUNT
    ) {
        return false
    }
    return true
}

internal fun collectLocalDecoderMimeTypes(codecInfos: Array<MediaCodecInfo>): Set<String> =
    buildSet {
        for (info in codecInfos) {
            if (info.isEncoder || info.name.endsWith(".secure", ignoreCase = true)) continue
            for (type in info.supportedTypes) {
                val capabilities =
                    try {
                        info.getCapabilitiesForType(type)
                    } catch (_: IllegalArgumentException) {
                        continue
                    }
                val normalized = type.lowercase(Locale.ROOT)
                val requiresSecure =
                    capabilities.isFeatureRequired(MediaCodecInfo.CodecCapabilities.FEATURE_SecurePlayback)
                val maxAudioChannels =
                    if (normalized.startsWith("audio/")) {
                        capabilities.audioCapabilities?.maxInputChannelCount
                    } else {
                        null
                    }
                if (
                    isUsableLocalDecoder(
                        codecName = info.name,
                        isEncoder = info.isEncoder,
                        mimeType = normalized,
                        requiresSecurePlayback = requiresSecure,
                        maxAudioInputChannelCount = maxAudioChannels,
                    )
                ) {
                    add(normalized)
                }
            }
        }
    }

internal fun queryLocalDecoderMimeTypes(): Set<String> {
    cachedLocalDecoderMimeTypes?.let { return it }
    return try {
        val mimes = collectLocalDecoderMimeTypes(MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos)
        if (mimes.isNotEmpty()) {
            cachedLocalDecoderMimeTypes = mimes
        }
        mimes
    } catch (_: RuntimeException) {
        emptySet()
    }
}

private fun timeConstantCoeff(
    timeMs: Float,
    sampleRate: Int,
): Float = exp(-1.0 / (timeMs.toDouble() * MS_TO_SECONDS * sampleRate.toDouble())).toFloat()

private fun computeLinearGainAboveKnee(
    envelope: Float,
    preset: CompressorPreset,
): Float {
    val levelDb = (ln(envelope.toDouble()) * DB_PER_LN).toFloat()
    val overDb = levelDb - preset.thresholdDb
    val gainReductionDb =
        if (overDb < preset.halfKneeDb) {
            val delta = overDb + preset.halfKneeDb
            preset.slope * delta * delta * preset.invDoubleKneeWidth
        } else {
            preset.slope * overDb
        }
    val totalGainDb = (preset.makeupGainDb - gainReductionDb).toDouble()
    return exp(totalGainDb * LN_PER_DB).toFloat()
}

private fun softLimit(sample: Float): Float {
    val sanitized = sanitizeSample(sample)
    val magnitude = abs(sanitized)
    if (magnitude <= LIMITER_KNEE_START) {
        return sanitized
    }
    val excess = (magnitude - LIMITER_KNEE_START).toDouble()
    val limited = (LIMITER_KNEE_START.toDouble() + LIMITER_HEADROOM.toDouble() * tanh(excess * LIMITER_INV_HEADROOM)).toFloat()
    return if (sanitized < 0f) -limited else limited
}

private fun sanitizeSample(sample: Float): Float = if (sample.isFinite()) sample else 0f

private fun clampToPcm16(value: Float): Short =
    sanitizeSample(value)
        .coerceIn(PCM_16_MIN_FLOAT, PCM_16_MAX_FLOAT)
        .roundToInt()
        .toShort()
