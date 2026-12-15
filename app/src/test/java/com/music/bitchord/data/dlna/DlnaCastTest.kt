package com.music.bitchord.data.dlna

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class DlnaCastTest {

    @Test
    fun `FlacRemuxer passes native fLaC stream straight through`() {
        val nativeFlac = "fLaC".toByteArray(Charsets.US_ASCII) + byteArrayOf(0x80.toByte(), 0x00, 0x00, 0x22, 1, 2, 3, 4)
        val out = ByteArrayOutputStream()
        FlacRemuxer(BufferedInputStream(ByteArrayInputStream(nativeFlac)), out).run()
        assertArrayEquals(nativeFlac, out.toByteArray())
    }

    @Test
    fun `FlacRemuxer strips Ogg framing, rewrites STREAMINFO, drops comments, and renumbers frames across chains`() {
        // Build Ogg-FLAC mapping header packet (51 bytes):
        // 0x7F "FLAC" major(1) minor(0) headerCount(0x0001) "fLaC" blockHeader(0x00,0x00,0x00,0x22) + 34 bytes STREAMINFO
        val mappingHeader = ByteArray(51)
        mappingHeader[0] = 0x7F.toByte()
        "FLAC".toByteArray(Charsets.US_ASCII).copyInto(mappingHeader, 1)
        mappingHeader[5] = 1
        mappingHeader[6] = 0
        mappingHeader[7] = 0
        mappingHeader[8] = 1
        "fLaC".toByteArray(Charsets.US_ASCII).copyInto(mappingHeader, 9)
        mappingHeader[13] = 0x00 // STREAMINFO, not marked last in Ogg
        mappingHeader[14] = 0x00
        mappingHeader[15] = 0x00
        mappingHeader[16] = 0x22 // 34 bytes
        // Original min/max blocksize = 4096 (0x1000)
        mappingHeader[17] = 0x10; mappingHeader[18] = 0x00
        mappingHeader[19] = 0x10; mappingHeader[20] = 0x00
        // Original framesize non-zero
        mappingHeader[21] = 0x01; mappingHeader[22] = 0x02

        // VORBIS_COMMENT metadata packet (should be dropped)
        val vorbisComment = byteArrayOf(0x84.toByte(), 0x00, 0x00, 0x04, 1, 2, 3, 4)

        // Minimal valid fixed-blocksize FLAC frame (blockSize code 0x01 = 192 samples, frame number = 0)
        val frame1 = buildFlacFrame(bsCode = 0x01, frameOrSampleNum = 0, payload = byteArrayOf(0x11, 0x22, 0x33))
        // Second chain restarts frame number at 0
        val frame2 = buildFlacFrame(bsCode = 0x01, frameOrSampleNum = 0, payload = byteArrayOf(0x44, 0x55, 0x66))

        val oggStream = ByteArrayOutputStream().apply {
            write(wrapOggPage(mappingHeader))
            write(wrapOggPage(vorbisComment))
            write(wrapOggPage(frame1))
            // New song / chain boundary re-sends mapping header + frame number 0
            write(wrapOggPage(mappingHeader))
            write(wrapOggPage(frame2))
        }.toByteArray()

        val out = ByteArrayOutputStream()
        FlacRemuxer(BufferedInputStream(ByteArrayInputStream(oggStream)), out).run()
        val result = out.toByteArray()

        // Verify native "fLaC" magic + STREAMINFO marked as last (0x80)
        assertEquals("fLaC", String(result, 0, 4, Charsets.US_ASCII))
        assertEquals(0x80, result[4].toInt() and 0xFF)
        assertEquals(34, result[7].toInt() and 0xFF)
        // Verify rewritten min_blocksize=16 (0x0010), max_blocksize=4096 (0x1000), framesizes=0
        assertEquals(0x00, result[8].toInt() and 0xFF)
        assertEquals(0x10, result[9].toInt() and 0xFF)
        assertEquals(0x10, result[10].toInt() and 0xFF)
        assertEquals(0x00, result[11].toInt() and 0xFF)
        for (k in 12..17) {
            assertEquals(0, result[k].toInt() and 0xFF)
        }

        // After 4 ("fLaC") + 4 (header) + 34 (STREAMINFO) = 42 bytes, frame 1 starts
        assertEquals(0xFF, result[42].toInt() and 0xFF)
        assertEquals(0xF9, result[43].toInt() and 0xFF) // variable-blocksize strategy bit set
        assertEquals(0x00, result[46].toInt() and 0xFF) // sample number = 0

        // Frame 2 starts right after frame 1 (frame 1 has 1-byte sample number 0 -> total len = frame1.size)
        val f2Offset = 42 + frame1.size
        assertEquals(0xFF, result[f2Offset].toInt() and 0xFF)
        assertEquals(0xF9, result[f2Offset + 1].toInt() and 0xFF)
        // Sample number for frame 2 must be 192 (0xC0 -> UTF-8 2-byte encoding: 0xC3, 0x80)
        assertEquals(0xC3, result[f2Offset + 4].toInt() and 0xFF)
        assertEquals(0x80, result[f2Offset + 5].toInt() and 0xFF)
    }

    @Test
    fun `UpnpClient parses device description and sends DLNA FLAC SetAVTransportURI, Play, GetVolume, SetVolume, Stop`() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            val descXml = """
                <?xml version="1.0" encoding="utf-8"?>
                <root xmlns="urn:schemas-upnp-org:device-1-0">
                  <device>
                    <friendlyName>Denon AVR-X2800H</friendlyName>
                    <modelName>AVR-X2800H</modelName>
                    <serviceList>
                      <service>
                        <serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType>
                        <controlURL>/upnp/control/renderer_dvc/AVTransport</controlURL>
                      </service>
                      <service>
                        <serviceType>urn:schemas-upnp-org:service:RenderingControl:1</serviceType>
                        <controlURL>/upnp/control/renderer_dvc/RenderingControl</controlURL>
                      </service>
                    </serviceList>
                  </device>
                </root>
            """.trimIndent()

            server.enqueue(MockResponse().setResponseCode(200).setBody(descXml))
            server.enqueue(MockResponse().setResponseCode(200).setBody("<ok/>")) // SetAVTransportURI
            server.enqueue(MockResponse().setResponseCode(200).setBody("<ok/>")) // Play
            server.enqueue(
                MockResponse().setResponseCode(200)
                    .setBody("<s:Envelope><s:Body><u:GetVolumeResponse><CurrentVolume>42</CurrentVolume></u:GetVolumeResponse></s:Body></s:Envelope>")
            )
            server.enqueue(MockResponse().setResponseCode(200).setBody("<ok/>")) // SetVolume
            server.enqueue(MockResponse().setResponseCode(200).setBody("<ok/>")) // Stop

            val client = UpnpClient()
            val descUrl = server.url("/upnp/desc/aios_device.xml").toString()
            val device = client.fetchDeviceDescription(descUrl)

            assertNotNull(device)
            assertEquals("Denon AVR-X2800H", device!!.friendlyName)
            assertEquals("AVR-X2800H", device.modelName)
            assertTrue(device.avTransportControlUrl.endsWith("/upnp/control/renderer_dvc/AVTransport"))
            assertTrue(device.renderingControlUrl.endsWith("/upnp/control/renderer_dvc/RenderingControl"))

            val relayUrl = "http://192.168.1.50:41234/hebigat-live.flac"
            client.setTransportUri(
                device = device,
                streamUrl = relayUrl,
                meta = DlnaMeta(title = "Jazz & Soul", artist = "Hebigat DJ", album = "Hebigat Radio"),
                mimeType = "audio/flac"
            )
            client.play(device)
            val vol = client.getVolume(device)
            assertEquals(0.42f, vol!!, 0.001f)
            client.setVolume(device, 0.65f)
            client.stop(device)

            // Inspect recorded requests
            server.takeRequest() // description GET

            val setUriReq = server.takeRequest()
            assertEquals("\"urn:schemas-upnp-org:service:AVTransport:1#SetAVTransportURI\"", setUriReq.getHeader("SOAPACTION"))
            val setUriBody = setUriReq.body.readUtf8()
            assertTrue(setUriBody.contains(relayUrl))
            assertTrue(setUriBody.contains("object.item.audioItem.musicTrack"))
            assertTrue(setUriBody.contains("http-get:*:audio/flac:$LIVE_DLNA_FEATURES"))
            assertTrue(setUriBody.contains("Jazz &amp;amp; Soul"))

            val playReq = server.takeRequest()
            assertEquals("\"urn:schemas-upnp-org:service:AVTransport:1#Play\"", playReq.getHeader("SOAPACTION"))

            val getVolReq = server.takeRequest()
            assertEquals("\"urn:schemas-upnp-org:service:RenderingControl:1#GetVolume\"", getVolReq.getHeader("SOAPACTION"))

            val setVolReq = server.takeRequest()
            assertEquals("\"urn:schemas-upnp-org:service:RenderingControl:1#SetVolume\"", setVolReq.getHeader("SOAPACTION"))
            assertTrue(setVolReq.body.readUtf8().contains("<DesiredVolume>65</DesiredVolume>"))

            val stopReq = server.takeRequest()
            assertEquals("\"urn:schemas-upnp-org:service:AVTransport:1#Stop\"", stopReq.getHeader("SOAPACTION"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `SsdpDiscovery extracts LOCATION and USN headers case-insensitively`() {
        val response = "HTTP/1.1 200 OK\r\n" +
            "CACHE-CONTROL: max-age=1800\r\n" +
            "location: http://192.168.1.99:60006/upnp/desc/aios_device/aios_device.xml\r\n" +
            "USN: uuid:1234-5678::urn:schemas-upnp-org:device:MediaRenderer:1\r\n\r\n"
        assertEquals(
            "http://192.168.1.99:60006/upnp/desc/aios_device/aios_device.xml",
            SsdpDiscovery.extractHeader(response, "LOCATION")
        )
        assertEquals(
            "uuid:1234-5678::urn:schemas-upnp-org:device:MediaRenderer:1",
            SsdpDiscovery.extractHeader(response, "USN")
        )
    }

    private fun wrapOggPage(packet: ByteArray): ByteArray {
        require(packet.size < 255)
        val page = ByteArrayOutputStream()
        page.write("OggS".toByteArray(Charsets.US_ASCII))
        page.write(ByteArray(22)) // version..crc
        page.write(1) // 1 segment
        page.write(packet.size) // lacing value
        page.write(packet)
        return page.toByteArray()
    }

    private fun buildFlacFrame(bsCode: Int, frameOrSampleNum: Int, payload: ByteArray): ByteArray {
        val header = byteArrayOf(
            0xFF.toByte(),
            0xF8.toByte(), // fixed-blocksize sync
            ((bsCode shl 4) or 0x09).toByte(), // 44.1kHz
            0x18.toByte(), // stereo, 16-bit
            frameOrSampleNum.toByte()
        )
        val crc8 = computeCrc8(header)
        val out = ByteArrayOutputStream()
        out.write(header)
        out.write(crc8)
        out.write(payload)
        out.write(0x00) // dummy CRC-16 (FlacRemuxer recomputes CRC-16)
        out.write(0x00)
        return out.toByteArray()
    }

    private fun computeCrc8(bytes: ByteArray): Int {
        var c = 0
        for (b in bytes) {
            c = c xor (b.toInt() and 0xFF)
            repeat(8) {
                c = if ((c and 0x80) != 0) ((c shl 1) xor 0x07) and 0xFF else (c shl 1) and 0xFF
            }
        }
        return c
    }
}
