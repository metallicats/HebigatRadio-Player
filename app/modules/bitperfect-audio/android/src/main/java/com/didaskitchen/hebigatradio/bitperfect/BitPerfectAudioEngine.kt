package com.didaskitchen.hebigatradio.bitperfect

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioMixerAttributes
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread

internal data class AudioRouteInfo(
    val outputDeviceName: String,
    val isUsbDac: Boolean,
    val isBluetooth: Boolean,
    val bluetoothCodec: String?,
    val supportsBitPerfectApi: Boolean,
    val supportedSampleRates: List<Int>
)

internal data class PlaybackStatus(
    val state: String, // "idle" | "loading" | "playing" | "paused" | "error"
    val uri: String?,
    val artworkUri: String?,
    val year: String?,
    val positionMs: Long,
    val durationMs: Long,
    val sourceSampleRate: Int,
    val outputSampleRate: Int,
    val bitDepth: Int,
    val channels: Int,
    val mimeType: String,
    val outputDeviceName: String,
    val isUsbDac: Boolean,
    val isBluetooth: Boolean,
    val bluetoothCodec: String?,
    val isBitPerfect: Boolean,
    val evidenceLevel: String, // "bit_perfect_usb" | "bit_perfect_bt" | "direct_pcm" | "android_mixer" | "idle"
    val error: String? = null
)

/**
 * Flick-inspired bit-perfect PCM playback engine for Android.
 *
 * Decodes local (content://, file://) and network (HTTP/HTTPS/SMB loopback) audio
 * directly via MediaExtractor + MediaCodec into raw PCM without Android MediaPlayer
 * resampling, then configures Android 14+ (API 34+) MIXER_BEHAVIOR_BIT_PERFECT on
 * attached USB DACs when supported and writes PCM straight to AudioTrack at the
 * source's native sample rate and bit depth.
 */
internal class BitPerfectAudioEngine(
    private val context: Context,
    private val onStatusChanged: (PlaybackStatus) -> Unit,
    private val onTrackEnded: () -> Unit
) {
    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val btCodecDetector = BluetoothCodecDetector(appContext).also { it.ensureConnected() }

    @Volatile private var playThread: Thread? = null
    private val stopRequested = AtomicBoolean(false)
    private val pauseRequested = AtomicBoolean(false)
    private val seekTargetUs = AtomicLong(-1L)
    private val pauseLock = Object()
    private var wakeLock: PowerManager.WakeLock? = null

    @Volatile private var currentStatus = PlaybackStatus(
        state = "idle",
        uri = null,
        artworkUri = null,
        year = null,
        positionMs = 0L,
        durationMs = 0L,
        sourceSampleRate = 0,
        outputSampleRate = 0,
        bitDepth = 0,
        channels = 0,
        mimeType = "",
        outputDeviceName = getAudioRouteInfo().outputDeviceName,
        isUsbDac = getAudioRouteInfo().isUsbDac,
        isBluetooth = getAudioRouteInfo().isBluetooth,
        bluetoothCodec = getAudioRouteInfo().bluetoothCodec,
        isBitPerfect = false,
        evidenceLevel = "idle"
    )

    fun getStatus(): PlaybackStatus = currentStatus

    fun getAudioRouteInfo(): AudioRouteInfo {
        val outputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        val usbDevice = outputs.firstOrNull { isUsbAudioDevice(it) }
        val btDevice = outputs.firstOrNull { isBluetoothAudioDevice(it) }
        val activeDevice = usbDevice
            ?: btDevice
            ?: outputs.firstOrNull {
                it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                    it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET
            }
            ?: outputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
            ?: outputs.firstOrNull()

        val name = activeDevice?.productName?.toString()?.takeIf { it.isNotBlank() }
            ?: when (activeDevice?.type) {
                AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET -> "USB DAC"
                AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET -> "Wired Headphones"
                AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER -> "Bluetooth Audio"
                else -> "Phone Speaker"
            }

        val isBt = usbDevice == null && btDevice != null
        val btCodec = if (isBt) btCodecDetector.getActiveCodecLabel() else null
        val rates = activeDevice?.sampleRates?.toList()?.filter { it > 0 }?.sorted() ?: emptyList()
        return AudioRouteInfo(
            outputDeviceName = name,
            isUsbDac = usbDevice != null,
            isBluetooth = isBt,
            bluetoothCodec = btCodec,
            supportsBitPerfectApi = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && (usbDevice != null || btDevice != null),
            supportedSampleRates = rates
        )
    }

    @Synchronized
    fun play(uriString: String, headers: Map<String, String> = emptyMap()) {
        stopInternal()
        stopRequested.set(false)
        pauseRequested.set(false)
        seekTargetUs.set(-1L)

        val route = getAudioRouteInfo()
        emitStatus(
            currentStatus.copy(
                state = "loading",
                uri = uriString,
                artworkUri = null,
                year = null,
                positionMs = 0L,
                durationMs = 0L,
                outputDeviceName = route.outputDeviceName,
                isUsbDac = route.isUsbDac,
                isBluetooth = route.isBluetooth,
                bluetoothCodec = route.bluetoothCodec,
                isBitPerfect = false,
                evidenceLevel = "idle",
                error = null
            )
        )

        playThread = thread(isDaemon = true, name = "hebigat-bitperfect-play") {
            runPlaybackLoop(uriString, headers)
        }
    }

    fun pause() {
        if (currentStatus.state != "playing") return
        pauseRequested.set(true)
        emitStatus(currentStatus.copy(state = "paused"))
    }

    fun resume() {
        if (currentStatus.state != "paused") return
        pauseRequested.set(false)
        synchronized(pauseLock) { pauseLock.notifyAll() }
        emitStatus(currentStatus.copy(state = "playing"))
    }

    fun seekTo(positionMs: Long) {
        seekTargetUs.set(positionMs.coerceAtLeast(0L) * 1000L)
        if (pauseRequested.get()) {
            synchronized(pauseLock) { pauseLock.notifyAll() }
        }
    }

    @Synchronized
    fun stop() {
        stopInternal()
        val route = getAudioRouteInfo()
        emitStatus(
            PlaybackStatus(
                state = "idle",
                uri = null,
                artworkUri = null,
                year = null,
                positionMs = 0L,
                durationMs = 0L,
                sourceSampleRate = 0,
                outputSampleRate = 0,
                bitDepth = 0,
                channels = 0,
                mimeType = "",
                outputDeviceName = route.outputDeviceName,
                isUsbDac = route.isUsbDac,
                isBluetooth = route.isBluetooth,
                bluetoothCodec = route.bluetoothCodec,
                isBitPerfect = false,
                evidenceLevel = "idle"
            )
        )
    }

    private fun stopInternal() {
        stopRequested.set(true)
        pauseRequested.set(false)
        synchronized(pauseLock) { pauseLock.notifyAll() }
        val t = playThread
        playThread = null
        if (t != null && t !== Thread.currentThread()) {
            runCatching { t.join(1500) }
        }
        releaseWakeLock()
    }

    private fun runPlaybackLoop(uriString: String, headers: Map<String, String>) {
        var extractor: MediaExtractor? = null
        var codec: MediaCodec? = null
        var track: AudioTrack? = null
        var preferredDevice: AudioDeviceInfo? = null
        var isUsbRoute = false
        var isBtRoute = false
        var audioAttrs: AudioAttributes? = null
        var completedNaturally = false

        acquireWakeLock()
        try {
            extractor = MediaExtractor()
            if (uriString.startsWith("content://")) {
                extractor.setDataSource(appContext, Uri.parse(uriString), headers.ifEmpty { null })
            } else if (uriString.startsWith("http://") || uriString.startsWith("https://")) {
                extractor.setDataSource(uriString, headers)
            } else if (uriString.startsWith("file://")) {
                extractor.setDataSource(Uri.parse(uriString).path ?: uriString)
            } else {
                extractor.setDataSource(uriString)
            }

            var audioTrackIndex = -1
            var inputFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    inputFormat = fmt
                    break
                }
            }
            if (audioTrackIndex < 0 || inputFormat == null) {
                throw IllegalStateException("No audio track found in $uriString")
            }

            extractor.selectTrack(audioTrackIndex)
            val mime = inputFormat.getString(MediaFormat.KEY_MIME) ?: "audio/unknown"
            val durationUs = if (inputFormat.containsKey(MediaFormat.KEY_DURATION)) {
                inputFormat.getLong(MediaFormat.KEY_DURATION)
            } else {
                0L
            }

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(inputFormat, null, null, 0)
            codec.start()

            var sourceRate = inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var pcmEncoding = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N &&
                inputFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)
            ) {
                inputFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)
            } else {
                AudioFormat.ENCODING_PCM_16BIT
            }

            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()
            audioAttrs = attrs

            val outputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            val usbDevice = outputs.firstOrNull { isUsbAudioDevice(it) }
            val btDevice = if (usbDevice == null) outputs.firstOrNull { isBluetoothAudioDevice(it) } else null
            preferredDevice = usbDevice ?: btDevice
            isUsbRoute = usbDevice != null
            isBtRoute = usbDevice == null && btDevice != null

            fun openAudioTrack(rate: Int, ch: Int, encoding: Int): Pair<AudioTrack, Boolean> {
                var bitPerfectLocked = false
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && preferredDevice != null) {
                    bitPerfectLocked = tryLockBitPerfectMixer(attrs, preferredDevice!!, rate, ch, encoding)
                }

                val channelMask = when (ch) {
                    1 -> AudioFormat.CHANNEL_OUT_MONO
                    2 -> AudioFormat.CHANNEL_OUT_STEREO
                    6 -> AudioFormat.CHANNEL_OUT_5POINT1
                    8 -> AudioFormat.CHANNEL_OUT_7POINT1_SURROUND
                    else -> AudioFormat.CHANNEL_OUT_STEREO
                }

                val minBuf = AudioTrack.getMinBufferSize(rate, channelMask, encoding)
                    .coerceAtLeast(8192)
                val bufSize = (minBuf * 4).coerceAtLeast(32768)

                val audioFormat = AudioFormat.Builder()
                    .setSampleRate(rate)
                    .setEncoding(encoding)
                    .setChannelMask(channelMask)
                    .build()

                // PERFORMANCE_MODE_NONE avoids Android's 48kHz fast-mixer resampling,
                // preserving native 44.1kHz/16-bit bit-perfect PCM for Bluetooth aptX Lossless
                // and native hi-res rates for USB DACs.
                val builder = AudioTrack.Builder()
                    .setAudioAttributes(attrs)
                    .setAudioFormat(audioFormat)
                    .setBufferSizeInBytes(bufSize)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    builder.setPerformanceMode(AudioTrack.PERFORMANCE_MODE_NONE)
                }

                val built = builder.build()

                if (preferredDevice != null) {
                    runCatching { built.setPreferredDevice(preferredDevice) }
                }
                built.play()
                return Pair(built, bitPerfectLocked)
            }

            var (builtTrack, bitPerfectLocked) = openAudioTrack(sourceRate, channels, pcmEncoding)
            track = builtTrack

            val route = getAudioRouteInfo()
            val (extractedArtworkUri, extractedYear) = extractEmbeddedInfo(uriString, headers)
            val nativeRateMatched = builtTrack.sampleRate == sourceRate
            val evidence = when {
                isUsbRoute && (bitPerfectLocked || nativeRateMatched) -> "bit_perfect_usb"
                isBtRoute && (bitPerfectLocked || nativeRateMatched) -> "bit_perfect_bt"
                nativeRateMatched -> "direct_pcm"
                else -> "android_mixer"
            }

            emitStatus(
                PlaybackStatus(
                    state = "playing",
                    uri = uriString,
                    artworkUri = extractedArtworkUri,
                    year = extractedYear,
                    positionMs = 0L,
                    durationMs = durationUs / 1000L,
                    sourceSampleRate = sourceRate,
                    outputSampleRate = builtTrack.sampleRate,
                    bitDepth = bitDepthForEncoding(pcmEncoding),
                    channels = channels,
                    mimeType = mime,
                    outputDeviceName = route.outputDeviceName,
                    isUsbDac = isUsbRoute,
                    isBluetooth = isBtRoute,
                    bluetoothCodec = route.bluetoothCodec,
                    isBitPerfect = bitPerfectLocked || ((isUsbRoute || isBtRoute) && nativeRateMatched),
                    evidenceLevel = evidence
                )
            )

            val bufferInfo = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var lastProgressEmitMs = 0L

            while (!stopRequested.get() && !outputDone) {
                // Handle pause
                if (pauseRequested.get()) {
                    runCatching { track?.pause() }
                    synchronized(pauseLock) {
                        while (pauseRequested.get() && !stopRequested.get() && seekTargetUs.get() < 0L) {
                            pauseLock.wait(200)
                        }
                    }
                    if (stopRequested.get()) break
                    if (!pauseRequested.get()) {
                        runCatching { track?.play() }
                    }
                }

                // Handle seek
                val seekUs = seekTargetUs.getAndSet(-1L)
                if (seekUs >= 0L) {
                    extractor.seekTo(seekUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                    codec.flush()
                    track?.pause()
                    track?.flush()
                    if (!pauseRequested.get()) {
                        track?.play()
                    }
                    inputDone = false
                    emitStatus(currentStatus.copy(positionMs = seekUs / 1000L))
                }

                // Feed compressed audio into MediaCodec
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(10_000)
                    if (inIdx >= 0) {
                        val inBuf: ByteBuffer? = codec.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            val sampleSize = extractor.readSampleData(inBuf, 0)
                            if (sampleSize < 0) {
                                codec.queueInputBuffer(
                                    inIdx,
                                    0,
                                    0,
                                    0L,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                )
                                inputDone = true
                            } else {
                                val pts = extractor.sampleTime.coerceAtLeast(0L)
                                codec.queueInputBuffer(inIdx, 0, sampleSize, pts, 0)
                                extractor.advance()
                            }
                        }
                    }
                }

                // Drain decoded PCM from MediaCodec into AudioTrack
                val outIdx = codec.dequeueOutputBuffer(bufferInfo, 10_000)
                when {
                    outIdx >= 0 -> {
                        val outBuf = codec.getOutputBuffer(outIdx)
                        if (outBuf != null && bufferInfo.size > 0 && !stopRequested.get()) {
                            outBuf.position(bufferInfo.offset)
                            outBuf.limit(bufferInfo.offset + bufferInfo.size)
                            val chunk = ByteArray(bufferInfo.size)
                            outBuf.get(chunk)
                            writeFully(track, chunk)
                        }
                        val ptsMs = bufferInfo.presentationTimeUs / 1000L
                        val now = System.currentTimeMillis()
                        if (now - lastProgressEmitMs >= 350L && !stopRequested.get()) {
                            lastProgressEmitMs = now
                            emitStatus(currentStatus.copy(positionMs = ptsMs.coerceAtLeast(0L)))
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                            completedNaturally = !stopRequested.get()
                        }
                    }
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val newFmt = codec.outputFormat
                        val newRate = newFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        val newCh = newFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        val newEnc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N &&
                            newFmt.containsKey(MediaFormat.KEY_PCM_ENCODING)
                        ) {
                            newFmt.getInteger(MediaFormat.KEY_PCM_ENCODING)
                        } else {
                            pcmEncoding
                        }
                        if (newRate != sourceRate || newCh != channels || newEnc != pcmEncoding) {
                            sourceRate = newRate
                            channels = newCh
                            pcmEncoding = newEnc
                            runCatching { track?.stop(); track?.release() }
                            val reopened = openAudioTrack(sourceRate, channels, pcmEncoding)
                            track = reopened.first
                            bitPerfectLocked = reopened.second
                            val newMatched = track!!.sampleRate == sourceRate
                            val newEvidence = when {
                                isUsbRoute && (bitPerfectLocked || newMatched) -> "bit_perfect_usb"
                                isBtRoute && (bitPerfectLocked || newMatched) -> "bit_perfect_bt"
                                newMatched -> "direct_pcm"
                                else -> "android_mixer"
                            }
                            emitStatus(
                                currentStatus.copy(
                                    sourceSampleRate = sourceRate,
                                    outputSampleRate = track!!.sampleRate,
                                    bitDepth = bitDepthForEncoding(pcmEncoding),
                                    channels = channels,
                                    isUsbDac = isUsbRoute,
                                    isBluetooth = isBtRoute,
                                    isBitPerfect = bitPerfectLocked || ((isUsbRoute || isBtRoute) && newMatched),
                                    evidenceLevel = newEvidence
                                )
                            )
                        }
                    }
                }
            }
        } catch (e: Exception) {
            if (!stopRequested.get()) {
                Log.e(TAG, "Bit-perfect playback error", e)
                emitStatus(
                    currentStatus.copy(
                        state = "error",
                        error = e.message ?: "Playback failed"
                    )
                )
            }
        } finally {
            runCatching { track?.stop() }
            runCatching { track?.release() }
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor?.release() }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && preferredDevice != null && audioAttrs != null) {
                runCatching { audioManager.clearPreferredMixerAttributes(audioAttrs!!, preferredDevice!!) }
            }
            releaseWakeLock()
            if (completedNaturally) {
                emitStatus(currentStatus.copy(state = "idle", positionMs = currentStatus.durationMs))
                onTrackEnded()
            }
        }
    }

    private fun writeFully(track: AudioTrack?, data: ByteArray) {
        if (track == null) return
        var offset = 0
        while (offset < data.size && !stopRequested.get()) {
            val written = track.write(data, offset, data.size - offset, AudioTrack.WRITE_BLOCKING)
            if (written <= 0) break
            offset += written
        }
    }

    private fun tryLockBitPerfectMixer(
        attrs: AudioAttributes,
        device: AudioDeviceInfo,
        sampleRate: Int,
        channels: Int,
        pcmEncoding: Int
    ): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return false
        return try {
            val supported = audioManager.getSupportedMixerAttributes(device)
            val exact = supported.firstOrNull { mixer ->
                mixer.mixerBehavior == AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT &&
                    mixer.format.sampleRate == sampleRate &&
                    mixer.format.encoding == pcmEncoding &&
                    mixer.format.channelCount == channels
            } ?: supported.firstOrNull { mixer ->
                mixer.mixerBehavior == AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT &&
                    mixer.format.sampleRate == sampleRate
            } ?: supported.firstOrNull { mixer ->
                // For Bluetooth A2DP (e.g., aptX Lossless at 44.1kHz/16-bit), lock exact
                // sample-rate mixer attributes if bit-perfect mixer behavior isn't advertised.
                mixer.format.sampleRate == sampleRate &&
                    mixer.format.encoding == pcmEncoding
            } ?: return false

            val ok = audioManager.setPreferredMixerAttributes(attrs, device, exact)
            Log.i(TAG, "Mixer lock on ${device.productName} ($sampleRate Hz, enc=$pcmEncoding, behavior=${exact.mixerBehavior}): $ok")
            ok
        } catch (e: Exception) {
            Log.w(TAG, "Could not lock preferred mixer attributes: ${e.message}")
            false
        }
    }

    private fun extractEmbeddedInfo(uriString: String, headers: Map<String, String>): Pair<String?, String?> {
        val mmr = MediaMetadataRetriever()
        return try {
            when {
                uriString.startsWith("content://") -> mmr.setDataSource(appContext, Uri.parse(uriString))
                uriString.startsWith("http://") || uriString.startsWith("https://") ->
                    mmr.setDataSource(uriString, headers)
                uriString.startsWith("file://") -> mmr.setDataSource(Uri.parse(uriString).path ?: uriString)
                else -> mmr.setDataSource(uriString)
            }
            val rawDate = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE)?.trim()
            val rawYear = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_YEAR)?.trim()
            val year = rawDate?.takeIf { it.isNotBlank() && it != "0" }
                ?: rawYear?.takeIf { it.isNotBlank() && it != "0" }

            val pic = mmr.embeddedPicture
            val artUri = if (pic != null && pic.isNotEmpty()) {
                val outFile = File(appContext.cacheDir, "hebigat_cover_${uriString.hashCode()}.jpg")
                FileOutputStream(outFile).use { it.write(pic) }
                Uri.fromFile(outFile).toString()
            } else {
                null
            }
            Pair(artUri, year)
        } catch (_: Exception) {
            Pair(null, null)
        } finally {
            runCatching { mmr.release() }
        }
    }

    private fun isUsbAudioDevice(device: AudioDeviceInfo): Boolean =
        device.type == AudioDeviceInfo.TYPE_USB_DEVICE ||
            device.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && device.type == AudioDeviceInfo.TYPE_USB_ACCESSORY)

    private fun isBluetoothAudioDevice(device: AudioDeviceInfo): Boolean =
        device.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                (device.type == AudioDeviceInfo.TYPE_BLE_HEADSET || device.type == AudioDeviceInfo.TYPE_BLE_SPEAKER))

    private fun bitDepthForEncoding(encoding: Int): Int = when (encoding) {
        AudioFormat.ENCODING_PCM_8BIT -> 8
        AudioFormat.ENCODING_PCM_16BIT -> 16
        AudioFormat.ENCODING_PCM_24BIT_PACKED -> 24
        AudioFormat.ENCODING_PCM_32BIT, AudioFormat.ENCODING_PCM_FLOAT -> 32
        else -> 16
    }

    private fun emitStatus(status: PlaybackStatus) {
        currentStatus = status
        onStatusChanged(status)
    }

    private fun acquireWakeLock() {
        if (wakeLock == null) {
            val pm = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
            wakeLock = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "hebigatradio:bitperfect")?.apply {
                setReferenceCounted(false)
                acquire(6 * 60 * 60 * 1000L)
            }
        }
    }

    private fun releaseWakeLock() {
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
    }

    companion object {
        private const val TAG = "BitPerfectAudio"
    }
}
