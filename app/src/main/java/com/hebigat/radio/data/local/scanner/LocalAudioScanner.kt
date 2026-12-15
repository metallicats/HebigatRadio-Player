package com.hebigat.radio.data.local.scanner

import android.content.ContentUris
import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import com.hebigat.radio.data.local.db.TrackEntity
import java.io.File

class LocalAudioScanner(
    private val context: Context
) {
    fun scan(folderFilter: String? = null): List<TrackEntity> {
        val scannedAt = System.currentTimeMillis()
        val results = mutableListOf<TrackEntity>()

        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        }

        val projection = buildList {
            add(MediaStore.Audio.Media._ID)
            add(MediaStore.Audio.Media.TITLE)
            add(MediaStore.Audio.Media.ARTIST)
            add(MediaStore.Audio.Media.ALBUM)
            add(MediaStore.Audio.Media.ALBUM_ID)
            add(MediaStore.Audio.Media.DURATION)
            add(MediaStore.Audio.Media.MIME_TYPE)
            add(MediaStore.Audio.Media.DATA)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(MediaStore.Audio.Media.RELATIVE_PATH)
            }
        }.toTypedArray()

        val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0"
        val sortOrder = "${MediaStore.Audio.Media.TITLE} ASC"

        context.contentResolver.query(
            collection,
            projection,
            selection,
            null,
            sortOrder
        )?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
            val albumIdCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
            val durationCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.MIME_TYPE)
            val dataCol = cursor.getColumnIndex(MediaStore.Audio.Media.DATA)
            val relPathCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                cursor.getColumnIndex(MediaStore.Audio.Media.RELATIVE_PATH)
            } else {
                -1
            }

            while (cursor.moveToNext()) {
                val mediaId = cursor.getLong(idCol)
                val contentUri = ContentUris.withAppendedId(collection, mediaId)
                val filePath = if (dataCol >= 0) cursor.getString(dataCol).orEmpty() else ""
                val relativePath = if (relPathCol >= 0) cursor.getString(relPathCol).orEmpty() else ""
                val folderPath = resolveFolderPath(relativePath, filePath)

                if (!folderFilter.isNullOrBlank() && !folderPath.startsWith(folderFilter, ignoreCase = true)) {
                    continue
                }

                val albumId = cursor.getLong(albumIdCol)
                val artworkUri = if (albumId > 0L) {
                    ContentUris.withAppendedId(ALBUM_ART_URI, albumId).toString()
                } else {
                    null
                }

                val audioProps = extractAudioProperties(contentUri)

                results.add(
                    TrackEntity(
                        id = "local:$mediaId",
                        title = cursor.getString(titleCol).orEmpty().ifBlank { "Unknown Title" },
                        artist = cursor.getString(artistCol).orEmpty().ifBlank { "Unknown Artist" },
                        album = cursor.getString(albumCol).orEmpty().ifBlank { "Unknown Album" },
                        durationMs = cursor.getLong(durationCol).coerceAtLeast(0L),
                        artworkUri = artworkUri,
                        folderPath = folderPath,
                        mimeType = cursor.getString(mimeCol).orEmpty(),
                        sourceType = TrackEntity.SOURCE_LOCAL,
                        contentUri = contentUri.toString(),
                        filePath = filePath,
                        sampleRate = audioProps.sampleRate,
                        bitDepth = audioProps.bitDepth,
                        lastScannedEpochMs = scannedAt
                    )
                )
            }
        }

        return results
    }

    private fun resolveFolderPath(relativePath: String, filePath: String): String {
        val cleanedRel = relativePath.trim().trimEnd('/')
        if (cleanedRel.isNotEmpty()) return cleanedRel
        if (filePath.isNotBlank()) {
            return File(filePath).parent.orEmpty()
        }
        return "Music"
    }

    private fun extractAudioProperties(uri: Uri): AudioProperties {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(context, uri, null)
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    val sampleRate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                        format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    } else {
                        0
                    }
                    val bitDepth = if (
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.N &&
                        format.containsKey(MediaFormat.KEY_PCM_ENCODING)
                    ) {
                        pcmEncodingToBitDepth(format.getInteger(MediaFormat.KEY_PCM_ENCODING))
                    } else {
                        16
                    }
                    return AudioProperties(sampleRate = sampleRate, bitDepth = bitDepth)
                }
            }
            AudioProperties()
        } catch (_: Exception) {
            AudioProperties()
        } finally {
            extractor.release()
        }
    }

    private fun pcmEncodingToBitDepth(encoding: Int): Int {
        return when (encoding) {
            android.media.AudioFormat.ENCODING_PCM_8BIT -> 8
            android.media.AudioFormat.ENCODING_PCM_16BIT -> 16
            android.media.AudioFormat.ENCODING_PCM_FLOAT -> 32
            else -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                when (encoding) {
                    android.media.AudioFormat.ENCODING_PCM_24BIT_PACKED -> 24
                    android.media.AudioFormat.ENCODING_PCM_32BIT -> 32
                    else -> 16
                }
            } else {
                16
            }
        }
    }

    private data class AudioProperties(
        val sampleRate: Int = 0,
        val bitDepth: Int = 0
    )

    companion object {
        private val ALBUM_ART_URI: Uri = Uri.parse("content://media/external/audio/albumart")
    }
}
