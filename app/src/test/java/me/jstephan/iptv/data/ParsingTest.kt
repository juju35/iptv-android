package me.jstephan.iptv.data

import com.google.gson.stream.JsonReader
import kotlinx.coroutines.runBlocking
import me.jstephan.iptv.model.Catalog
import me.jstephan.iptv.model.Category
import me.jstephan.iptv.model.MediaItem
import me.jstephan.iptv.model.MediaKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.StringReader
import java.nio.file.Files

class ParsingTest {
    @Test
    fun streamsObjectsWithMixedTypes() {
        val json = """{"js":{"data":[{"id":12.0,"name":"One","category_ids":[3,"4"],"info":{"x":1}},"junk",{"id":"13","name":null}]}}"""
        val seen = mutableListOf<Fields>()
        JsonStream.objects(JsonReader(StringReader(json)), listOf("js", "data")) { seen += it }
        assertEquals(2, seen.size)
        assertEquals("12", seen[0]["id"])
        assertEquals(listOf("3", "4"), seen[0].list("category_ids"))
        assertNull(seen[1]["name"])
    }

    @Test
    fun answersThatAreNotListsYieldNothing() {
        var count = 0
        JsonStream.objects(JsonReader(StringReader("""{"user_info":{"auth":0}}""")), emptyList()) { count++ }
        assertEquals(0, count)
    }

    @Test
    fun placeholdersAreDropped() {
        assertNull(PanelText.meaningful(" n/A "))
        assertNull(PanelText.imageUrl("http://panel/images/not-found.jpg"))
        assertEquals("http://panel/a.jpg", PanelText.imageUrl("http://panel/a.jpg"))
    }

    @Test
    fun episodeTitleFollowsItsNumber() {
        val title = EpisodeText.title(emptyList(), "Lost in Space S03E01 (MULTi) - Three Little Birds", "Lost in Space")
        assertEquals("Three Little Birds", title)
        assertNull(EpisodeText.title(listOf("Lost in Space"), "Lost in Space S03E01", "Lost in Space"))
    }

    @Test
    fun searchForgivesAccentsSpacingAndOrder() = runBlocking<Unit> {
        val names = listOf("Spider-Man: No Way Home", "Pokémon", "L'Été meurtrier", "The Amazing Spider-Man")
        val index = SearchIndex.build(names.mapIndexed { i, name -> MediaItem("$i", MediaKind.MOVIE, name, playbackRef = "$i") })
        assertEquals("Pokémon", index.search("pokemon").single().name)
        assertEquals("L'Été meurtrier", index.search("lete").single().name)
        assertEquals("Spider-Man: No Way Home", index.search("spider man").first().name)
        assertEquals(2, index.search("spiderman").size)
    }

    @Test
    fun catalogCacheRoundTrips() = runBlocking<Unit> {
        val dir = Files.createTempDirectory("catalog").toFile()
        val cache = CatalogCache(dir)
        val item = MediaItem(
            id = "p-movie-1",
            kind = MediaKind.MOVIE,
            name = "Film",
            posterUrl = "http://x/p.jpg",
            categoryIds = listOf("2"),
            playbackRef = "1",
            containerExtension = "mkv",
            rating = 7.5,
            plot = "Plot",
            year = "2024",
        )
        val categories = mapOf(MediaKind.MOVIE to listOf(Category("2", "Drama")))
        val catalog = Catalog(categories, mapOf(MediaKind.MOVIE to listOf(item)))
        cache.save("p", catalog)
        val loaded = cache.load("p")!!.catalog
        assertEquals(listOf(item), loaded.items(MediaKind.MOVIE))
        assertEquals("Drama", loaded.categories(MediaKind.MOVIE).single().name)
        dir.deleteRecursively()
    }
}
