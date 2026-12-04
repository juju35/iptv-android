package me.jstephan.iptv.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DlnaTest {
    @Test
    fun readsSearchAnswers() {
        val answer = "HTTP/1.1 200 OK\r\nCACHE-CONTROL: max-age=1800\r\nLocation: http://192.168.1.20:49153/description.xml\r\n" +
            "ST: urn:schemas-upnp-org:device:MediaRenderer:1\r\nUSN: uuid:abc::urn:schemas-upnp-org:device:MediaRenderer:1\r\n\r\n"
        assertEquals("http://192.168.1.20:49153/description.xml", Dlna.location(answer))
        assertNull(Dlna.location("NOTIFY * HTTP/1.1\r\nLOCATION: http://192.168.1.2/x.xml\r\n\r\n"))
        assertNull(Dlna.location("HTTP/1.1 200 OK\r\nST: urn:dial-multiscreen-org:service:dial:1\r\nLOCATION: http://h/d.xml\r\n\r\n"))
        assertNull(Dlna.location("HTTP/1.1 200 OK\r\nLOCATION: file:///etc/passwd\r\n\r\n"))
        assertTrue(Dlna.searchMessage().endsWith("ST: urn:schemas-upnp-org:device:MediaRenderer:1\r\n\r\n"))
    }

    @Test
    fun readsDescriptions() {
        val xml = """
            <?xml version="1.0"?>
            <root xmlns="urn:schemas-upnp-org:device-1-0">
              <device>
                <deviceType>urn:schemas-upnp-org:device:MediaRenderer:1</deviceType>
                <friendlyName>43PUS6703/12</friendlyName>
                <UDN>uuid:philips-tv</UDN>
                <serviceList>
                  <service>
                    <serviceType>urn:schemas-upnp-org:service:RenderingControl:1</serviceType>
                    <controlURL>/RenderingControl/control</controlURL>
                  </service>
                  <service>
                    <serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType>
                    <controlURL>AVTransport/control</controlURL>
                  </service>
                </serviceList>
              </device>
            </root>
        """.trimIndent()
        val device = Dlna.device("http://192.168.1.20:49153/nmrDescription.xml", xml)
        assertEquals(DlnaDevice("uuid:philips-tv", "43PUS6703/12", "http://192.168.1.20:49153/AVTransport/control"), device)
        // A server without a renderer: nothing.
        assertNull(Dlna.device("http://h/d.xml", xml.replace("AVTransport:1", "ContentDirectory:1")))
        // URLBase without a path.
        val based = xml.replace("<device>", "<URLBase>http://192.168.1.21:8080</URLBase><device>")
        assertEquals("http://192.168.1.21:8080/AVTransport/control", Dlna.device("http://h/d.xml", based)?.avTransportUrl)
        assertNull(Dlna.device("http://h/d.xml", "not xml"))
    }

    @Test
    fun escapesSoapAndMetadata() {
        val url = "http://h/live/u/p&x/1.ts"
        val metadata = Dlna.metadata("Tom & Jerry", url, "video/mpeg", isLive = true, artworkUrl = null)
        assertTrue("Tom &amp; Jerry" in metadata)
        assertTrue("DLNA.ORG_OP=00" in metadata)
        val envelope = Dlna.soap("SetAVTransportURI", listOf("InstanceID" to "0", "CurrentURI" to url, "CurrentURIMetaData" to metadata))
        assertTrue("<CurrentURI>http://h/live/u/p&amp;x/1.ts</CurrentURI>" in envelope)
        // The metadata travels escaped inside the envelope, and comes back whole.
        assertEquals(metadata, Dlna.value(envelope, "CurrentURIMetaData"))
        assertEquals("\"urn:schemas-upnp-org:service:AVTransport:1#Play\"", Dlna.soapAction("Play"))
    }

    @Test
    fun readsAnswersAndFaults() {
        val answer = """<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/"><s:Body>
            <u:GetPositionInfoResponse xmlns:u="urn:schemas-upnp-org:service:AVTransport:1">
            <Track>1</Track><TrackDuration>1:02:03</TrackDuration><RelTime>0:00:10.500</RelTime>
            </u:GetPositionInfoResponse></s:Body></s:Envelope>"""
        assertEquals(3_723_000L, Dlna.millis(Dlna.value(answer, "TrackDuration")))
        assertEquals(10_500L, Dlna.millis(Dlna.value(answer, "RelTime")))
        assertNull(Dlna.fault(answer))
        val fault = """<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/"><s:Body><s:Fault>
            <faultcode>s:Client</faultcode><faultstring>UPnPError</faultstring><detail>
            <UPnPError xmlns="urn:schemas-upnp-org:control-1-0"><errorCode>714</errorCode></UPnPError>
            </detail></s:Fault></s:Body></s:Envelope>"""
        assertEquals("UPnP error 714", Dlna.fault(fault))
    }

    @Test
    fun convertsTimes() {
        assertEquals("1:02:03", Dlna.time(3_723_400))
        assertEquals("0:00:00", Dlna.time(-5))
        assertEquals(0L, Dlna.millis("NOT_IMPLEMENTED"))
        assertEquals(0L, Dlna.millis(null))
    }

    @Test
    fun choosesStreamsForTvs() {
        assertEquals("http://h/live/u/p/1.ts", Dlna.preferTransportStream("http://h/live/u/p/1.m3u8"))
        assertEquals("http://h/live/u/p/1.ts?token=a", Dlna.preferTransportStream("http://h/live/u/p/1.m3u8?token=a"))
        assertEquals("http://h/movie/u/p/2.m3u8", Dlna.preferTransportStream("http://h/movie/u/p/2.m3u8"))
        assertEquals("video/mpeg", Dlna.mimeType("http://h/live/u/p/1.ts", isLive = true))
        assertEquals("video/mpeg", Dlna.mimeType("http://h/ch/1", isLive = true))
        assertEquals("video/x-matroska", Dlna.mimeType("http://h/play/movie.php?stream=12.mkv", isLive = false))
        assertEquals("video/mp4", Dlna.mimeType("http://h/movie/u/p/2", isLive = false))
    }
}
