package me.jstephan.iptv.data

import kotlinx.coroutines.runBlocking
import me.jstephan.iptv.model.MediaItem
import me.jstephan.iptv.model.MediaKind
import me.jstephan.iptv.ui.duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class ProgressTest {
    private val series = MediaItem(
        id = "$PROVIDER-series-7",
        kind = MediaKind.SERIES,
        name = "Show",
        playbackRef = "7",
    )

    @Test
    fun recordsResumesAndFinishes() = runBlocking<Unit> {
        val dir = Files.createTempDirectory("progress").toFile()
        val store = ProgressStore(dir)
        val key = PlaybackProgress.episodeKey(series, "e1")
        val first = PlaybackProgress(
            key = key,
            itemId = series.id,
            episodeId = "e1",
            season = 1,
            episode = 1,
            positionMillis = 600_000,
            durationMillis = 2_400_000,
            updatedAtMillis = 0,
            item = series,
        )
        store.record(first)
        assertEquals(listOf(key), store.continueWatching(PROVIDER).map { it.key })
        // Another provider's row doesn't show it.
        assertTrue(store.continueWatching("00000000-0000-0000-0000-000000000002").isEmpty())
        store.record(store[key]!!.copy(positionMillis = 2_380_000))
        assertTrue(store[key]!!.isFinished)
        assertTrue(store.continueWatching(PROVIDER).isEmpty())
        val reloaded = ProgressStore(dir).also { it.load() }
        assertEquals("Show", reloaded[key]?.item?.name)
        dir.deleteRecursively()
    }

    @Test
    fun formatsDurations() {
        assertEquals("4:05", duration(245_000))
        assertEquals("1:02:03", duration(3_723_000))
    }

    private companion object {
        const val PROVIDER = "00000000-0000-0000-0000-000000000001"
    }
}
