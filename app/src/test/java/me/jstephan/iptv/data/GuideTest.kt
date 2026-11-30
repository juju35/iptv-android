package me.jstephan.iptv.data

import me.jstephan.iptv.model.EpgEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.StringReader
import java.util.zip.GZIPOutputStream

class GuideTest {
    private val xml = """<?xml version="1.0" encoding="UTF-8"?>
        <!DOCTYPE tv SYSTEM "xmltv.dtd">
        <tv generator-info-name="test">
          <channel id="TF1.fr"><display-name>TF1</display-name><icon src="x"/></channel>
          <channel id="Arte.fr"><display-name lang="fr">Arte</display-name></channel>
          <!-- a comment -->
          <programme start="20261029200000 +0100" stop="20261029204500 +0100" channel="TF1.fr">
            <title lang="fr">Le Journal &amp; la météo</title><title lang="en">News</title>
            <desc><![CDATA[Les <b>titres</b>]]></desc>
          </programme>
          <programme start="20261029200000" stop="20261029210000" channel="Arte.fr"><title>Documentaire</title></programme>
        </tv>"""

    @Test
    fun readsChannelsAndProgrammes() {
        val channels = mutableMapOf<String, List<String>>()
        val programmes = mutableListOf<Triple<String, String, String?>>()
        XmltvReader(StringReader(xml)).read(object : XmltvReader.Handler {
            override fun channel(id: String, names: List<String>) {
                channels[id] = names
            }

            override fun wants(channel: String) = channel != "Arte.fr"

            override fun programme(channel: String, startMillis: Long, stopMillis: Long, title: String, description: String?) {
                programmes += Triple(channel, title, description)
                assertEquals(45 * 60_000L, stopMillis - startMillis)
            }
        })
        assertEquals(mapOf("TF1.fr" to listOf("TF1"), "Arte.fr" to listOf("Arte")), channels)
        assertEquals(listOf(Triple("TF1.fr", "Le Journal & la météo", "Les <b>titres</b>")), programmes)
    }

    @Test
    fun readsTimesWithAndWithoutOffset() {
        assertEquals(1_793_300_400_000L, XmltvReader.time("20261029200000 +0100"))
        assertEquals(1_793_304_000_000L, XmltvReader.time("20261029200000"))
        assertNull(XmltvReader.time("tonight"))
    }

    private fun entry(title: String, start: Int, end: Int) = EpgEntry(title, start * 60_000L, end * 60_000L)

    @Test
    fun shortGuideWinsAndFallbackOnlyFillsGaps() {
        val full = listOf(entry("Full A", 0, 60), entry("Full B", 60, 120), entry("Full B again", 62, 118))
        val short = listOf(entry("Short A", 2, 58))
        val fallback = listOf(entry("Before", -60, 10), entry("Running into A", -20, 30), entry("After", 120, 180))
        val merged = GuideMerge.merge(full, short, fallback)
        assertEquals(listOf("Before", "Short A", "Full B", "After"), merged.map { it.title })
        assertEquals(2 * 60_000L, merged.first { it.title == "Before" }.endMillis)
    }

    @Test
    fun scheduleSkipsWhatStartsDuringTheCurrentProgramme() {
        val entries = listOf(entry("Now", 0, 60), entry("Odd", 30, 50), entry("Next", 60, 90))
        val (now, after) = GuideMerge.schedule(entries, 10 * 60_000L)
        assertEquals("Now", now?.title)
        assertEquals(listOf("Next"), after.map { it.title })
    }

    @Test
    fun channelsMatchByIdOrFrenchName() {
        assertEquals("tf1", ChannelMatcher.key("FR | TF1 FHD"))
        assertEquals("france2", ChannelMatcher.key("France 2 HD"))
        assertEquals("tf1", ChannelMatcher.key("TF1.fr"))
        val guide = mapOf("TF1.fr" to listOf("TF1"), "RTL.de" to listOf("RTL"), "Arte.fr" to listOf("Arte"))
        val channels = listOf(
            ChannelMatcher.Channel("a", null, "FR | TF1 HD"),
            ChannelMatcher.Channel("b", null, "DE | RTL"),
            ChannelMatcher.Channel("c", "arte.fr", "Whatever"),
        )
        assertEquals(mapOf("TF1.fr" to listOf("a"), "Arte.fr" to listOf("c")), ChannelMatcher.match(channels, guide))
    }

    @Test
    fun fallbackGuideIsUnpackedAndMatched() {
        val bytes = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(xml.toByteArray()) } }.toByteArray()
        val stream = FallbackGuide.unpacked(BufferedInputStream(ByteArrayInputStream(bytes)))!!
        val channels = listOf(ChannelMatcher.Channel("item-1", null, "FR: TF1"))
        val guide = FallbackGuide.parse(stream, channels, now = 1_793_300_400_000L)
        assertEquals(listOf("Le Journal & la météo"), guide["item-1"]?.map { it.title })
        assertNull(FallbackGuide.unpacked(BufferedInputStream(ByteArrayInputStream("<html>404</html>".toByteArray()))))
        assertTrue(FallbackSource.COMPLETE.urls("").first().endsWith("xmltv.xz"))
    }
}
