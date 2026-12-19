package com.didaskitchen.hebigatradio.bitperfect

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.media.AudioFormat
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaScannerConnection
import android.net.Uri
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
 * Downloads remote audio tracks (Navidrome, WebDAV, SMB) into `Music/HebigatRadio/`
 * with conflict detection (`overwrite` vs `copy`), deletes local audio files, and
 * reads mapped audio tags/technical specs (bitrate, bit depth, sample rate, codec).
 */
internal object RemoteFileDownloader {
    private const val SUBFOLDER = "HebigatRadio"

    fun checkLocalFileExists(context: Context, rawFileName: String): Map<String, Any?> {
        val safeName = sanitizeFileName(rawFileName)
        val existingUri = findExistingMediaUri(context, safeName)
        return mapOf(
            "exists" to (existingUri != null),
            "fileName" to safeName,
            "uri" to existingUri?.toString()
        )
    }

    fun deleteLocalFile(context: Context, uriString: String): Map<String, Any?> {
        return try {
            if (uriString.startsWith("content://")) {
                val deleted = context.contentResolver.delete(Uri.parse(uriString), null, null)
                if (deleted > 0) {
                    mapOf("deleted" to true, "error" to null)
                } else {
                    mapOf("deleted" to false, "error" to "File could not be deleted (may belong to another app on Android 11+).")
                }
            } else {
                val path = if (uriString.startsWith("file://")) Uri.parse(uriString).path ?: uriString else uriString
                val f = File(path)
                val ok = f.exists() && f.delete()
                mapOf("deleted" to ok, "error" to if (ok) null else "Could not delete file at $path")
            }
        } catch (e: Exception) {
            mapOf("deleted" to false, "error" to (e.message ?: "Delete permission denied by Android"))
        }
    }

    fun getFileMetadata(context: Context, uriString: String, headers: Map<String, String> = emptyMap()): Map<String, Any?> {
        val result = mutableMapOf<String, Any?>(
            "uri" to uriString
        )
        val mmr = MediaMetadataRetriever()
        try {
            when {
                uriString.startsWith("content://") -> mmr.setDataSource(context, Uri.parse(uriString))
                uriString.startsWith("http://") || uriString.startsWith("https://") -> mmr.setDataSource(uriString, headers)
                uriString.startsWith("file://") -> mmr.setDataSource(Uri.parse(uriString).path ?: uriString)
                else -> mmr.setDataSource(uriString)
            }
            result["title"] = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
            result["artist"] = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
            result["album"] = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
            result["albumArtist"] = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)
            result["genre"] = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE)
            result["year"] = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_YEAR)
            result["trackNumber"] = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER)
            result["composer"] = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_COMPOSER)
            result["mimeType"] = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE)
            val bitrateBps = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull()
            if (bitrateBps != null && bitrateBps > 0) {
                result["bitrateKbps"] = (bitrateBps / 1000L).toInt()
            }
            val durMs = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
            if (durMs != null && durMs > 0) {
                result["durationMs"] = durMs.toDouble()
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val sr = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_SAMPLERATE)?.toIntOrNull()
                if (sr != null && sr > 0) result["sampleRate"] = sr
                val bd = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITS_PER_SAMPLE)?.toIntOrNull()
                if (bd != null && bd > 0) result["bitDepth"] = bd
            }
        } catch (_: Exception) {
            // Best-effort metadata extraction
        } finally {
            runCatching { mmr.release() }
        }

        val extractor = MediaExtractor()
        try {
            when {
                uriString.startsWith("content://") -> extractor.setDataSource(context, Uri.parse(uriString), headers.ifEmpty { null })
                uriString.startsWith("http://") || uriString.startsWith("https://") -> extractor.setDataSource(uriString, headers)
                uriString.startsWith("file://") -> extractor.setDataSource(Uri.parse(uriString).path ?: uriString)
                else -> extractor.setDataSource(uriString)
            }
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    result["codec"] = mime
                    if (fmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                        result["sampleRate"] = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    }
                    if (fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                        result["channels"] = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && fmt.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                        val enc = fmt.getInteger(MediaFormat.KEY_PCM_ENCODING)
                        val bits = when (enc) {
                            AudioFormat.ENCODING_PCM_8BIT -> 8
                            AudioFormat.ENCODING_PCM_16BIT -> 16
                            AudioFormat.ENCODING_PCM_24BIT_PACKED -> 24
                            AudioFormat.ENCODING_PCM_32BIT, AudioFormat.ENCODING_PCM_FLOAT -> 32
                            else -> 16
                        }
                        if (result["bitDepth"] == null) result["bitDepth"] = bits
                    }
                    if (fmt.containsKey(MediaFormat.KEY_BIT_RATE) && result["bitrateKbps"] == null) {
                        val br = fmt.getInteger(MediaFormat.KEY_BIT_RATE)
                        if (br > 0) result["bitrateKbps"] = br / 1000
                    }
                    break
                }
            }
        } catch (_: Exception) {
            // Ignore extractor probe failures
        } finally {
            runCatching { extractor.release() }
        }

        // Parse ReplayGain tags (FLAC/OGG Vorbis comments, ID3v2 TXXX, MP4 freeform)
        if (uriString.startsWith("content://") || uriString.startsWith("file://") || uriString.startsWith("/")) {
            val rg = readReplayGainTags(context, uriString)
            result.putAll(rg)
        }
        return result
    }

    private fun readReplayGainTags(context: Context, uriString: String): Map<String, String> {
        val out = mutableMapOf<String, String>()
        try {
            val bytes = if (uriString.startsWith("content://")) {
                context.contentResolver.openInputStream(Uri.parse(uriString))?.use { it.readUpTo(131_072) }
            } else {
                val path = if (uriString.startsWith("file://")) Uri.parse(uriString).path ?: uriString else uriString
                File(path).inputStream().use { it.readUpTo(131_072) }
            } ?: return out

            // Decode as ISO-8859-1 so byte offsets stay 1:1 and ASCII tag keys/values are preserved.
            val text = String(bytes, Charsets.ISO_8859_1)
            val tagPatterns = listOf(
                "replayGainTrackGain" to Regex("(?i)REPLAYGAIN_TRACK_GAIN[=\\x00\\x01\\x03 ]+([+-]?\\d+(?:\\.\\d+)?(?:\\s*dB)?)"),
                "replayGainAlbumGain" to Regex("(?i)REPLAYGAIN_ALBUM_GAIN[=\\x00\\x01\\x03 ]+([+-]?\\d+(?:\\.\\d+)?(?:\\s*dB)?)"),
                "replayGainTrackPeak" to Regex("(?i)REPLAYGAIN_TRACK_PEAK[=\\x00\\x01\\x03 ]+(\\d+(?:\\.\\d+)?)"),
                "replayGainAlbumPeak" to Regex("(?i)REPLAYGAIN_ALBUM_PEAK[=\\x00\\x01\\x03 ]+(\\d+(?:\\.\\d+)?)")
            )
            for ((key, regex) in tagPatterns) {
                val match = regex.find(text)
                val value = match?.groupValues?.getOrNull(1)?.trim()
                if (!value.isNullOrEmpty()) {
                    out[key] = value
                }
            }
        } catch (_: Exception) {
            // Best-effort tag scan
        }
        return out
    }

    private fun InputStream.readUpTo(maxBytes: Int): ByteArray {
        val buf = ByteArray(maxBytes)
        var total = 0
        while (total < maxBytes) {
            val n = read(buf, total, maxBytes - total)
            if (n <= 0) break
            total += n
        }
        return if (total == maxBytes) buf else buf.copyOf(total)
    }

    fun downloadHttpToMusic(
        context: Context,
        urlString: String,
        rawFileName: String,
        mimeType: String,
        headers: Map<String, String> = emptyMap(),
        conflictMode: String = "copy"
    ): Map<String, Any?> {
        val safeName = resolveConflictFileName(context, sanitizeFileName(rawFileName), conflictMode)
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
        rawFileName: String,
        conflictMode: String = "copy"
    ): Map<String, Any?> {
        val safeName = resolveConflictFileName(context, sanitizeFileName(rawFileName), conflictMode)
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

    private fun resolveConflictFileName(context: Context, safeName: String, conflictMode: String): String {
        val existingUri = findExistingMediaUri(context, safeName) ?: return safeName
        if (conflictMode == "overwrite") {
            runCatching {
                if (existingUri.scheme == "content") {
                    context.contentResolver.delete(existingUri, null, null)
                } else {
                    File(existingUri.path ?: "").delete()
                }
            }
            return safeName
        }
        // "copy": pick unique numbered filename: "Track (1).flac", "Track (2).flac"...
        val dot = safeName.lastIndexOf('.')
        val stem = if (dot > 0) safeName.substring(0, dot) else safeName
        val ext = if (dot > 0) safeName.substring(dot) else ""
        var counter = 1
        while (counter < 999) {
            val candidate = "$stem ($counter)$ext"
            if (findExistingMediaUri(context, candidate) == null) return candidate
            counter++
        }
        return "${stem}_${System.currentTimeMillis()}$ext"
    }

    private fun findExistingMediaUri(context: Context, fileName: String): Uri? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
            val relPath = "${Environment.DIRECTORY_MUSIC}/$SUBFOLDER/"
            val selection = "${MediaStore.Audio.Media.DISPLAY_NAME} = ? AND ${MediaStore.Audio.Media.RELATIVE_PATH} = ?"
            val args = arrayOf(fileName, relPath)
            resolver.query(collection, arrayOf(MediaStore.Audio.Media._ID), selection, args, null)?.use { c ->
                if (c.moveToFirst()) {
                    return ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, c.getLong(0))
                }
            }
            return null
        } else {
            @Suppress("DEPRECATION")
            val f = File(File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), SUBFOLDER), fileName)
            return if (f.exists()) Uri.fromFile(f) else null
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
