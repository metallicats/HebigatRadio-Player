package com.didaskitchen.hebigatradio.bitperfect

import android.app.Activity
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.view.WindowManager
import expo.modules.kotlin.Promise
import expo.modules.kotlin.modules.Module
import expo.modules.kotlin.modules.ModuleDefinition

class BitPerfectAudioModule : Module() {
    private var engine: BitPerfectAudioEngine? = null
    private var pendingDeletePromise: Promise? = null

    private fun getEngine(): BitPerfectAudioEngine {
        val existing = engine
        if (existing != null) return existing
        val ctx = appContext.reactContext?.applicationContext
            ?: throw IllegalStateException("Android context unavailable")
        val created = BitPerfectAudioEngine(
            context = ctx,
            onStatusChanged = { status ->
                sendEvent("onPlaybackState", statusToMap(status))
            },
            onTrackEnded = {
                sendEvent("onTrackEnded", emptyMap<String, Any>())
            }
        )
        engine = created
        return created
    }

    override fun definition() = ModuleDefinition {
        Name("BitPerfectAudio")

        Events("onPlaybackState", "onTrackEnded")

        AsyncFunction("scanLocalLibrary") {
            val ctx = appContext.reactContext?.applicationContext
                ?: throw IllegalStateException("Android context unavailable")
            LocalLibraryScanner.scanAudioTracks(ctx)
        }

        Function("getAudioRouteInfo") {
            val info = getEngine().getAudioRouteInfo()
            mapOf(
                "outputDeviceName" to info.outputDeviceName,
                "isUsbDac" to info.isUsbDac,
                "isBluetooth" to info.isBluetooth,
                "bluetoothCodec" to info.bluetoothCodec,
                "supportsBitPerfectApi" to info.supportsBitPerfectApi,
                "supportedSampleRates" to info.supportedSampleRates
            )
        }

        Function("getStatus") {
            statusToMap(getEngine().getStatus())
        }

        AsyncFunction("play") { uri: String, headers: Map<String, String>? ->
            getEngine().play(uri, headers ?: emptyMap())
        }

        Function("pause") {
            getEngine().pause()
        }

        Function("resume") {
            getEngine().resume()
        }

        Function("seekTo") { positionMs: Double ->
            getEngine().seekTo(positionMs.toLong())
        }

        Function("stop") {
            getEngine().stop()
            SmbProxyServer.stopProxy()
        }

        AsyncFunction("smbList") { host: String, port: Int, share: String, path: String, username: String, password: String, domain: String ->
            val params = SmbConfigParams(
                host = host.trim(),
                port = if (port > 0) port else 445,
                share = share.trim().trim('\\', '/'),
                username = username,
                password = password,
                domain = domain
            )
            SmbProxyServer.listDirectory(params, path)
        }

        AsyncFunction("smbStartStreamProxy") { host: String, port: Int, share: String, filePath: String, username: String, password: String, domain: String ->
            val params = SmbConfigParams(
                host = host.trim(),
                port = if (port > 0) port else 445,
                share = share.trim().trim('\\', '/'),
                username = username,
                password = password,
                domain = domain
            )
            SmbProxyServer.startStreamProxy(params, filePath)
        }

        AsyncFunction("downloadHttpToMusic") { url: String, fileName: String, mimeType: String, headers: Map<String, String>?, conflictMode: String? ->
            val ctx = appContext.reactContext?.applicationContext
                ?: throw IllegalStateException("Android context unavailable")
            RemoteFileDownloader.downloadHttpToMusic(
                ctx,
                url,
                fileName,
                mimeType,
                headers ?: emptyMap(),
                conflictMode ?: "copy"
            )
        }

        AsyncFunction("downloadSmbToMusic") { options: Map<String, Any?> ->
            val ctx = appContext.reactContext?.applicationContext
                ?: throw IllegalStateException("Android context unavailable")
            val host = (options["host"] as? String).orEmpty().trim()
            val port = (options["port"] as? Number)?.toInt()?.takeIf { it > 0 } ?: 445
            val share = (options["share"] as? String).orEmpty().trim().trim('\\', '/')
            val filePath = (options["filePath"] as? String).orEmpty()
            val fileName = (options["fileName"] as? String).orEmpty()
            val username = (options["username"] as? String).orEmpty()
            val password = (options["password"] as? String).orEmpty()
            val domain = (options["domain"] as? String).orEmpty()
            val conflictMode = (options["conflictMode"] as? String) ?: "copy"
            val params = SmbConfigParams(
                host = host,
                port = port,
                share = share,
                username = username,
                password = password,
                domain = domain
            )
            RemoteFileDownloader.downloadSmbToMusic(ctx, params, filePath, fileName, conflictMode)
        }

        AsyncFunction("checkLocalFileExists") { fileName: String ->
            val ctx = appContext.reactContext?.applicationContext
                ?: throw IllegalStateException("Android context unavailable")
            RemoteFileDownloader.checkLocalFileExists(ctx, fileName)
        }

        AsyncFunction("deleteLocalFile") { uriString: String, promise: Promise ->
            val ctx = appContext.reactContext?.applicationContext
            if (ctx == null) {
                promise.resolve(mapOf("deleted" to false, "error" to "Android context unavailable"))
                return@AsyncFunction
            }
            // 1. Try direct deletion first (succeeds immediately for files created by this app)
            val direct = RemoteFileDownloader.deleteLocalFile(ctx, uriString)
            if (direct["deleted"] == true) {
                promise.resolve(direct)
                return@AsyncFunction
            }
            // 2. On Android 11+ (API 30+), launch the system MediaStore.createDeleteRequest dialog
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && uriString.startsWith("content://")) {
                val activity = appContext.currentActivity
                if (activity != null) {
                    try {
                        val pendingIntent = MediaStore.createDeleteRequest(
                            ctx.contentResolver,
                            listOf(Uri.parse(uriString))
                        )
                        pendingDeletePromise?.resolve(
                            mapOf("deleted" to false, "error" to "Previous delete request superseded")
                        )
                        pendingDeletePromise = promise
                        activity.startIntentSenderForResult(
                            pendingIntent.intentSender,
                            DELETE_REQUEST_CODE,
                            null,
                            0,
                            0,
                            0
                        )
                        return@AsyncFunction
                    } catch (e: Exception) {
                        pendingDeletePromise = null
                        promise.resolve(
                            mapOf("deleted" to false, "error" to (e.message ?: "Delete request failed"))
                        )
                        return@AsyncFunction
                    }
                }
            }
            promise.resolve(direct)
        }

        OnActivityResult { _, payload ->
            if (payload.requestCode == DELETE_REQUEST_CODE) {
                val p = pendingDeletePromise
                pendingDeletePromise = null
                if (payload.resultCode == Activity.RESULT_OK) {
                    p?.resolve(mapOf("deleted" to true, "error" to null))
                } else {
                    p?.resolve(mapOf("deleted" to false, "error" to "Delete cancelled by user"))
                }
            }
        }

        AsyncFunction("getFileMetadata") { uri: String, headers: Map<String, String>? ->
            val ctx = appContext.reactContext?.applicationContext
                ?: throw IllegalStateException("Android context unavailable")
            RemoteFileDownloader.getFileMetadata(ctx, uri, headers ?: emptyMap())
        }

        AsyncFunction("savePersistentSettings") { json: String ->
            val ctx = appContext.reactContext?.applicationContext
                ?: throw IllegalStateException("Android context unavailable")
            SettingsBackupStore.saveSettingsJson(ctx, json)
        }

        AsyncFunction("loadPersistentSettings") {
            val ctx = appContext.reactContext?.applicationContext
                ?: throw IllegalStateException("Android context unavailable")
            SettingsBackupStore.loadSettingsJson(ctx)
        }

        AsyncFunction("scanMusicAssistantServers") {
            val ctx = appContext.reactContext?.applicationContext
                ?: throw IllegalStateException("Android context unavailable")
            MusicAssistantScanner.scanServers(ctx)
        }

        Function("setKeepScreenOn") { enabled: Boolean ->
            val activity = appContext.currentActivity ?: return@Function
            val pm = activity.packageManager
            val isTv = pm.hasSystemFeature(PackageManager.FEATURE_LEANBACK) ||
                pm.hasSystemFeature("amazon.hardware.fire_tv") ||
                (activity.resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK) ==
                    Configuration.UI_MODE_TYPE_TELEVISION
            val shouldKeepOn = enabled || isTv
            activity.runOnUiThread {
                val win = activity.window ?: return@runOnUiThread
                if (shouldKeepOn) {
                    win.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    win.decorView.keepScreenOn = true
                } else {
                    win.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    win.decorView.keepScreenOn = false
                }
            }
        }

        OnDestroy {
            runCatching { engine?.stop() }
            SmbProxyServer.stopProxy()
        }
    }

    companion object {
        private const val DELETE_REQUEST_CODE = 0x5B41
    }

    private fun statusToMap(s: PlaybackStatus): Map<String, Any?> = mapOf(
        "state" to s.state,
        "uri" to s.uri,
        "artworkUri" to s.artworkUri,
        "year" to s.year,
        "positionMs" to s.positionMs.toDouble(),
        "durationMs" to s.durationMs.toDouble(),
        "sourceSampleRate" to s.sourceSampleRate,
        "outputSampleRate" to s.outputSampleRate,
        "bitDepth" to s.bitDepth,
        "channels" to s.channels,
        "mimeType" to s.mimeType,
        "outputDeviceName" to s.outputDeviceName,
        "isUsbDac" to s.isUsbDac,
        "isBluetooth" to s.isBluetooth,
        "bluetoothCodec" to s.bluetoothCodec,
        "isBitPerfect" to s.isBitPerfect,
        "evidenceLevel" to s.evidenceLevel,
        "error" to s.error
    )
}
