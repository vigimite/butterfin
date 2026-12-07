package dev.butterfin.app.ui

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.StreamMetadata
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import dev.butterfin.app.ui.player.DialogueDownmixAudioProcessor
import dev.butterfin.app.ui.player.DynamicRangeAudioProcessor
import dev.butterfin.app.ui.player.LIMITER_CEILING
import dev.butterfin.app.ui.player.SURROUND_5_1_TO_STEREO_MATRIX
import dev.butterfin.app.ui.player.SURROUND_7_1_TO_STEREO_MATRIX
import dev.butterfin.app.ui.player.hasLocalAudioDecoder
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.butterfin_core.AudioNormalizationMode
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

@OptIn(UnstableApi::class)
class AudioNormalizationTest {
    @Test
    fun surroundMatricesWeightCenterHighestDropLfeAndAvoidClipping() {
        val m51 = SURROUND_5_1_TO_STEREO_MATRIX
        assertEquals(6, m51.inputChannelCount)
        assertEquals(2, m51.outputChannelCount)
        val wFl51 = m51.getMixingCoefficient(0, 0)
        val wFr51 = m51.getMixingCoefficient(1, 1)
        val wFcL51 = m51.getMixingCoefficient(2, 0)
        val wFcR51 = m51.getMixingCoefficient(2, 1)
        val wLfeL51 = m51.getMixingCoefficient(3, 0)
        val wLfeR51 = m51.getMixingCoefficient(3, 1)
        val wSl51 = m51.getMixingCoefficient(4, 0)
        val wSr51 = m51.getMixingCoefficient(5, 1)

        assertEquals(wFl51, wFr51, 1e-6f)
        assertEquals(wFcL51, wFcR51, 1e-6f)
        assertEquals(wSl51, wSr51, 1e-6f)
        assertTrue(wFcL51 > wFl51)
        assertTrue(wFl51 > wSl51)
        assertEquals(0f, wLfeL51, 1e-6f)
        assertEquals(0f, wLfeR51, 1e-6f)
        assertTrue(wFl51 + wFcL51 + wLfeL51 + wSl51 <= 1.0001f)
        assertTrue(wFr51 + wFcR51 + wLfeR51 + wSr51 <= 1.0001f)

        val m71 = SURROUND_7_1_TO_STEREO_MATRIX
        assertEquals(8, m71.inputChannelCount)
        assertEquals(2, m71.outputChannelCount)
        val wFl71 = m71.getMixingCoefficient(0, 0)
        val wFcL71 = m71.getMixingCoefficient(2, 0)
        val wFcR71 = m71.getMixingCoefficient(2, 1)
        val wLfeL71 = m71.getMixingCoefficient(3, 0)
        val wBl71 = m71.getMixingCoefficient(4, 0)
        val wSl71 = m71.getMixingCoefficient(6, 0)

        assertEquals(wFcL71, wFcR71, 1e-6f)
        assertTrue(wFcL71 > wFl71)
        assertTrue(wFl71 > wBl71)
        assertTrue(wFl71 > wSl71)
        assertEquals(0f, wLfeL71, 1e-6f)
        assertTrue(wFl71 + wFcL71 + wLfeL71 + wBl71 + wSl71 <= 1.0001f)
    }

    @Test
    fun downmixProcessorPreservesCenterPriorityDropsLfeAndDoesNotClipOnPcm16AndFloat() {
        verifyDownmixForEncoding(
            channelCount = 6,
            encoding = C.ENCODING_PCM_16BIT,
        )
        verifyDownmixForEncoding(
            channelCount = 6,
            encoding = C.ENCODING_PCM_FLOAT,
        )
        verifyDownmixForEncoding(
            channelCount = 8,
            encoding = C.ENCODING_PCM_16BIT,
        )
        verifyDownmixForEncoding(
            channelCount = 8,
            encoding = C.ENCODING_PCM_FLOAT,
        )
    }

    @Test
    fun downmixProcessorBypassesStereoMonoAndOffMode() {
        val activeDownmix = DialogueDownmixAudioProcessor(AudioNormalizationMode.DIALOGUE_BOOST)
        assertEquals(
            AudioFormat.NOT_SET,
            activeDownmix.configure(AudioFormat(48_000, 2, C.ENCODING_PCM_16BIT)),
        )
        assertFalse(activeDownmix.isActive)

        assertEquals(
            AudioFormat.NOT_SET,
            activeDownmix.configure(AudioFormat(48_000, 1, C.ENCODING_PCM_FLOAT)),
        )
        assertFalse(activeDownmix.isActive)

        val offDownmix = DialogueDownmixAudioProcessor(AudioNormalizationMode.OFF)
        assertEquals(
            AudioFormat.NOT_SET,
            offDownmix.configure(AudioFormat(48_000, 6, C.ENCODING_PCM_16BIT)),
        )
        assertFalse(offDownmix.isActive)

        assertEquals(
            AudioFormat.NOT_SET,
            offDownmix.configure(AudioFormat(48_000, 8, C.ENCODING_PCM_FLOAT)),
        )
        assertFalse(offDownmix.isActive)
    }

    @Test
    fun compressorIsInactiveWhenConfiguredOffAndBitExactWhenSwitchedOffLive() {
        val offProcessor = DynamicRangeAudioProcessor(AudioNormalizationMode.OFF)
        assertEquals(
            AudioFormat.NOT_SET,
            offProcessor.configure(AudioFormat(48_000, 2, C.ENCODING_PCM_16BIT)),
        )
        assertFalse(offProcessor.isActive)

        val pcm16Processor = DynamicRangeAudioProcessor(AudioNormalizationMode.DIALOGUE_BOOST)
        pcm16Processor.configure(AudioFormat(48_000, 2, C.ENCODING_PCM_16BIT))
        pcm16Processor.flush(StreamMetadata.DEFAULT)
        assertTrue(pcm16Processor.isActive)
        pcm16Processor.mode = AudioNormalizationMode.OFF

        val pcm16Input =
            shortArrayOf(0, 1, -1, 1234, -5678, Short.MAX_VALUE, Short.MIN_VALUE, 18000)
        val pcm16Output = runPcm16(pcm16Processor, pcm16Input)
        assertArrayEquals(pcm16Input, pcm16Output)

        val floatProcessor = DynamicRangeAudioProcessor(AudioNormalizationMode.NIGHT_MODE)
        floatProcessor.configure(AudioFormat(48_000, 2, C.ENCODING_PCM_FLOAT))
        floatProcessor.flush(StreamMetadata.DEFAULT)
        floatProcessor.mode = AudioNormalizationMode.OFF

        val floatInput = floatArrayOf(0f, 0.025f, -0.125f, 0.75f, -0.99f, 0.42f)
        val floatOutput = runPcmFloat(floatProcessor, floatInput)
        assertEquals(floatInput.size, floatOutput.size)
        for (i in floatInput.indices) {
            assertEquals(floatInput[i].toRawBits(), floatOutput[i].toRawBits())
        }
    }

    @Test
    fun compressorLiftsQuietDialogueClampsLoudBurstsBelowCeilingAndNightModeCompressesStronger() {
        verifyCompressorDynamicsPcmFloat()
        verifyCompressorDynamicsPcm16()
    }

    @Test
    fun compressorSanitizesNonFiniteAndExtremeSamplesWithoutNanOrClipping() {
        val floatProcessor = DynamicRangeAudioProcessor(AudioNormalizationMode.NIGHT_MODE)
        floatProcessor.configure(AudioFormat(48_000, 2, C.ENCODING_PCM_FLOAT))
        floatProcessor.flush(StreamMetadata.DEFAULT)

        val adversarialFloat =
            floatArrayOf(
                Float.NaN,
                Float.POSITIVE_INFINITY,
                Float.NEGATIVE_INFINITY,
                100f,
                -100f,
                1.0f,
                -1.0f,
                0.05f,
            )
        val floatOut = runPcmFloat(floatProcessor, adversarialFloat)
        assertEquals(adversarialFloat.size, floatOut.size)
        for (sample in floatOut) {
            assertTrue("Expected finite sample, got $sample", sample.isFinite())
            assertTrue("Expected |sample| <= ceiling, got $sample", abs(sample) <= LIMITER_CEILING + 1e-4f)
        }
        assertTrue(floatOut[7] > 0f)

        val pcm16Processor = DynamicRangeAudioProcessor(AudioNormalizationMode.NIGHT_MODE)
        pcm16Processor.configure(AudioFormat(48_000, 2, C.ENCODING_PCM_16BIT))
        pcm16Processor.flush(StreamMetadata.DEFAULT)

        val extremePcm16 =
            shortArrayOf(
                Short.MAX_VALUE,
                Short.MIN_VALUE,
                Short.MAX_VALUE,
                Short.MAX_VALUE,
                Short.MIN_VALUE,
                Short.MIN_VALUE,
            )
        val pcm16Out = runPcm16(pcm16Processor, extremePcm16)
        val maxAllowedShort = (LIMITER_CEILING * 32767f).roundToInt() + 1
        assertTrue(pcm16Out[0] > 0)
        assertTrue(pcm16Out[1] < 0)
        assertTrue(pcm16Out[4] < 0)
        for (sample in pcm16Out) {
            assertTrue("Expected |$sample| <= $maxAllowedShort", abs(sample.toInt()) <= maxAllowedShort)
        }
    }

    @Test
    fun compressorFlushResetsEnvelopeState() {
        val sampleRate = 48_000
        val loudFrames = generateStereoSineFloat(sampleRate, frames = 4_800, amplitude = 0.95f)
        val quietProbe = generateStereoSineFloat(sampleRate, frames = 256, amplitude = 0.03f)

        val withoutFlush = DynamicRangeAudioProcessor(AudioNormalizationMode.NIGHT_MODE)
        withoutFlush.configure(AudioFormat(sampleRate, 2, C.ENCODING_PCM_FLOAT))
        withoutFlush.flush(StreamMetadata.DEFAULT)
        runPcmFloat(withoutFlush, loudFrames)
        val quietAfterLoud = rmsFloat(runPcmFloat(withoutFlush, quietProbe))

        val withFlush = DynamicRangeAudioProcessor(AudioNormalizationMode.NIGHT_MODE)
        withFlush.configure(AudioFormat(sampleRate, 2, C.ENCODING_PCM_FLOAT))
        withFlush.flush(StreamMetadata.DEFAULT)
        runPcmFloat(withFlush, loudFrames)
        withFlush.flush(StreamMetadata.DEFAULT)
        val quietAfterFlush = rmsFloat(runPcmFloat(withFlush, quietProbe))

        val inputQuietRms = rmsFloat(quietProbe)
        assertTrue(quietAfterFlush > quietAfterLoud * 1.5f)
        assertTrue(quietAfterFlush > inputQuietRms * 2.0f)
    }

    @Test
    fun twoStagePipelineDownmixes51AndLevelsIntoCleanStereo() {
        val sampleRate = 48_000
        val frames = 4_800
        val downmix = DialogueDownmixAudioProcessor(AudioNormalizationMode.NIGHT_MODE)
        val compressor = DynamicRangeAudioProcessor(AudioNormalizationMode.NIGHT_MODE)

        val stage1Out = downmix.configure(AudioFormat(sampleRate, 6, C.ENCODING_PCM_FLOAT))
        assertEquals(2, stage1Out.channelCount)
        assertTrue(downmix.isActive)
        val stage2Out = compressor.configure(stage1Out)
        assertEquals(2, stage2Out.channelCount)
        assertTrue(compressor.isActive)
        downmix.flush(StreamMetadata.DEFAULT)
        compressor.flush(StreamMetadata.DEFAULT)

        val input51 = FloatArray(frames * 6)
        for (i in 0 until frames) {
            val phase = (2.0 * PI * 440.0 * i / sampleRate).toFloat()
            val sample = sin(phase) * 0.95f
            val base = i * 6
            input51[base] = sample
            input51[base + 1] = sample
            input51[base + 2] = sample
            input51[base + 3] = sample
            input51[base + 4] = sample
            input51[base + 5] = sample
        }
        val stereoDownmixed = runPcmFloat(downmix, input51)
        assertEquals(frames * 2, stereoDownmixed.size)
        val stereoLeveled = runPcmFloat(compressor, stereoDownmixed)
        assertEquals(frames * 2, stereoLeveled.size)

        var maxPeak = 0f
        for (s in stereoLeveled) {
            assertTrue(s.isFinite())
            maxPeak = maxOf(maxPeak, abs(s))
        }
        assertTrue(maxPeak > 0.1f)
        assertTrue(maxPeak <= LIMITER_CEILING + 1e-4f)
    }

    @Test
    fun compressorOffBypassesHighBitDepthPcmWithoutError() {
        val processor = DynamicRangeAudioProcessor(AudioNormalizationMode.OFF)
        assertEquals(
            AudioFormat.NOT_SET,
            processor.configure(AudioFormat(48_000, 2, C.ENCODING_PCM_24BIT)),
        )
        assertFalse(processor.isActive)

        assertEquals(
            AudioFormat.NOT_SET,
            processor.configure(AudioFormat(96_000, 6, C.ENCODING_PCM_32BIT)),
        )
        assertFalse(processor.isActive)
    }

    @Test
    fun compressorStereoLinkPreservesLeftRightRatioOnAsymmetricStereo() {
        val sampleRate = 48_000
        val frames = 9_600
        val asymmetric = FloatArray(frames * 2)
        for (i in 0 until frames) {
            val wave = sin(2.0 * PI * 440.0 * i / sampleRate).toFloat()
            asymmetric[i * 2] = wave * 0.30f
            asymmetric[i * 2 + 1] = wave * 0.03f
        }

        for (mode in listOf(AudioNormalizationMode.DIALOGUE_BOOST, AudioNormalizationMode.NIGHT_MODE)) {
            val output = processFloatSignal(mode, sampleRate, asymmetric)
            var checkedSamples = 0
            for (i in (frames / 2) until frames) {
                val left = output[i * 2]
                val right = output[i * 2 + 1]
                if (abs(right) > 1e-3f) {
                    assertEquals(10.0f, left / right, 1e-3f)
                    checkedSamples += 1
                }
            }
            assertTrue(checkedSamples > 1_000)
        }
    }

    @Test
    fun downmixProcessorHandlesAllChannelShortMinValueWithoutOverflow() {
        for (channelCount in listOf(6, 8)) {
            val processor = DialogueDownmixAudioProcessor(AudioNormalizationMode.DIALOGUE_BOOST)
            val outFormat = processor.configure(AudioFormat(48_000, channelCount, C.ENCODING_PCM_16BIT))
            assertEquals(2, outFormat.channelCount)
            processor.flush(StreamMetadata.DEFAULT)

            val allMin = ShortArray(channelCount * 4) { Short.MIN_VALUE }
            val out = runPcm16(processor, allMin)
            assertEquals(8, out.size)
            for (sample in out) {
                assertTrue("Expected negative sample without wrap, got $sample", sample < -28_000)
            }
        }
    }

    @Test
    fun hasLocalAudioDecoderHandlesRawAndEac3JocFallback() {
        assertTrue(hasLocalAudioDecoder(MimeTypes.AUDIO_RAW, emptySet()))
        assertTrue(hasLocalAudioDecoder(MimeTypes.AUDIO_E_AC3_JOC, setOf(MimeTypes.AUDIO_E_AC3)))
        assertTrue(hasLocalAudioDecoder("AUDIO/EAC3-JOC", setOf(MimeTypes.AUDIO_E_AC3)))
        assertFalse(hasLocalAudioDecoder(MimeTypes.AUDIO_DTS, setOf(MimeTypes.AUDIO_AAC, MimeTypes.AUDIO_E_AC3)))
    }

    @Test
    fun compressorMonoStereoAndMultichannelPathsPreserveAccuracyAndParity() {
        val sampleRate = 48_000
        val frames = 12_000
        val monoInput =
            FloatArray(frames) { index ->
                val amp =
                    when {
                        index < 2_400 -> 0.03f
                        index < 4_800 -> 0.92f
                        index < 8_400 -> 0.25f
                        else -> 0.04f
                    }
                (sin(2.0 * PI * 440.0 * index / sampleRate) * amp).toFloat()
            }
        val monoPcm16 = ShortArray(frames) { (monoInput[it] * 32767f).roundToInt().toShort() }

        for (mode in listOf(AudioNormalizationMode.DIALOGUE_BOOST, AudioNormalizationMode.NIGHT_MODE)) {
            val referenceFloat = referenceCompressMonoFloat(mode, sampleRate, monoInput)
            val monoFloatOut = processChannelFloat(mode, sampleRate, channelCount = 1, mono = monoInput)
            val stereoFloatOut = processChannelFloat(mode, sampleRate, channelCount = 2, mono = monoInput)
            val quadFloatOut = processChannelFloat(mode, sampleRate, channelCount = 4, mono = monoInput)

            assertEquals(frames, monoFloatOut.size)
            assertEquals(frames * 2, stereoFloatOut.size)
            assertEquals(frames * 4, quadFloatOut.size)

            for (i in 0 until frames) {
                val sample = monoFloatOut[i]
                assertTrue(sample.isFinite())
                assertTrue(abs(sample) <= LIMITER_CEILING + 1e-4f)
                assertEquals(referenceFloat[i], sample, 0.004f)
                assertEquals(sample.toRawBits(), stereoFloatOut[i * 2].toRawBits())
                assertEquals(sample.toRawBits(), stereoFloatOut[i * 2 + 1].toRawBits())
                assertEquals(sample.toRawBits(), quadFloatOut[i * 4].toRawBits())
                assertEquals(sample.toRawBits(), quadFloatOut[i * 4 + 3].toRawBits())
            }

            val monoPcm16Out = processChannelPcm16(mode, sampleRate, channelCount = 1, mono = monoPcm16)
            val stereoPcm16Out = processChannelPcm16(mode, sampleRate, channelCount = 2, mono = monoPcm16)
            val quadPcm16Out = processChannelPcm16(mode, sampleRate, channelCount = 4, mono = monoPcm16)

            assertEquals(frames, monoPcm16Out.size)
            assertEquals(frames * 2, stereoPcm16Out.size)
            assertEquals(frames * 4, quadPcm16Out.size)

            for (i in 0 until frames) {
                val sample = monoPcm16Out[i]
                assertEquals(sample, stereoPcm16Out[i * 2])
                assertEquals(sample, stereoPcm16Out[i * 2 + 1])
                assertEquals(sample, quadPcm16Out[i * 4])
                assertEquals(sample, quadPcm16Out[i * 4 + 3])
            }
        }
    }

    private fun processChannelFloat(
        mode: AudioNormalizationMode,
        sampleRate: Int,
        channelCount: Int,
        mono: FloatArray,
    ): FloatArray {
        val interleaved = FloatArray(mono.size * channelCount) { idx -> mono[idx / channelCount] }
        val processor = DynamicRangeAudioProcessor(mode)
        processor.configure(AudioFormat(sampleRate, channelCount, C.ENCODING_PCM_FLOAT))
        processor.flush(StreamMetadata.DEFAULT)
        return runPcmFloat(processor, interleaved)
    }

    private fun processChannelPcm16(
        mode: AudioNormalizationMode,
        sampleRate: Int,
        channelCount: Int,
        mono: ShortArray,
    ): ShortArray {
        val interleaved = ShortArray(mono.size * channelCount) { idx -> mono[idx / channelCount] }
        val processor = DynamicRangeAudioProcessor(mode)
        processor.configure(AudioFormat(sampleRate, channelCount, C.ENCODING_PCM_16BIT))
        processor.flush(StreamMetadata.DEFAULT)
        return runPcm16(processor, interleaved)
    }

    private fun referenceCompressMonoFloat(
        mode: AudioNormalizationMode,
        sampleRate: Int,
        mono: FloatArray,
    ): FloatArray {
        val thresholdDb: Float
        val ratio: Float
        val kneeWidthDb: Float
        val makeupGainDb: Float
        val attackMs: Float
        val releaseMs: Float
        when (mode) {
            AudioNormalizationMode.OFF -> {
                return mono.copyOf()
            }

            AudioNormalizationMode.DIALOGUE_BOOST -> {
                thresholdDb = -20f
                ratio = 2.8f
                kneeWidthDb = 8f
                makeupGainDb = 5.5f
                attackMs = 8f
                releaseMs = 240f
            }

            AudioNormalizationMode.NIGHT_MODE -> {
                thresholdDb = -26f
                ratio = 5.5f
                kneeWidthDb = 10f
                makeupGainDb = 9.5f
                attackMs = 6f
                releaseMs = 260f
            }
        }
        val slope = 1f - (1f / ratio)
        val halfKneeDb = kneeWidthDb * 0.5f
        val kneeStartLinear = maxOf(1e-6f, 10.0.pow((thresholdDb - halfKneeDb).toDouble() / 20.0).toFloat())
        val makeupGainLinear = 10.0.pow(makeupGainDb.toDouble() / 20.0).toFloat()
        val attackCoeff = exp(-1.0 / (attackMs.toDouble() * 0.001 * sampleRate.toDouble())).toFloat()
        val releaseCoeff = exp(-1.0 / (releaseMs.toDouble() * 0.001 * sampleRate.toDouble())).toFloat()
        val limiterKneeStart = 0.75f
        val limiterHeadroom = (LIMITER_CEILING - limiterKneeStart).toDouble()

        val out = FloatArray(mono.size)
        var env = 0f
        for (i in mono.indices) {
            val sample = mono[i]
            val peak = abs(sample)
            val coeff = if (peak > env) attackCoeff else releaseCoeff
            env = peak + coeff * (env - peak)
            val gain =
                if (env <= kneeStartLinear) {
                    makeupGainLinear
                } else {
                    val levelDb = (20.0 * log10(env.toDouble())).toFloat()
                    val overDb = levelDb - thresholdDb
                    val reductionDb =
                        if (overDb < halfKneeDb) {
                            val delta = overDb + halfKneeDb
                            slope * delta * delta / (2f * kneeWidthDb)
                        } else {
                            slope * overDb
                        }
                    10.0.pow((makeupGainDb - reductionDb).toDouble() / 20.0).toFloat()
                }
            val scaled = sample * gain
            val magnitude = abs(scaled)
            out[i] =
                if (magnitude <= limiterKneeStart) {
                    scaled
                } else {
                    val excess = (magnitude - limiterKneeStart).toDouble()
                    val limited = (limiterKneeStart.toDouble() + limiterHeadroom * tanh(excess / limiterHeadroom)).toFloat()
                    if (scaled < 0f) -limited else limited
                }
        }
        return out
    }

    private fun verifyDownmixForEncoding(
        channelCount: Int,
        encoding: Int,
    ) {
        val processor = DialogueDownmixAudioProcessor(AudioNormalizationMode.DIALOGUE_BOOST)
        val outFormat = processor.configure(AudioFormat(48_000, channelCount, encoding))
        assertEquals(2, outFormat.channelCount)
        assertEquals(encoding, outFormat.encoding)
        assertTrue(processor.isActive)
        processor.flush(StreamMetadata.DEFAULT)

        val frameCount = 6
        val impulses = FloatArray(frameCount * channelCount)
        impulses[0 * channelCount + 2] = 0.8f
        impulses[1 * channelCount + 0] = 0.8f
        impulses[2 * channelCount + 4] = 0.8f
        impulses[3 * channelCount + 3] = 0.8f
        for (ch in 0 until channelCount) {
            impulses[4 * channelCount + ch] = 1.0f
            impulses[5 * channelCount + ch] = -1.0f
        }

        val stereo =
            if (encoding == C.ENCODING_PCM_16BIT) {
                val inputShorts =
                    ShortArray(impulses.size) { idx ->
                        (impulses[idx] * 32767f).roundToInt().toShort()
                    }
                val outputShorts = runPcm16(processor, inputShorts)
                FloatArray(outputShorts.size) { idx -> outputShorts[idx].toFloat() / 32767f }
            } else {
                runPcmFloat(processor, impulses)
            }

        assertEquals(frameCount * 2, stereo.size)
        val centerL = stereo[0]
        val centerR = stereo[1]
        val frontL = stereo[2]
        val frontR = stereo[3]
        val surroundL = stereo[4]
        val surroundR = stereo[5]
        val lfeL = stereo[6]
        val lfeR = stereo[7]
        val fullPosL = stereo[8]
        val fullPosR = stereo[9]
        val fullNegL = stereo[10]
        val fullNegR = stereo[11]

        assertEquals(centerL, centerR, 1e-3f)
        assertTrue(centerL > frontL)
        assertTrue(frontL > surroundL)
        assertEquals(0f, frontR, 1e-3f)
        assertEquals(0f, surroundR, 1e-3f)
        assertEquals(0f, lfeL, 1e-3f)
        assertEquals(0f, lfeR, 1e-3f)
        assertTrue(fullPosL > 0.9f && fullPosL <= 1.0001f)
        assertTrue(fullPosR > 0.9f && fullPosR <= 1.0001f)
        assertTrue(fullNegL < -0.9f && fullNegL >= -1.0001f)
        assertTrue(fullNegR < -0.9f && fullNegR >= -1.0001f)
    }

    private fun verifyCompressorDynamicsPcmFloat() {
        val sampleRate = 48_000
        val quietInput = generateStereoSineFloat(sampleRate, frames = 9_600, amplitude = 0.03f)
        val loudInput = generateStereoSineFloat(sampleRate, frames = 9_600, amplitude = 0.95f)
        val quietInRms = rmsTailFloat(quietInput)
        val loudInRms = rmsTailFloat(loudInput)

        val dialogueQuiet = processFloatSignal(AudioNormalizationMode.DIALOGUE_BOOST, sampleRate, quietInput)
        val nightQuiet = processFloatSignal(AudioNormalizationMode.NIGHT_MODE, sampleRate, quietInput)
        val dialogueLoud = processFloatSignal(AudioNormalizationMode.DIALOGUE_BOOST, sampleRate, loudInput)
        val nightLoud = processFloatSignal(AudioNormalizationMode.NIGHT_MODE, sampleRate, loudInput)

        val dialogueQuietRms = rmsTailFloat(dialogueQuiet)
        val nightQuietRms = rmsTailFloat(nightQuiet)
        val dialogueLoudRms = rmsTailFloat(dialogueLoud)
        val nightLoudRms = rmsTailFloat(nightLoud)

        assertTrue(dialogueQuietRms > quietInRms * 1.5f)
        assertTrue(nightQuietRms > dialogueQuietRms)
        assertTrue(dialogueLoudRms < loudInRms)
        assertTrue(nightLoudRms < dialogueLoudRms)

        val originalRange = loudInRms / quietInRms
        val dialogueRange = dialogueLoudRms / dialogueQuietRms
        val nightRange = nightLoudRms / nightQuietRms
        assertTrue(dialogueRange < originalRange)
        assertTrue(nightRange < dialogueRange)

        for (sample in dialogueLoud) {
            assertTrue(sample.isFinite())
            assertTrue(abs(sample) <= LIMITER_CEILING + 1e-4f)
        }
        for (sample in nightLoud) {
            assertTrue(sample.isFinite())
            assertTrue(abs(sample) <= LIMITER_CEILING + 1e-4f)
        }
    }

    private fun verifyCompressorDynamicsPcm16() {
        val sampleRate = 48_000
        val quietFloat = generateStereoSineFloat(sampleRate, frames = 9_600, amplitude = 0.03f)
        val loudFloat = generateStereoSineFloat(sampleRate, frames = 9_600, amplitude = 0.95f)
        val quietInput = ShortArray(quietFloat.size) { (quietFloat[it] * 32767f).roundToInt().toShort() }
        val loudInput = ShortArray(loudFloat.size) { (loudFloat[it] * 32767f).roundToInt().toShort() }
        val quietInRms = rmsTailPcm16(quietInput)
        val loudInRms = rmsTailPcm16(loudInput)

        val dialogueQuiet = processPcm16Signal(AudioNormalizationMode.DIALOGUE_BOOST, sampleRate, quietInput)
        val nightQuiet = processPcm16Signal(AudioNormalizationMode.NIGHT_MODE, sampleRate, quietInput)
        val dialogueLoud = processPcm16Signal(AudioNormalizationMode.DIALOGUE_BOOST, sampleRate, loudInput)
        val nightLoud = processPcm16Signal(AudioNormalizationMode.NIGHT_MODE, sampleRate, loudInput)

        val dialogueQuietRms = rmsTailPcm16(dialogueQuiet)
        val nightQuietRms = rmsTailPcm16(nightQuiet)
        val dialogueLoudRms = rmsTailPcm16(dialogueLoud)
        val nightLoudRms = rmsTailPcm16(nightLoud)

        assertTrue(dialogueQuietRms > quietInRms * 1.5f)
        assertTrue(nightQuietRms > dialogueQuietRms)
        assertTrue(dialogueLoudRms < loudInRms)
        assertTrue(nightLoudRms < dialogueLoudRms)

        val maxAllowedShort = (LIMITER_CEILING * 32767f).roundToInt() + 1
        for (sample in dialogueLoud) {
            assertTrue(abs(sample.toInt()) <= maxAllowedShort)
        }
        for (sample in nightLoud) {
            assertTrue(abs(sample.toInt()) <= maxAllowedShort)
        }
    }

    private fun processFloatSignal(
        mode: AudioNormalizationMode,
        sampleRate: Int,
        input: FloatArray,
    ): FloatArray {
        val processor = DynamicRangeAudioProcessor(mode)
        processor.configure(AudioFormat(sampleRate, 2, C.ENCODING_PCM_FLOAT))
        processor.flush(StreamMetadata.DEFAULT)
        return runPcmFloat(processor, input)
    }

    private fun processPcm16Signal(
        mode: AudioNormalizationMode,
        sampleRate: Int,
        input: ShortArray,
    ): ShortArray {
        val processor = DynamicRangeAudioProcessor(mode)
        processor.configure(AudioFormat(sampleRate, 2, C.ENCODING_PCM_16BIT))
        processor.flush(StreamMetadata.DEFAULT)
        return runPcm16(processor, input)
    }

    private fun runPcm16(
        processor: BaseAudioProcessor,
        samples: ShortArray,
    ): ShortArray {
        val inBuffer =
            ByteBuffer
                .allocateDirect(samples.size * 2)
                .order(ByteOrder.nativeOrder())
        for (sample in samples) {
            inBuffer.putShort(sample)
        }
        inBuffer.flip()
        processor.queueInput(inBuffer)
        val outBuffer = processor.output
        val count = outBuffer.remaining() / 2
        val result = ShortArray(count)
        for (i in 0 until count) {
            result[i] = outBuffer.short
        }
        return result
    }

    private fun runPcmFloat(
        processor: BaseAudioProcessor,
        samples: FloatArray,
    ): FloatArray {
        val inBuffer =
            ByteBuffer
                .allocateDirect(samples.size * 4)
                .order(ByteOrder.nativeOrder())
        for (sample in samples) {
            inBuffer.putFloat(sample)
        }
        inBuffer.flip()
        processor.queueInput(inBuffer)
        val outBuffer = processor.output
        val count = outBuffer.remaining() / 4
        val result = FloatArray(count)
        for (i in 0 until count) {
            result[i] = outBuffer.float
        }
        return result
    }

    private fun generateStereoSineFloat(
        sampleRate: Int,
        frames: Int,
        amplitude: Float,
    ): FloatArray {
        val out = FloatArray(frames * 2)
        for (i in 0 until frames) {
            val value = (sin(2.0 * PI * 440.0 * i / sampleRate) * amplitude).toFloat()
            out[i * 2] = value
            out[i * 2 + 1] = value
        }
        return out
    }

    private fun rmsFloat(samples: FloatArray): Float {
        var sumSq = 0.0
        for (s in samples) {
            sumSq += s.toDouble() * s.toDouble()
        }
        return sqrt(sumSq / samples.size.coerceAtLeast(1)).toFloat()
    }

    private fun rmsTailFloat(samples: FloatArray): Float {
        val start = samples.size / 2
        var sumSq = 0.0
        val count = (samples.size - start).coerceAtLeast(1)
        for (i in start until samples.size) {
            val v = samples[i].toDouble()
            sumSq += v * v
        }
        return sqrt(sumSq / count).toFloat()
    }

    private fun rmsTailPcm16(samples: ShortArray): Float {
        val start = samples.size / 2
        var sumSq = 0.0
        val count = (samples.size - start).coerceAtLeast(1)
        for (i in start until samples.size) {
            val v = samples[i].toDouble() / 32768.0
            sumSq += v * v
        }
        return sqrt(sumSq / count).toFloat()
    }
}
