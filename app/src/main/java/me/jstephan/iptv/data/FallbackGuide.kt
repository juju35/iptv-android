package me.jstephan.iptv.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import me.jstephan.iptv.model.EpgEntry
import me.jstephan.iptv.model.MediaItem
import okhttp3.Request
import org.tukaani.xz.XZInputStream
import java.io.BufferedInputStream
import java.io.IOException
import java.io.InputStream
import java.util.zip.GZIPInputStream

/**
 * A public XMLTV guide that fills what the provider's guides leave out (providers often stop listing a programme some time
 * after it starts), never in place of their own programmes. The French guides of xmltvfr.fr (XML-TV-Fr) by default.
 */
enum class FallbackSource(val key: String, private val names: List<String>) {
    OFF("off", emptyList()),
    COMPLETE("complete", listOf("xmltv")),
    FRANCE("france", listOf("xmltv_fr")),
    TNT("tnt", listOf("xmltv_tnt")),
    CUSTOM("custom", emptyList()),
    ;

    /** Addresses to try in order, compressed first: the site asks for the compressed files (its bandwidth keeps it free). */
    fun urls(customUrl: String): List<String> = when (this) {
        OFF -> emptyList()
        CUSTOM -> listOfNotNull(customUrl.trim().takeIf { it.startsWith("http://") || it.startsWith("https://") })
        else -> names.flatMap { name -> listOf("$name.xz", "$name.xml.xz", "$name.xml.gz", "$name.gz").map { "$BASE$it" } }
    }

    companion object {
        private const val BASE = "https://xmltvfr.fr/xmltv/"

        fun of(key: String?): FallbackSource = entries.firstOrNull { it.key == key } ?: COMPLETE
    }
}

object FallbackGuide {
    /** The sources are regenerated once a day. */
    const val LIFETIME_MILLIS = 12 * 3_600_000L

    /**
     * Downloads and reads the guide for [channels]: programmes by `MediaItem.id`, between 6 h ago and 36 h ahead. Null when no
     * address of the source answers with a guide.
     */
    suspend fun load(source: FallbackSource, customUrl: String, channels: List<MediaItem>, now: Long): Guide? =
        withContext(Dispatchers.IO) {
            val wanted = channels.map { ChannelMatcher.Channel(it.id, it.epgChannelId, it.name) }
            for (url in source.urls(customUrl)) {
                ensureActive()
                val guide = runCatching { read(url, wanted, now) }.getOrNull()
                if (guide != null) return@withContext guide
            }
            null
        }

    private fun read(url: String, channels: List<ChannelMatcher.Channel>, now: Long): Guide? {
        val request = Request.Builder().url(url).header("User-Agent", Http.USER_AGENT).build()
        Http.client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val stream = unpacked(BufferedInputStream(response.body.byteStream(), BUFFER)) ?: return null
            return parse(stream, channels, now)
        }
    }

    /** The guide's XML: `.xz`, `.gz` or plain, told by the first bytes; null for an error page. */
    fun unpacked(input: BufferedInputStream): InputStream? {
        input.mark(MAGIC_LENGTH)
        val head = ByteArray(MAGIC_LENGTH)
        val read = input.read(head)
        input.reset()
        val bytes = head.take(maxOf(read, 0))
        return when {
            bytes.take(XZ_MAGIC.size) == XZ_MAGIC -> BufferedInputStream(XZInputStream(input), BUFFER)
            bytes.take(2) == GZIP_MAGIC -> BufferedInputStream(GZIPInputStream(input, BUFFER), BUFFER)
            String(bytes.toByteArray(), Charsets.UTF_8).trimStart().let { it.startsWith("<?xml") || it.startsWith("<tv") } -> input
            else -> null
        }
    }

    /** The channel list comes first in XMLTV: matched at the first programme, then only those channels' programmes are read. */
    fun parse(stream: InputStream, channels: List<ChannelMatcher.Channel>, now: Long): Guide {
        val from = now - 6 * 3_600_000L
        val until = now + 36 * 3_600_000L
        val guideNames = HashMap<String, List<String>>()
        var matches: Map<String, List<String>>? = null
        val guide = HashMap<String, MutableList<EpgEntry>>()
        val handler = object : XmltvReader.Handler {
            override fun channel(id: String, names: List<String>) {
                guideNames[id] = names
            }

            override fun wants(channel: String): Boolean {
                val found = matches ?: ChannelMatcher.match(channels, guideNames).also { matches = it }
                return channel in found
            }

            override fun programme(channel: String, startMillis: Long, stopMillis: Long, title: String, description: String?) {
                if (stopMillis <= from || startMillis >= until) return
                val entry = EpgEntry(title, startMillis, stopMillis, description)
                matches?.get(channel)?.forEach { item -> guide.getOrPut(item) { ArrayList() } += entry }
            }
        }
        try {
            XmltvReader(stream.reader(Charsets.UTF_8)).read(handler)
        } catch (error: IOException) {
            // A gzip trailer that doesn't check out, or a connection cut at the end: what was read is the guide.
            if (guide.isEmpty()) throw error
        }
        return guide.mapValues { (_, entries) -> entries.sortedBy { it.startMillis } }
    }

    private const val BUFFER = 256 * 1024
    private const val MAGIC_LENGTH = 16
    private val XZ_MAGIC = listOf<Byte>(0xFD.toByte(), 0x37, 0x7A, 0x58, 0x5A, 0x00)
    private val GZIP_MAGIC = listOf<Byte>(0x1F, 0x8B.toByte())
}
