package br.com.timachado.neromusic

import android.content.Context
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.DefaultAudioSink
import java.nio.ByteBuffer
import kotlin.math.sqrt

// Short-term RMS control. Only attenuate, never boost silence or exceed full scale.
internal class NeroLevel {
    var gain = 1.0
        private set
    fun reset() { gain = 1.0 }
    fun update(meanSquare: Double, seconds: Double, enabled: Boolean): Double {
        val target = if (enabled && meanSquare > 0) minOf(1.0, 4600.0 / sqrt(meanSquare)) else 1.0
        val time = when {
            !enabled -> 0.04
            target < gain -> 0.18
            else -> 3.0
        }
        gain += (target - gain) * (seconds / (time + seconds))
        if (gain > 0.99999 && target == 1.0) gain = 1.0
        return gain
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private class LevelProcessor(val enabled: () -> Boolean) : BaseAudioProcessor() {
    private val level = NeroLevel()
    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat =
        if (inputAudioFormat.encoding == C.ENCODING_PCM_16BIT) inputAudioFormat else AudioFormat.NOT_SET

    override fun onFlush() = level.reset()
    override fun queueInput(inputBuffer: ByteBuffer) {
        val bytes = inputBuffer.remaining()
        if (bytes == 0) return
        val output = replaceOutputBuffer(bytes)
        val channels = inputAudioFormat.channelCount
        val frames = bytes / (2 * channels)
        val active = enabled()
        if (frames == 0 || (!active && level.gain == 1.0)) {
            output.put(inputBuffer)
        } else {
            var energy = 0.0
            var i = inputBuffer.position()
            while (i + 1 < inputBuffer.limit()) {
                val s = inputBuffer.getShort(i).toDouble()
                energy += s * s
                i += 2
            }
            var gain = level.gain
            val next = level.update(energy / (channels * frames), frames.toDouble() / inputAudioFormat.sampleRate, active)
            val step = (next - gain) / frames
            repeat(frames) {
                gain += step
                repeat(channels) { output.putShort((inputBuffer.short * gain).toInt().toShort()) }
            }
            output.put(inputBuffer)
        }
        output.flip()
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class NeroSoundFactory(context: Context, private val enabled: () -> Boolean) : DefaultRenderersFactory(context) {
    override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioOutputPlaybackParams: Boolean) =
        DefaultAudioSink.Builder(context)
            .setEnableFloatOutput(enableFloatOutput)
            .setEnableAudioOutputPlaybackParameters(enableAudioOutputPlaybackParams)
            .setAudioProcessors(arrayOf(LevelProcessor(enabled)))
            .build()
}
