package com.music.bitchord.data.dlna

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URI
import java.util.concurrent.TimeUnit

data class UpnpDevice(
    val id: String,
    val friendlyName: String,
    val modelName: String? = null,
    val location: String,
    val avTransportControlUrl: String,
    val renderingControlUrl: String = ""
)

data class DlnaMeta(
    val title: String = "Hebigat Radio",
    val artist: String = "Live Broadcast",
    val album: String = "Hebigat Radio"
)

/**
 * Native Kotlin UPnP/DLNA SOAP client for casting lossless FLAC streams to AVRs
 * (Denon/HEOS, Yamaha, Onkyo, Marantz, WiiM, etc.).
 */
class UpnpClient(
    private val httpClient: OkHttpClient = defaultHttpClient()
) {
    suspend fun fetchDeviceDescription(locationUrl: String): UpnpDevice? = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder()
                .url(locationUrl)
                .header("Accept", "text/xml, application/xml")
                .get()
                .build()
            httpClient.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return@withContext null
                val xml = res.body?.string().orEmpty()
                parseDeviceDescription(locationUrl, xml)
            }
        } catch (_: Exception) {
            null
        }
    }

    suspend fun setTransportUri(
        device: UpnpDevice,
        streamUrl: String,
        meta: DlnaMeta = DlnaMeta(),
        mimeType: String = "audio/flac"
    ) {
        val bodyXml = buildSetTransportUriBody(streamUrl, meta, mimeType)
        sendSoap(
            controlUrl = device.avTransportControlUrl,
            serviceType = SERVICE_AV_TRANSPORT,
            action = "SetAVTransportURI",
            bodyXml = bodyXml
        )
    }

    suspend fun play(device: UpnpDevice) {
        sendSoap(
            controlUrl = device.avTransportControlUrl,
            serviceType = SERVICE_AV_TRANSPORT,
            action = "Play",
            bodyXml = "<InstanceID>0</InstanceID><Speed>1</Speed>"
        )
    }

    suspend fun stop(device: UpnpDevice) {
        sendSoap(
            controlUrl = device.avTransportControlUrl,
            serviceType = SERVICE_AV_TRANSPORT,
            action = "Stop",
            bodyXml = "<InstanceID>0</InstanceID>"
        )
    }

    suspend fun setVolume(device: UpnpDevice, volume0to1: Float) {
        if (device.renderingControlUrl.isBlank()) return
        val level = (volume0to1.coerceIn(0f, 1f) * 100f).toInt()
        sendSoap(
            controlUrl = device.renderingControlUrl,
            serviceType = SERVICE_RENDERING_CONTROL,
            action = "SetVolume",
            bodyXml = "<InstanceID>0</InstanceID><Channel>Master</Channel><DesiredVolume>$level</DesiredVolume>"
        )
    }

    suspend fun getVolume(device: UpnpDevice): Float? {
        if (device.renderingControlUrl.isBlank()) return null
        return try {
            val xml = sendSoap(
                controlUrl = device.renderingControlUrl,
                serviceType = SERVICE_RENDERING_CONTROL,
                action = "GetVolume",
                bodyXml = "<InstanceID>0</InstanceID><Channel>Master</Channel>"
            )
            val match = CURRENT_VOLUME_REGEX.find(xml)
            match?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { it.coerceIn(0, 100) / 100f }
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun sendSoap(
        controlUrl: String,
        serviceType: String,
        action: String,
        bodyXml: String
    ): String = withContext(Dispatchers.IO) {
        val soapPayload = buildString {
            append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\r\n")
            append("<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" ")
            append("s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\">\r\n")
            append("  <s:Body>\r\n")
            append("    <u:").append(action).append(" xmlns:u=\"").append(serviceType).append("\">\r\n")
            append("      ").append(bodyXml).append("\r\n")
            append("    </u:").append(action).append(">\r\n")
            append("  </s:Body>\r\n")
            append("</s:Envelope>")
        }
        val req = Request.Builder()
            .url(controlUrl)
            .header("SOAPACTION", "\"$serviceType#$action\"")
            .post(soapPayload.toRequestBody(XML_MEDIA_TYPE))
            .build()
        httpClient.newCall(req).execute().use { res ->
            val responseText = res.body?.string().orEmpty()
            if (!res.isSuccessful) {
                throw IllegalStateException("UPnP $action failed with HTTP ${res.code}: $responseText")
            }
            responseText
        }
    }

    companion object {
        const val SERVICE_AV_TRANSPORT = "urn:schemas-upnp-org:service:AVTransport:1"
        const val SERVICE_RENDERING_CONTROL = "urn:schemas-upnp-org:service:RenderingControl:1"

        private val XML_MEDIA_TYPE = "text/xml; charset=\"utf-8\"".toMediaType()
        private val FRIENDLY_NAME_REGEX = Regex("<friendlyName>([^<]+)</friendlyName>", RegexOption.IGNORE_CASE)
        private val MODEL_NAME_REGEX = Regex("<modelName>([^<]+)</modelName>", RegexOption.IGNORE_CASE)
        private val AV_TRANSPORT_REGEX = Regex(
            "<serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType>[\\s\\S]*?<controlURL>([^<]+)</controlURL>",
            RegexOption.IGNORE_CASE
        )
        private val RENDERING_CONTROL_REGEX = Regex(
            "<serviceType>urn:schemas-upnp-org:service:RenderingControl:1</serviceType>[\\s\\S]*?<controlURL>([^<]+)</controlURL>",
            RegexOption.IGNORE_CASE
        )
        private val CURRENT_VOLUME_REGEX = Regex("<CurrentVolume>(\\d+)</CurrentVolume>", RegexOption.IGNORE_CASE)

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .build()

        internal fun parseDeviceDescription(locationUrl: String, xml: String): UpnpDevice? {
            val avTransportMatch = AV_TRANSPORT_REGEX.find(xml) ?: return null
            val friendlyName = FRIENDLY_NAME_REGEX.find(xml)?.groupValues?.getOrNull(1)?.trim()
                ?.takeIf { it.isNotEmpty() } ?: "DLNA Receiver"
            val modelName = MODEL_NAME_REGEX.find(xml)?.groupValues?.getOrNull(1)?.trim()
                ?.takeIf { it.isNotEmpty() }
            val renderingMatch = RENDERING_CONTROL_REGEX.find(xml)

            return UpnpDevice(
                id = locationUrl,
                friendlyName = friendlyName,
                modelName = modelName,
                location = locationUrl,
                avTransportControlUrl = resolveUrl(locationUrl, avTransportMatch.groupValues[1].trim()),
                renderingControlUrl = renderingMatch?.groupValues?.getOrNull(1)?.trim()
                    ?.let { resolveUrl(locationUrl, it) }
                    .orEmpty()
            )
        }

        internal fun buildSetTransportUriBody(
            streamUrl: String,
            meta: DlnaMeta,
            mimeType: String
        ): String {
            val title = escapeXml(meta.title.ifBlank { "Hebigat Radio" })
            val artist = escapeXml(meta.artist.ifBlank { "Live Broadcast" })
            val album = escapeXml(meta.album.ifBlank { "Hebigat Radio" })
            val escapedUrl = escapeXml(streamUrl)
            val protocolInfo = getProtocolInfo(mimeType)

            // musicTrack (not audioBroadcast): Denon/HEOS firmware ignores audioBroadcast items.
            val didl = "<DIDL-Lite xmlns=\"urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/\" " +
                "xmlns:dc=\"http://purl.org/dc/elements/1.1/\" " +
                "xmlns:upnp=\"urn:schemas-upnp-org:metadata-1-0/upnp/\">" +
                "<item id=\"0\" parentID=\"-1\" restricted=\"1\">" +
                "<dc:title>$title</dc:title>" +
                "<dc:creator>$artist</dc:creator>" +
                "<upnp:album>$album</upnp:album>" +
                "<upnp:class>object.item.audioItem.musicTrack</upnp:class>" +
                "<res protocolInfo=\"$protocolInfo\">$escapedUrl</res>" +
                "</item>" +
                "</DIDL-Lite>"

            val escapedDidl = escapeXml(didl)
            return "<InstanceID>0</InstanceID>" +
                "<CurrentURI>$escapedUrl</CurrentURI>" +
                "<CurrentURIMetaData>$escapedDidl</CurrentURIMetaData>"
        }

        internal fun getProtocolInfo(mimeType: String): String {
            if (mimeType == "audio/mpeg") return "http-get:*:audio/mpeg:*"
            return "http-get:*:$mimeType:$LIVE_DLNA_FEATURES"
        }

        internal fun resolveUrl(base: String, relative: String): String {
            if (relative.startsWith("http://") || relative.startsWith("https://")) return relative
            val parsed = URI(base)
            val authority = if (parsed.port != -1) "${parsed.host}:${parsed.port}" else parsed.host
            if (relative.startsWith("/")) {
                return "${parsed.scheme}://$authority$relative"
            }
            val rawPath = parsed.rawPath.orEmpty()
            val basePath = rawPath.substring(0, rawPath.lastIndexOf('/') + 1).ifEmpty { "/" }
            return "${parsed.scheme}://$authority$basePath$relative"
        }

        internal fun escapeXml(unsafe: String): String = unsafe
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")
    }
}
