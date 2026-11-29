package me.jstephan.iptv.data

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import me.jstephan.iptv.model.EpgEntry
import me.jstephan.iptv.model.MediaItem

/**
 * The channels' short guides, asked only for the rows on screen, [CONCURRENT] at a time, and kept until the last programme
 * known ends or [FRESH_MILLIS] pass. A request cancelled because its row scrolled away is not taken for "no guide": it is asked
 * again the next time the row shows; one that failed is asked again after [RETRY_MILLIS].
 */
class EpgStore(private val client: IptvClient, private val now: () -> Long = System::currentTimeMillis) {
    private data class Cached(val entries: List<EpgEntry>, val validUntil: Long)

    private val gate = Semaphore(CONCURRENT)
    private val mutex = Mutex()
    private val cache = object : LinkedHashMap<String, Cached>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Cached>?) = size > MAX_CHANNELS
    }

    /** What is known now, without asking: for the first frame of a row. */
    suspend fun cached(channel: MediaItem): List<EpgEntry>? = mutex.withLock { cache[channel.id] }?.entries

    suspend fun guide(channel: MediaItem): List<EpgEntry> {
        mutex.withLock { cache[channel.id] }?.takeIf { it.validUntil > now() }?.let { return it.entries }
        val result = gate.withPermit { attempt { client.shortEpg(channel) } }
        val time = now()
        val entries = result.getOrDefault(emptyList()).sortedBy { it.startMillis }
        val validUntil = when {
            result.isFailure -> time + RETRY_MILLIS
            else -> minOf(time + FRESH_MILLIS, entries.lastOrNull()?.endMillis?.takeIf { it > time } ?: (time + FRESH_MILLIS))
        }
        mutex.withLock { cache[channel.id] = Cached(entries, validUntil) }
        return entries
    }

    companion object {
        const val CONCURRENT = 4
        const val FRESH_MILLIS = 10 * 60_000L
        const val RETRY_MILLIS = 60_000L
        private const val MAX_CHANNELS = 2000

        /** The programme on at [time] and the ones after it. */
        fun current(entries: List<EpgEntry>, time: Long): Pair<EpgEntry?, List<EpgEntry>> {
            val on = entries.firstOrNull { it.isOn(time) }
            val after = entries.filter { it.startMillis >= (on?.endMillis ?: time) }
            return on to after
        }
    }
}
