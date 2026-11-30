package me.jstephan.iptv.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MetadataTest {
    @Test
    fun cleansSearchNames() {
        assertEquals("Perdus dans l'espace" to "2018", MetadataText.searchName("|FR| Perdus dans l'espace (2018)", null))
        assertEquals("Dune" to "2021", MetadataText.searchName("FR - Dune [MULTI] (2021)", "2021-09-15"))
        assertEquals("The Office" to null, MetadataText.searchName("The Office", null))
        assertEquals(MetadataText.key("Élite"), MetadataText.key("elite!"))
    }

    @Test
    fun dropsGenericEpisodeTitles() {
        assertNull(MetadataText.meaningfulTitle("Épisode 3"))
        assertNull(MetadataText.meaningfulTitle("episode 12"))
        assertEquals("Pilot", MetadataText.meaningfulTitle("Pilot"))
    }

    @Test
    fun mergesWithoutReplacing() {
        val first = mapOf(1 to mapOf(1 to EpisodeInfo("Pilote", null)))
        val second = mapOf(
            1 to mapOf(1 to EpisodeInfo("Pilot", "Summary"), 2 to EpisodeInfo("Two", null)),
            2 to mapOf(1 to EpisodeInfo("S2", "S")),
        )
        val merged = EpisodeMetadata.merge(first, second)
        assertEquals(EpisodeInfo("Pilote", "Summary"), merged[1]?.get(1))
        assertEquals(EpisodeInfo("Two", null), merged[1]?.get(2))
        assertEquals(EpisodeInfo("S2", "S"), merged[2]?.get(1))
    }

    @Test
    fun readsTvMazeHtml() {
        assertEquals("Tom & Jerry meet again.", EpisodeMetadata.plainText("<p>Tom &amp; Jerry <b>meet</b> again.</p>"))
    }

    @Test
    fun cleansProgrammeTitles() {
        assertEquals("Le Parrain", TitleExtrasLoader.programmeName("Film : Le Parrain"))
        assertEquals("Les Simpson", TitleExtrasLoader.programmeName("Les Simpson (S12, ép. 3)"))
        assertEquals("Friends", TitleExtrasLoader.programmeName("Friends - Saison 2 Épisode 4"))
    }

    @Test
    fun ranksVideos() {
        val json = Json.parseToJsonElement(
            """
            [
              {"key": "a", "site": "YouTube", "type": "Clip", "iso_639_1": "fr", "official": true, "name": "Clip"},
              {"key": "b", "site": "YouTube", "type": "Trailer", "iso_639_1": "en", "official": true, "name": "Trailer EN"},
              {"key": "c", "site": "YouTube", "type": "Trailer", "iso_639_1": "fr", "official": false, "name": "Bande-annonce"},
              {"key": "d", "site": "Dailymotion", "type": "Trailer", "iso_639_1": "fr", "name": "Elsewhere"},
              {"key": "c", "site": "YouTube", "type": "Trailer", "iso_639_1": "fr", "name": "Duplicate"}
            ]
            """,
        ).jsonArray.map { it.jsonObject }
        assertEquals(listOf("c", "b", "a"), TitleExtrasLoader.videos(json, "fr").map { it.id })
    }
}
