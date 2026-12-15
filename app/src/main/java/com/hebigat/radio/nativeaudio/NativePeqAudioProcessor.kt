package com.hebigat.radio.nativeaudio

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer

/**
 * Real-time Media3 AudioProcessor bridging decoded PCM16 / Float buffers directly into
 * the C++ 64-bit floating-point biquad PEQ + ReplayGain filter bank via zero-copy direct ByteBuffers.
 */
@OptIn(UnstableApi::class)
class NativePeqAudioProcessor : BaseAudioProcessor() {

    override fun onConfigure(
        inputAudioFormat: AudioProcessor.AudioFormat
    ): AudioProcessor.AudioFormat {
        val encoding = inputAudioFormat.encoding
        if (encoding != C.ENCODING_PCM_16BIT && encoding != C.ENCODING_PCM_FLOAT) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        NativeAudioEngineBridge.setExternalPcmFormat(inputAudioFormat.sampleRate)
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return

        val outputBuffer = replaceOutputBuffer(remaining)
        outputBuffer.put(inputBuffer)
        outputBuffer.flip()

        val channels = inputAudioFormat.channelCount
        if (channels > 0 && NativeAudioEngineBridge.isNativeLoaded) {
            when (inputAudioFormat.encoding) {
                C.ENCODING_PCM_16BIT -> {
                    val frameCount = remaining / (2 * channels)
                    NativeAudioEngineBridge.processDirectPcm16(
                        directBuffer = outputBuffer,
                        byteOffset = 0,
                        frameCount = frameCount,
                        channelCount = channels
                    )
                }
                C.ENCODING_PCM_FLOAT -> {
                    val frameCount = remaining / (4 * channels)
                    NativeAudioEngineBridge.processDirectFloat(
                        directBuffer = outputBuffer,
                        byteOffset = 0,
                        frameCount = frameCount,
                        channelCount = channels
                    )
                }
            }
        }
    }

    override fun onFlush() {
        NativeAudioEngineBridge.resetPeqState()
    }
}
