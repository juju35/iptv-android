package me.jstephan.iptv.data

import kotlinx.coroutines.runBlocking
import me.jstephan.iptv.model.Catalog
import me.jstephan.iptv.model.Category
import me.jstephan.iptv.model.MediaItem
import me.jstephan.iptv.model.MediaKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OrganizeTest {
    @Test
    fun readsTags() {
        assertEquals("FR", ContentTags.language("FR | Movies"))
        assertEquals("EN", ContentTags.language("[EN] News"))
        assertEquals("VOSTFR", ContentTags.language("Dune (vostfr)"))
        assertEquals("MULTI", ContentTags.language("Dune MULTiSUBS"))
        assertNull(ContentTags.language("France 2"))
        assertEquals("FHD", ContentTags.quality("TF1 FHD"))
        assertEquals("4K", ContentTags.quality("Sport UHD"))
        assertTrue(ContentTags.isTest("★★★ SPORT ★★★"))
        // Invisible marks around a channel's name (zero-width space, BOM, "\r") don't make it a separator.
        assertFalse(ContentTags.isTest("\u200BTF1 HD\u200B"))
        assertFalse(ContentTags.isTest("\uFEFFFrance 2\r"))
        assertTrue(ContentTags.isTest("\uFEFF★ SPORT ★\u200B"))
        assertTrue(ContentTags.isTest("Test channel"))
        assertFalse(ContentTags.isTest("Contest"))
    }

    @Test
    fun cleansListNames() {
        assertEquals("Films", ContentTags.cleanedName("FR | Films ★", listOf("FR |")))
        assertEquals("FRANCE Sport", ContentTags.cleanedName("FRANCE Sport", listOf("FR")))
        assertEquals("FR", ContentTags.cleanedName("FR", listOf("FR")))
    }

    private fun item(id: String, name: String, category: String, kind: MediaKind = MediaKind.LIVE) =
        MediaItem(id, kind, name, categoryIds = listOf(category), playbackRef = id)

    @Test
    fun filtersHideItemsAndLists() = runBlocking<Unit> {
        val catalog = Catalog(
            categories = mapOf(
                MediaKind.LIVE to listOf(Category("1", "FR | General"), Category("2", "EN | News"), Category("3", "TEST")),
            ),
            items = mapOf(
                MediaKind.LIVE to listOf(
                    item("a", "TF1 FHD", "1"),
                    item("b", "France 2 HD", "1"),
                    item("c", "BBC", "2"),
                    item("d", "Probe", "3"),
                ),
            ),
        )
        val organize = Organize(
            hiddenLanguages = setOf("EN"),
            hiddenQualities = setOf("HD"),
            hidesTestChannels = true,
            myList = listOf("a"),
        )
        val index = CatalogIndex.build(catalog, organize, "p")
        assertEquals(listOf("a"), index[MediaKind.LIVE].items.map { it.id })
        assertEquals(listOf("1"), index[MediaKind.LIVE].categories.map { it.category.id })
        assertEquals(3, index[MediaKind.LIVE].listOptions.size)
        assertEquals(listOf("a"), index.myList.map { it.id })
        assertEquals(listOf("FR", "EN"), index.languages.map { it.tag })
    }

    @Test
    fun hidesTestAndSeparatorListsOfEveryKind() = runBlocking<Unit> {
        val catalog = Catalog(
            categories = mapOf(
                MediaKind.MOVIE to listOf(Category("1", "Action"), Category("2", "TEST VOD"), Category("3", "★★★ FILMS 2024 ★★★")),
                MediaKind.SERIES to listOf(Category("4", "Drama"), Category("5", "Series TEST")),
            ),
            items = mapOf(
                MediaKind.MOVIE to listOf(
                    item("a", "The Test", "1", MediaKind.MOVIE),
                    item("b", "Probe", "2", MediaKind.MOVIE),
                    item("c", "Header", "3", MediaKind.MOVIE),
                ),
                MediaKind.SERIES to listOf(item("d", "Lost", "4", MediaKind.SERIES), item("e", "Pilot", "5", MediaKind.SERIES)),
            ),
        )
        val index = CatalogIndex.build(catalog, Organize(), "p")
        // A film named "Test" stays: only lists are judged by name outside Live TV.
        assertEquals(listOf("a"), index[MediaKind.MOVIE].items.map { it.id })
        assertEquals(listOf("1"), index[MediaKind.MOVIE].categories.map { it.category.id })
        assertEquals(listOf("d"), index[MediaKind.SERIES].items.map { it.id })
        val shown = CatalogIndex.build(catalog, Organize(hidesTestChannels = false), "p")
        assertEquals(3, shown[MediaKind.MOVIE].items.size)
    }

    @Test
    fun togglesMyList() {
        val organize = Organize(myList = listOf("x")).toggledInMyList("y")
        assertEquals(listOf("y", "x"), organize.myList)
        assertEquals(listOf("x"), organize.toggledInMyList("y").myList)
    }
}
