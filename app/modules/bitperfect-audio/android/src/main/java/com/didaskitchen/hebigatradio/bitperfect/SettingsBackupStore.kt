package com.didaskitchen.hebigatradio.bitperfect

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import java.io.File

/**
 * Mirrors app settings JSON (Navidrome/SMB/WebDAV servers, local playlists, likes,
 * UI preferences) to shared storage (`Documents/HebigatRadio/hebigat-settings.json`)
 * so settings survive uninstall & reinstall on Android.
 */
internal object SettingsBackupStore {
    private const val TAG = "BitPerfectBackup"
    private const val SUBFOLDER = "HebigatRadio"
    private const val FILE_NAME = "hebigat-settings.json"

    fun saveSettingsJson(context: Context, json: String): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = context.contentResolver
                val collection = MediaStore.Files.getContentUri("external")
                val relPath = "${Environment.DIRECTORY_DOCUMENTS}/$SUBFOLDER/"
                val selection = "${MediaStore.MediaColumns.DISPLAY_NAME} = ? AND ${MediaStore.MediaColumns.RELATIVE_PATH} = ?"
                val args = arrayOf(FILE_NAME, relPath)

                var existingId: Long? = null
                resolver.query(collection, arrayOf(MediaStore.MediaColumns._ID), selection, args, null)?.use { c ->
                    if (c.moveToFirst()) existingId = c.getLong(0)
                }

                val targetUri = if (existingId != null) {
                    ContentUris.withAppendedId(collection, existingId!!)
                } else {
                    val values = ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, FILE_NAME)
                        put(MediaStore.MediaColumns.MIME_TYPE, "application/json")
                        put(MediaStore.MediaColumns.RELATIVE_PATH, relPath)
                    }
                    resolver.insert(collection, values)
                }

                if (targetUri != null) {
                    resolver.openOutputStream(targetUri, "wt")?.use { out ->
                        out.write(json.toByteArray(Charsets.UTF_8))
                        out.flush()
                    }
                    return true
                }
            }
            // Fallback direct file in Documents/HebigatRadio/
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS),
                SUBFOLDER
            )
            if (!dir.exists()) dir.mkdirs()
            File(dir, FILE_NAME).writeText(json, Charsets.UTF_8)
            true
        } catch (e: Exception) {
            Log.w(TAG, "Could not mirror settings backup: ${e.message}")
            false
        }
    }

    fun loadSettingsJson(context: Context): String? {
        // 1. Try MediaStore Documents/HebigatRadio/hebigat-settings.json
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val resolver = context.contentResolver
                val collection = MediaStore.Files.getContentUri("external")
                val relPath = "${Environment.DIRECTORY_DOCUMENTS}/$SUBFOLDER/"
                val selection = "${MediaStore.MediaColumns.DISPLAY_NAME} = ? AND ${MediaStore.MediaColumns.RELATIVE_PATH} = ?"
                val args = arrayOf(FILE_NAME, relPath)
                resolver.query(collection, arrayOf(MediaStore.MediaColumns._ID), selection, args, null)?.use { c ->
                    if (c.moveToFirst()) {
                        val uri = ContentUris.withAppendedId(collection, c.getLong(0))
                        resolver.openInputStream(uri)?.use { input ->
                            return input.readBytes().toString(Charsets.UTF_8)
                        }
                    }
                }
            } catch (e: Exception) {
                Log.d(TAG, "MediaStore backup read skipped: ${e.message}")
            }
        }
        // 2. Fallback direct file read (works when file exists on shared storage)
        return try {
            val file = File(
                File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS),
                    SUBFOLDER
                ),
                FILE_NAME
            )
            if (file.exists() && file.canRead()) file.readText(Charsets.UTF_8) else null
        } catch (_: Exception) {
            null
        }
    }
}
