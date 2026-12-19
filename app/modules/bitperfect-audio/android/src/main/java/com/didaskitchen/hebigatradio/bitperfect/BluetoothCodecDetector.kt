package com.didaskitchen.hebigatradio.bitperfect

import android.annotation.SuppressLint
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothCodecConfig
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log

/**
 * Detects the active Bluetooth A2DP audio codec on Android, including Qualcomm
 * aptX variants: aptX (Classic), aptX Low Latency, aptX HD, aptX Adaptive, and
 * aptX Lossless, as well as LDAC, LHDC, LC3, Opus, AAC, and SBC.
 */
internal class BluetoothCodecDetector(context: Context) {
    private val appContext = context.applicationContext

    @Volatile private var a2dpProxy: BluetoothA2dp? = null
    @Volatile private var proxyRequested = false

    private val profileListener = object : BluetoothProfile.ServiceListener {
        override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
            if (profile == BluetoothProfile.A2DP) {
                a2dpProxy = proxy as? BluetoothA2dp
            }
        }

        override fun onServiceDisconnected(profile: Int) {
            if (profile == BluetoothProfile.A2DP) {
                a2dpProxy = null
                proxyRequested = false
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun ensureConnected() {
        if (a2dpProxy != null || proxyRequested) return
        if (!hasBluetoothPermission()) return
        runCatching {
            val bm = appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            val adapter: BluetoothAdapter? = bm?.adapter
            if (adapter != null && adapter.isEnabled) {
                proxyRequested = adapter.getProfileProxy(appContext, profileListener, BluetoothProfile.A2DP)
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun getActiveCodecLabel(): String? {
        ensureConnected()
        if (!hasBluetoothPermission()) return null
        val proxy = a2dpProxy ?: return null

        return try {
            val activeDevice: BluetoothDevice? = runCatching {
                val m = BluetoothA2dp::class.java.getMethod("getActiveDevice")
                m.invoke(proxy) as? BluetoothDevice
            }.getOrNull() ?: proxy.connectedDevices?.firstOrNull()

            if (activeDevice == null) return null

            val status = runCatching {
                val m = BluetoothA2dp::class.java.getMethod("getCodecStatus", BluetoothDevice::class.java)
                m.invoke(proxy, activeDevice)
            }.getOrNull() ?: return null

            val codecConfig = runCatching {
                val m = status.javaClass.getMethod("getCodecConfig")
                m.invoke(status) as? BluetoothCodecConfig
            }.getOrNull() ?: return null

            classifyCodec(codecConfig)
        } catch (e: Exception) {
            Log.d(TAG, "Bluetooth codec query unavailable: ${e.message}")
            null
        }
    }

    private fun classifyCodec(config: BluetoothCodecConfig): String {
        val codecType = config.codecType
        val codecName = runCatching {
            val m = BluetoothCodecConfig::class.java.getMethod("getCodecName")
            (m.invoke(config) as? String).orEmpty()
        }.getOrDefault("")
        val rawText = "$codecName ${config}".lowercase()

        val specific1 = runCatching { config.codecSpecific1 }.getOrDefault(0L)
        val specific4 = runCatching { config.codecSpecific4 }.getOrDefault(0L)

        // 1. Check explicit Qualcomm / AOSP codec names first
        return when {
            rawText.contains("aptx lossless") || rawText.contains("aptx_lossless") -> "aptX Lossless"
            rawText.contains("aptx adaptive") || rawText.contains("aptx_adaptive") -> {
                // Qualcomm Snapdragon Sound signals Lossless mode inside aptX Adaptive
                // via codecSpecific4 flags or lossless bitrate/mode bits on 44.1kHz.
                if (isAptxLosslessActive(config, specific1, specific4)) {
                    "aptX Lossless"
                } else {
                    "aptX Adaptive"
                }
            }
            rawText.contains("aptx ll") || rawText.contains("aptx-ll") ||
                rawText.contains("low latency") || rawText.contains("aptx_ll") -> "aptX Low Latency"
            rawText.contains("aptx hd") || rawText.contains("aptx_hd") -> "aptX HD"
            rawText.contains("aptx") -> "aptX (Classic)"
            rawText.contains("ldac") -> "LDAC"
            rawText.contains("lhdc") -> "LHDC"
            rawText.contains("lc3") -> "LC3"
            rawText.contains("opus") -> "Opus"
            rawText.contains("aac") -> "AAC"
            rawText.contains("sbc") -> "SBC"
            else -> mapByCodecType(codecType, config, specific1, specific4)
        }
    }

    private fun mapByCodecType(
        codecType: Int,
        config: BluetoothCodecConfig,
        specific1: Long,
        specific4: Long
    ): String = when (codecType) {
        BluetoothCodecConfig.SOURCE_CODEC_TYPE_SBC -> "SBC"
        BluetoothCodecConfig.SOURCE_CODEC_TYPE_AAC -> "AAC"
        BluetoothCodecConfig.SOURCE_CODEC_TYPE_APTX -> "aptX (Classic)"
        BluetoothCodecConfig.SOURCE_CODEC_TYPE_APTX_HD -> "aptX HD"
        BluetoothCodecConfig.SOURCE_CODEC_TYPE_LDAC -> "LDAC"
        // Android 13+ / QTI vendor A2DP codec type IDs:
        // 5 = LC3, 6 = Opus, 7 = aptX Adaptive (QTI), 8 = aptX TWS+, 9 = aptX Low Latency / LHDC
        5 -> "LC3"
        6 -> "Opus"
        7 -> if (isAptxLosslessActive(config, specific1, specific4)) "aptX Lossless" else "aptX Adaptive"
        9 -> "aptX Low Latency"
        else -> "A2DP"
    }

    private fun isAptxLosslessActive(
        config: BluetoothCodecConfig,
        specific1: Long,
        specific4: Long
    ): Boolean {
        // Qualcomm aptX Adaptive R2.2+ activates Lossless mode at 44.1kHz with
        // specific4 non-zero lossless flag (commonly bit 0 or 0x1000/0x4000) or
        // specific1 high-quality/lossless mode bit.
        val is44k = config.sampleRate == BluetoothCodecConfig.SAMPLE_RATE_44100
        return (specific4 and 0x1L) != 0L ||
            (specific4 and 0x1000L) != 0L ||
            (is44k && specific4 > 0L) ||
            (is44k && (specific1 and 0x4000L) != 0L)
    }

    private fun hasBluetoothPermission(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        return appContext.checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) ==
            PackageManager.PERMISSION_GRANTED
    }

    companion object {
        private const val TAG = "BitPerfectBT"
    }
}
