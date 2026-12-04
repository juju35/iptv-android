package me.jstephan.iptv.player

import me.jstephan.iptv.model.streamContainers
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.xml.sax.ErrorHandler
import org.xml.sax.InputSource
import org.xml.sax.SAXParseException
import java.io.StringReader
import java.net.URI
import javax.xml.parsers.DocumentBuilderFactory

/** A UPnP / DLNA media renderer on the network (a TV without Chromecast), reached through its AVTransport service. */
data class DlnaDevice(val udn: String, val name: String, val avTransportUrl: String)

/** Where a renderer is in what it plays; 0 when it doesn't say (live streams). */
data class DlnaPosition(val positionMillis: Long, val durationMillis: Long)

/**
 * The UPnP AV protocol, without the network: SSDP search messages, device descriptions, SOAP envelopes and DIDL-Lite
 * metadata. What a TV renderer needs to play an address: SetAVTransportURI, then Play.
 */
object Dlna {
    const val SSDP_ADDRESS = "239.255.255.250"
    const val SSDP_PORT = 1900
    private const val RENDERER = "urn:schemas-upnp-org:device:MediaRenderer:1"
    private const val AV_TRANSPORT = "urn:schemas-upnp-org:service:AVTransport:1"
    private const val BYTE_ORDER_MARK = '\uFEFF'

    /** Renderers wait up to [maxWaitSeconds] before answering, so that a network full of them doesn't answer at once. */
    fun searchMessage(maxWaitSeconds: Int = 2): String =
        "M-SEARCH * HTTP/1.1\r\n" +
            "HOST: $SSDP_ADDRESS:$SSDP_PORT\r\n" +
            "MAN: \"ssdp:discover\"\r\n" +
            "MX: $maxWaitSeconds\r\n" +
            "ST: $RENDERER\r\n\r\n"

    /** The description's address in an answer to the search; null for anything else (other devices' announcements). */
    fun location(message: String): String? {
        val lines = message.lines().map { it.trimEnd('\r') }
        if (lines.firstOrNull()?.startsWith("HTTP/1.1 200") != true) return null
        val headers = lines.drop(1).mapNotNull { line ->
            val colon = line.indexOf(':')
            if (colon <= 0) null else line.substring(0, colon).trim().lowercase() to line.substring(colon + 1).trim()
        }.toMap()
        if (headers["st"]?.contains("MediaRenderer", ignoreCase = true) == false) return null
        return headers["location"]?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
    }

    /** The renderer a description (at [location]) tells of, by its AVTransport service; null when it has none. */
    fun device(location: String, xml: String): DlnaDevice? {
        val document = parse(xml) ?: return null
        val base = document.documentElement.child("URLBase")?.takeIf { it.isNotBlank() } ?: location
        val services = document.getElementsByTagNameNS("*", "service")
        return (0 until services.length).firstNotNullOfOrNull { index ->
            (services.item(index) as? Element)?.let { renderer(it, base, location) }
        }
    }

    private fun renderer(service: Element, base: String, location: String): DlnaDevice? {
        if (service.child("serviceType")?.contains(":service:AVTransport:") != true) return null
        val control = service.child("controlURL")?.takeIf { it.isNotBlank() } ?: return null
        // service < serviceList < device: the device that has the service (a TV may nest it in an embedded device).
        val device = service.parentNode?.parentNode as? Element ?: return null
        val url = resolve(base, control) ?: return null
        val name = device.child("friendlyName")?.takeIf { it.isNotBlank() }
            ?: runCatching { URI(location).host }.getOrNull()
            ?: location
        return DlnaDevice(udn = device.child("UDN")?.takeIf { it.isNotBlank() } ?: location, name = name, avTransportUrl = url)
    }

    /** An AVTransport action, its arguments in the order the specification lists them. */
    fun soap(action: String, arguments: List<Pair<String, String>>): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"utf-8\"?>")
        append("<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" ")
        append("s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\"><s:Body>")
        append("<u:$action xmlns:u=\"$AV_TRANSPORT\">")
        arguments.forEach { (name, value) -> append("<$name>").append(escape(value)).append("</$name>") }
        append("</u:$action></s:Body></s:Envelope>")
    }

    fun soapAction(action: String): String = "\"$AV_TRANSPORT#$action\""

    /** What the TV shows while it plays, and the stream's type: many renderers refuse an address without it. */
    fun metadata(title: String, url: String, mimeType: String, isLive: Boolean, artworkUrl: String?): String = buildString {
        append("<DIDL-Lite xmlns=\"urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/\" xmlns:dc=\"http://purl.org/dc/elements/1.1/\" ")
        append("xmlns:upnp=\"urn:schemas-upnp-org:metadata-1-0/upnp/\">")
        append("<item id=\"0\" parentID=\"-1\" restricted=\"1\">")
        append("<dc:title>").append(escape(title)).append("</dc:title>")
        artworkUrl?.let { append("<upnp:albumArtURI>").append(escape(it)).append("</upnp:albumArtURI>") }
        append("<upnp:class>object.item.videoItem").append(if (isLive) ".videoBroadcast" else ".movie").append("</upnp:class>")
        append("<res protocolInfo=\"").append(escape(protocolInfo(mimeType, isLive))).append("\">")
        append(escape(url)).append("</res></item></DIDL-Lite>")
    }

    /** DLNA's flags: seekable by time for films, not for live; streamed, not downloaded. */
    private fun protocolInfo(mimeType: String, isLive: Boolean): String =
        "http-get:*:$mimeType:DLNA.ORG_OP=${if (isLive) "00" else "01"};DLNA.ORG_CI=0;" +
            "DLNA.ORG_FLAGS=01700000000000000000000000000000"

    private val MIME_TYPES = mapOf(
        "m3u8" to "application/vnd.apple.mpegurl",
        "ts" to "video/mpeg",
        "mkv" to "video/x-matroska",
        "webm" to "video/webm",
        "avi" to "video/x-msvideo",
        "mp4" to "video/mp4",
        "m4v" to "video/mp4",
        "mov" to "video/quicktime",
    )

    /** By the address's extension, the path's or one in its query (Stalker); live without one: MPEG-TS. */
    fun mimeType(url: String, isLive: Boolean): String =
        streamContainers(url).firstNotNullOfOrNull { MIME_TYPES[it] }
            ?: if (isLive) "video/mpeg" else "video/mp4"

    /**
     * TVs play MPEG-TS, rarely HLS: an Xtream channel (`/live/user/password/123.m3u8`) is asked for in `.ts`, which panels
     * serve for the same channel.
     */
    fun preferTransportStream(url: String): String {
        val path = url.substringBefore('?')
        if ("/live/" !in path || !path.endsWith(".m3u8", ignoreCase = true)) return url
        return path.dropLast(".m3u8".length) + ".ts" + url.substring(path.length)
    }

    /** `H:MM:SS`, as Seek takes it. */
    fun time(millis: Long): String {
        val seconds = (millis / 1000).coerceAtLeast(0)
        return "%d:%02d:%02d".format(seconds / 3600, seconds / 60 % 60, seconds % 60)
    }

    /** `H:MM:SS` or `H:MM:SS.fff` in millis; 0 for `NOT_IMPLEMENTED`, empty or anything else. */
    fun millis(time: String?): Long {
        val parts = time?.trim()?.split(':') ?: return 0
        if (parts.size != 3) return 0
        val hours = parts[0].toLongOrNull() ?: return 0
        val minutes = parts[1].toLongOrNull() ?: return 0
        val seconds = parts[2].toDoubleOrNull() ?: return 0
        return ((hours * 3600 + minutes * 60) * 1000 + seconds * 1000).toLong()
    }

    /** The first element named [name] in a SOAP answer (`RelTime`, `CurrentTransportState`…). */
    fun value(xml: String, name: String): String? =
        parse(xml)?.getElementsByTagNameNS("*", name)?.item(0)?.textContent?.trim()

    /** A SOAP fault's reason (`errorDescription`, else the UPnP error code); null when [xml] isn't one. */
    fun fault(xml: String): String? {
        val document = parse(xml) ?: return null
        if (document.getElementsByTagNameNS("*", "Fault").length == 0) return null
        val description = document.getElementsByTagNameNS("*", "errorDescription").item(0)?.textContent?.trim()
        val code = document.getElementsByTagNameNS("*", "errorCode").item(0)?.textContent?.trim()
        return description?.takeIf { it.isNotEmpty() } ?: code?.let { "UPnP error $it" } ?: "UPnP error"
    }

    private fun resolve(base: String, path: String): String? = runCatching {
        val baseUri = URI(base.trim()).let { if (it.path.isNullOrEmpty()) URI("${base.trim()}/") else it }
        baseUri.resolve(path.trim()).toString()
    }.getOrNull()

    private fun Element.child(name: String): String? {
        val children = childNodes
        for (index in 0 until children.length) {
            val node = children.item(index)
            if (node is Element && (node.localName ?: node.nodeName.substringAfter(':')) == name) return node.textContent?.trim()
        }
        return null
    }

    /** Devices on the network are not trusted: no DOCTYPE, no external entities. */
    private fun parse(xml: String): Document? = runCatching {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            isExpandEntityReferences = false
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
        }
        // Quietly: a broken description is just not a renderer.
        val text = xml.trimStart(BYTE_ORDER_MARK, ' ', '\r', '\n', '\t')
        factory.newDocumentBuilder().apply { setErrorHandler(QuietErrors) }.parse(InputSource(StringReader(text)))
    }.getOrNull()

    private fun escape(text: String): String = buildString(text.length) {
        text.forEach { char ->
            when (char) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&apos;")
                else -> append(char)
            }
        }
    }

    private object QuietErrors : ErrorHandler {
        override fun warning(exception: SAXParseException) = Unit

        override fun error(exception: SAXParseException) = throw exception

        override fun fatalError(exception: SAXParseException) = throw exception
    }
}
