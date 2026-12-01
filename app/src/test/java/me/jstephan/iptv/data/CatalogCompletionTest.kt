package me.jstephan.iptv.data

import me.jstephan.iptv.model.Catalog
import me.jstephan.iptv.model.Category
import me.jstephan.iptv.model.MediaItem
import me.jstephan.iptv.model.MediaKind
import org.junit.Assert.assertEquals
import org.junit.Test

class CatalogCompletionTest {
    private fun item(kind: MediaKind, id: String) = MediaItem(id = id, kind = kind, name = id, playbackRef = id)

    @Test
    fun keepsTheKindsThatFailed() {
        val older = Catalog(
            categories = mapOf(MediaKind.SERIES to listOf(Category("s", "Series"))),
            items = mapOf(
                MediaKind.MOVIE to listOf(item(MediaKind.MOVIE, "old-movie")),
                MediaKind.SERIES to listOf(item(MediaKind.SERIES, "old-series")),
            ),
        )
        val fresh = Catalog(items = mapOf(MediaKind.MOVIE to listOf(item(MediaKind.MOVIE, "new-movie"))))
        val completed = fresh.completedWith(older)
        assertEquals(listOf("new-movie"), completed.items(MediaKind.MOVIE).map { it.id })
        assertEquals(listOf("old-series"), completed.items(MediaKind.SERIES).map { it.id })
        assertEquals(listOf("s"), completed.categories(MediaKind.SERIES).map { it.id })
    }
}
