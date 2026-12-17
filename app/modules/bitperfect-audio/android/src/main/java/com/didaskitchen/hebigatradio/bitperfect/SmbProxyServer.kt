package com.didaskitchen.hebigatradio.bitperfect

import android.util.Log
import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.msfscc.FileAttributes
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.share.DiskShare
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.EnumSet
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

internal data class SmbConfigParams(
    val host: String,
    val port: Int,
    val share: String,
    val username: String,
    val password: String,
    val domain: String
)

/**
 * SMB2/SMB3 browser and local HTTP Range proxy so [BitPerfectAudioEngine] can
 * decode and seek FLAC/WAV/ALAC/MP3 files directly from a NAS or Windows share.
 */
internal object SmbProxyServer {
    private const val TAG = "BitPerfectSMB"

    private val AUDIO_EXTENSIONS = setOf(
        "flac", "wav", "mp3", "m4a", "alac", "aac", "ogg", "opus", "aiff", "aif", "wv"
    )

    private val smbClient: SMBClient by lazy {
        val cfg = SmbConfig.builder()
            .withTimeout(15, TimeUnit.SECONDS)
            .withSoTimeout(20, TimeUnit.SECONDS)
            .build()
        SMBClient(cfg)
    }

    @Volatile private var proxySocket: ServerSocket? = null
    @Volatile private var activeParams: SmbConfigParams? = null
    @Volatile private var activeFilePath: String = ""

    fun listDirectory(params: SmbConfigParams, path: String): List<Map<String, Any?>> {
        val cleanPath = path.replace('/', '\\').trim('\\')
        val auth = buildAuth(params)
        val entries = mutableListOf<Map<String, Any?>>()

        smbClient.connect(params.host, params.port).use { connection ->
            val session = connection.authenticate(auth)
            session.use { s ->
                val share = s.connectShare(params.share) as? DiskShare
                    ?: throw IllegalStateException("Share '${params.share}' is not a disk share")
                share.use { diskShare ->
                    val items = diskShare.list(cleanPath)
                    for (item in items) {
                        val name = item.fileName ?: continue
                        if (name == "." || name == "..") continue
                        val isDir = (item.fileAttributes and FileAttributes.FILE_ATTRIBUTE_DIRECTORY.value) != 0L
                        val ext = name.substringAfterLast('.', "").lowercase()
                        if (!isDir && ext !in AUDIO_EXTENSIONS) continue

                        val fullPath = if (cleanPath.isEmpty()) name else "$cleanPath\\$name"
                        entries.add(
                            mapOf(
                                "name" to name,
                                "path" to fullPath,
                                "isDirectory" to isDir,
                                "size" to item.endOfFile,
                                "mimeType" to if (isDir) "" else mimeForExt(ext)
                            )
                        )
                    }
                }
            }
        }

        return entries.sortedWith(
            compareByDescending<Map<String, Any?>> { it["isDirectory"] == true }
                .thenBy { (it["name"] as? String)?.lowercase().orEmpty() }
        )
    }

    @Synchronized
    fun startStreamProxy(params: SmbConfigParams, filePath: String): String {
        activeParams = params
        activeFilePath = filePath.replace('/', '\\').trim('\\')

        var ss = proxySocket
        if (ss == null || ss.isClosed) {
            ss = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
            proxySocket = ss
            val serverRef = ss
            thread(isDaemon = true, name = "hebigat-smb-proxy") {
                while (!serverRef.isClosed) {
                    val client = try {
                        serverRef.accept()
                    } catch (_: Exception) {
                        break
                    }
                    thread(isDaemon = true, name = "hebigat-smb-client") {
                        try {
                            handleClient(client)
                        } catch (e: Exception) {
                            Log.d(TAG, "SMB proxy client closed: ${e.message}")
                        } finally {
                            runCatching { client.close() }
                        }
                    }
                }
            }
        }
        val ext = activeFilePath.substringAfterLast('.', "flac").lowercase()
        return "http://127.0.0.1:${ss.localPort}/smb-stream.$ext"
    }

    @Synchronized
    fun stopProxy() {
        runCatching { proxySocket?.close() }
        proxySocket = null
        activeParams = null
        activeFilePath = ""
    }

    private fun handleClient(sock: Socket) {
        sock.tcpNoDelay = true
        sock.soTimeout = 15_000
        val input = BufferedInputStream(sock.getInputStream())
        val reqLine = readLine(input) ?: return
        var rangeHeader: String? = null
        while (true) {
            val line = readLine(input) ?: break
            if (line.isEmpty()) break
            if (line.startsWith("Range:", ignoreCase = true)) {
                rangeHeader = line.substringAfter(':').trim()
            }
        }
        sock.soTimeout = 0

        val method = reqLine.substringBefore(' ').uppercase()
        val out = BufferedOutputStream(sock.getOutputStream(), 32 * 1024)
        val params = activeParams
        val path = activeFilePath
        if (params == null || path.isEmpty()) {
            out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
            out.flush()
            return
        }

        val ext = path.substringAfterLast('.', "flac").lowercase()
        val mime = mimeForExt(ext)
        val auth = buildAuth(params)

        smbClient.connect(params.host, params.port).use { connection ->
            connection.authenticate(auth).use { session ->
                val diskShare = session.connectShare(params.share) as DiskShare
                diskShare.use { share ->
                    share.openFile(
                        path,
                        EnumSet.of(AccessMask.GENERIC_READ),
                        null,
                        SMB2ShareAccess.ALL,
                        SMB2CreateDisposition.FILE_OPEN,
                        null
                    ).use { file ->
                        val fileSize = file.fileInformation.standardInformation.endOfFile
                        var start = 0L
                        var end = (fileSize - 1L).coerceAtLeast(0L)
                        var isPartial = false

                        if (rangeHeader != null && rangeHeader.startsWith("bytes=")) {
                            val spec = rangeHeader.removePrefix("bytes=").substringBefore(',')
                            val parts = spec.split('-')
                            if (parts.size == 2) {
                                val reqStart = parts[0].toLongOrNull()
                                val reqEnd = parts[1].toLongOrNull()
                                if (reqStart != null) {
                                    start = reqStart.coerceIn(0L, end)
                                    end = reqEnd?.coerceIn(start, end) ?: end
                                    isPartial = true
                                }
                            }
                        }

                        val contentLength = (end - start + 1L).coerceAtLeast(0L)
                        val headers = buildString {
                            append(if (isPartial) "HTTP/1.1 206 Partial Content\r\n" else "HTTP/1.1 200 OK\r\n")
                            append("Content-Type: $mime\r\n")
                            append("Accept-Ranges: bytes\r\n")
                            append("Content-Length: $contentLength\r\n")
                            if (isPartial) {
                                append("Content-Range: bytes $start-$end/$fileSize\r\n")
                            }
                            append("Connection: close\r\n\r\n")
                        }
                        out.write(headers.toByteArray(Charsets.US_ASCII))
                        out.flush()

                        if (method == "HEAD") return

                        val buf = ByteArray(64 * 1024)
                        var offset = start
                        var remaining = contentLength
                        while (remaining > 0L) {
                            val toRead = minOf(buf.size.toLong(), remaining).toInt()
                            val n = file.read(buf, offset, 0, toRead)
                            if (n <= 0) break
                            out.write(buf, 0, n)
                            offset += n
                            remaining -= n
                        }
                        out.flush()
                    }
                }
            }
        }
    }

    private fun buildAuth(params: SmbConfigParams): AuthenticationContext =
        if (params.username.isBlank()) {
            AuthenticationContext.anonymous()
        } else {
            AuthenticationContext(
                params.username,
                params.password.toCharArray(),
                params.domain.ifBlank { null }
            )
        }

    private fun readLine(input: InputStream): String? {
        val sb = StringBuilder()
        while (true) {
            val b = input.read()
            if (b < 0) return if (sb.isEmpty()) null else sb.toString()
            if (b == '\n'.code) return sb.toString().trimEnd('\r')
            if (sb.length < 8192) sb.append(b.toChar())
        }
    }

    private fun mimeForExt(ext: String): String = when (ext) {
        "flac" -> "audio/flac"
        "wav" -> "audio/wav"
        "mp3" -> "audio/mpeg"
        "m4a", "alac", "aac" -> "audio/mp4"
        "ogg" -> "audio/ogg"
        "opus" -> "audio/opus"
        "aiff", "aif" -> "audio/aiff"
        else -> "application/octet-stream"
    }
}
