package me.jstephan.iptv.data

import me.jstephan.iptv.model.Provider
import me.jstephan.iptv.model.ProviderKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncTest {
    private val home = Provider(
        id = "a",
        name = "Home",
        kind = ProviderKind.XTREAM,
        serverUrl = "http://a",
        username = "u",
    )
    private val box = Provider(
        id = "b",
        name = "Box",
        kind = ProviderKind.STALKER,
        serverUrl = "http://b",
        macAddress = "00:1A:79:00:00:01",
    )

    private fun progress(key: String, at: Long, position: Long = 1_000) =
        PlaybackProgress(key = key, itemId = key, positionMillis = position, durationMillis = 10_000, updatedAtMillis = at)

    @Test
    fun firstSyncKeepsBothSides() {
        val local = SyncSnapshot(providers = listOf(home), settings = mapOf(SyncSnapshot.TMDB_KEY to "key"))
        val remote = SyncSnapshot(providers = listOf(box), settings = mapOf(SyncSnapshot.DNS to "quad9"))
        val merged = SyncMerge.merge(SyncSnapshot(), local, remote)
        assertEquals(listOf(home, box), merged.providers)
        assertEquals(mapOf(SyncSnapshot.TMDB_KEY to "key", SyncSnapshot.DNS to "quad9"), merged.settings)
    }

    @Test
    fun deletionsAndEditsCarryOver() {
        val base = SyncSnapshot(providers = listOf(home, box), settings = mapOf(SyncSnapshot.TMDB_KEY to "old"))
        // Deleted here; renamed and key cleared on the other device.
        val local = base.copy(providers = listOf(home))
        val renamed = box.copy(name = "Living room")
        val remote = base.copy(providers = listOf(home, renamed), settings = emptyMap())
        val merged = SyncMerge.merge(base, local, remote)
        assertEquals(listOf(home), merged.providers)
        assertTrue(merged.settings.isEmpty())
        // Renamed there, untouched here: the new name comes.
        assertEquals(listOf(home, renamed), SyncMerge.merge(base, base, remote).providers)
    }

    @Test
    fun listsMergeItemByItem() {
        val merged = SyncMerge.list(base = listOf("x", "y"), local = listOf("x", "z"), remote = listOf("x", "y", "w"))
        assertEquals(listOf("x", "z", "w"), merged)
        assertEquals(listOf("y"), SyncMerge.list(base = listOf("x", "y"), local = listOf("y"), remote = listOf("x", "y")))
    }

    @Test
    fun progressKeepsTheLatest() {
        val local = SyncSnapshot(
            progress = mapOf("m" to progress("m", at = 10, position = 1), "n" to progress("n", at = 5)),
        )
        val remote = SyncSnapshot(
            progress = mapOf("m" to progress("m", at = 20, position = 2), "n" to progress("n", at = 1)),
        )
        val merged = SyncMerge.merge(SyncSnapshot(), local, remote).progress
        assertEquals(2L, merged["m"]?.positionMillis)
        assertEquals(5L, merged["n"]?.updatedAtMillis)
    }

    @Test
    fun snapshotRoundTrips() {
        val organize = Organize(
            hiddenLanguages = setOf("EN"),
            hidesTestChannels = false,
            cleansListNames = false,
            myList = listOf("a-movie-1"),
        )
        val snapshot = SyncSnapshot.of(
            providers = listOf(home, box),
            guide = GuidePreferences(fallback = FallbackSource.TNT),
            metadata = MetadataPreferences(tmdbKey = "key", dns = EncryptedDns.CLOUDFLARE),
            organize = organize,
            progress = mapOf("m" to progress("m", at = 3)),
        )
        val decoded = SyncSnapshot.decode(snapshot.encode())
        assertEquals(snapshot, decoded)
        assertEquals(organize, decoded?.organize())
        assertEquals(FallbackSource.TNT, decoded?.guide(GuidePreferences())?.fallback)
        assertEquals(EncryptedDns.CLOUDFLARE, decoded?.metadata(MetadataPreferences())?.dns)
        // Defaults are left out: a device that never changed them doesn't override another's choice.
        assertTrue(SyncSnapshot.of(emptyList(), GuidePreferences(), MetadataPreferences(), Organize(), emptyMap()).settings.isEmpty())
    }
}
