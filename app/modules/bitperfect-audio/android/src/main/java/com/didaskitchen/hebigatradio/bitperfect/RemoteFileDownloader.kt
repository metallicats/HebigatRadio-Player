package com.didaskitchen.hebigatradio.bitperfect

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.share.DiskShare
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.EnumSet
import java.util.concurrent.TimeUnit

/**
 * Downloads remote audio tracks (Navidrome, WebDAV, SMB) directly into the device's
 * shared `Music/HebigatRadio/` directory via MediaStore so they immediately appear
 * in the Local library tab with zero extra storage permissions on Android 10+.
 */
internal object RemoteFileDownloader {
    private const val SUBFOLDER = "HebigatRadio"

    fun downloadHttpToMusic(
        context: Context,
        urlString: String,
        rawFileName: String,
        mimeType: String,
        headers: Map<String, String> = emptyMap()
    ): Map<String, Any?> {
        val safeName = sanitizeFileName(rawFileName)
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 60_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "HebigatRadio-Downloader/1.0")
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("Download failed with HTTP $code")
            }
            val resolvedMime = mimeType.ifBlank { conn.contentType?.substringBefore(';') ?: guessMime(safeName) }
            return conn.inputStream.use { input ->
                saveStreamToMusic(context, safeName, resolvedMime, input)
            }
        } finally {
            conn.disconnect()
        }
    }

    fun downloadSmbToMusic(
        context: Context,
        params: SmbConfigParams,
        filePath: String,
        rawFileName: String
    ): Map<String, Any?> {
        val safeName = sanitizeFileName(rawFileName)
        val cleanPath = filePath.replace('/', '\\').trim('\\')
        val mime = guessMime(safeName)

        val cfg = SmbConfig.builder()
            .withTimeout(15, TimeUnit.SECONDS)
            .withSoTimeout(60, TimeUnit.SECONDS)
            .build()
        val auth = if (params.username.isBlank()) {
            AuthenticationContext.anonymous()
        } else {
            AuthenticationContext(params.username, params.password.toCharArray(), params.domain.ifBlank { null })
        }

        SMBClient(cfg).use { client ->
            client.connect(params.host, params.port).use { connection ->
                connection.authenticate(auth).use { session ->
                    val diskShare = session.connectShare(params.share) as? DiskShare
                        ?: throw IllegalStateException("Share '${params.share}' is not a disk share")
                    diskShare.use { share ->
                        share.openFile(
                            cleanPath,
                            EnumSet.of(AccessMask.GENERIC_READ),
                            null,
                            SMB2ShareAccess.ALL,
                            SMB2CreateDisposition.FILE_OPEN,
                            null
                        ).use { smbFile ->
                            return smbFile.inputStream.use { input ->
                                saveStreamToMusic(context, safeName, mime, input)
                            }
                        }
                    }
                }
            }
        }
    }

    private fun saveStreamToMusic(
        context: Context,
        fileName: String,
        mimeType: String,
        input: InputStream
    ): Map<String, Any?> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Audio.Media.MIME_TYPE, mimeType)
                put(MediaStore.Audio.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MUSIC}/$SUBFOLDER")
                put(MediaStore.Audio.Media.IS_MUSIC, 1)
                put(MediaStore.Audio.Media.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Could not create MediaStore entry for $fileName")
            var bytesWritten = 0L
            try {
                resolver.openOutputStream(uri)?.use { out ->
                    bytesWritten = copyStream(input, out)
                } ?: throw IllegalStateException("Could not open output stream for $fileName")

                val done = ContentValues().apply {
                    put(MediaStore.Audio.Media.IS_PENDING, 0)
                }
                resolver.update(uri, done, null, null)
                return mapOf(
                    "uri" to uri.toString(),
                    "fileName" to fileName,
                    "bytes" to bytesWritten.toDouble(),
                    "folder" to "Music/$SUBFOLDER"
                )
            } catch (e: Exception) {
                runCatching { resolver.delete(uri, null, null) }
                throw e
            }
        } else {
            @Suppress("DEPRECATION")
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC),
                SUBFOLDER
            )
            if (!dir.exists()) dir.mkdirs()
            val outFile = File(dir, fileName)
            var bytesWritten = 0L
            FileOutputStream(outFile).use { out ->
                bytesWritten = copyStream(input, out)
            }
            MediaScannerConnection.scanFile(context, arrayOf(outFile.absolutePath), arrayOf(mimeType), null)
            return mapOf(
                "uri" to outFile.toURI().toString(),
                "fileName" to fileName,
                "bytes" to bytesWritten.toDouble(),
                "folder" to "Music/$SUBFOLDER"
            )
        }
    }

    private fun copyStream(input: InputStream, output: OutputStream): Long {
        val buf = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            output.write(buf, 0, n)
            total += n
        }
        output.flush()
        return total
    }

    private fun sanitizeFileName(raw: String): String {
        val cleaned = raw.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim()
        return cleaned.ifBlank { "hebigat-track-${System.currentTimeMillis()}.flac" }
    }

    private fun guessMime(fileName: String): String = when (fileName.substringAfterLast('.', "").lowercase()) {
        "flac" -> "audio/flac"
        "wav" -> "audio/wav"
        "mp3" -> "audio/mpeg"
        "m4a", "alac", "aac" -> "audio/mp4"
        "ogg" -> "audio/ogg"
        "opus" -> "audio/opus"
        "aiff", "aif" -> "audio/aiff"
        else -> "audio/flac"
    }
}
