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
        // With no text to take out, the special characters still go.
        assertEquals("FR Films", ContentTags.cleanedName("★ FR | Films ★", emptyList()))
        // No space doubled, opening or closing the name, whatever the spaces were.
        assertEquals("Action Films", ContentTags.cleanedName("\u200B  Action\t\u00A0 Films \r\n", emptyList()))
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
    fun hidesAnItemListedAgainInAVisibleList() = runBlocking<Unit> {
        val catalog = Catalog(
            categories = mapOf(MediaKind.MOVIE to listOf(Category("1", "New"), Category("2", "Italian films"))),
            items = mapOf(
                MediaKind.MOVIE to listOf(
                    item("a", "La dolce vita", "1", MediaKind.MOVIE),
                    item("b", "Heat", "1", MediaKind.MOVIE),
                    item("a", "La dolce vita", "2", MediaKind.MOVIE),
                ),
            ),
        )
        val shown = CatalogIndex.build(catalog, Organize(), "p")[MediaKind.MOVIE]
        assertEquals(listOf("a", "b"), shown.items.map { it.id })
        assertEquals(listOf("a"), shown.items("2").map { it.id })
        val organize = Organize(hiddenLists = setOf(Organize.listKey("p", MediaKind.MOVIE, "2")))
        assertEquals(listOf("b"), CatalogIndex.build(catalog, organize, "p")[MediaKind.MOVIE].items.map { it.id })
    }

    @Test
    fun cleansListNamesUnlessTurnedOff() = runBlocking<Unit> {
        val catalog = Catalog(
            categories = mapOf(MediaKind.MOVIE to listOf(Category("1", " ★  Action   Films ★ "))),
            items = mapOf(MediaKind.MOVIE to listOf(item("a", "Heat", "1", MediaKind.MOVIE))),
        )
        val cleaned = CatalogIndex.build(catalog, Organize(), "p")
        assertEquals("Action Films", cleaned[MediaKind.MOVIE].categories.single().category.name)
        val raw = CatalogIndex.build(catalog, Organize(cleansListNames = false), "p")
        assertEquals(" ★  Action   Films ★ ", raw[MediaKind.MOVIE].categories.single().category.name)
    }

    @Test
    fun togglesMyList() {
        val organize = Organize(myList = listOf("x")).toggledInMyList("y")
        assertEquals(listOf("y", "x"), organize.myList)
        assertEquals(listOf("x"), organize.toggledInMyList("y").myList)
    }
}
