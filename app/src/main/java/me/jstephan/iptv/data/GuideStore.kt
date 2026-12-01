package me.jstephan.iptv.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import me.jstephan.iptv.model.EpgEntry
import me.jstephan.iptv.model.MediaItem
import me.jstephan.iptv.model.Provider
import me.jstephan.iptv.model.ProviderKind
import java.io.File

/**
 * The selected provider's programme guides: its whole guide (XMLTV, cached on disk for the chosen time), the short guides of the
 * channels on screen it doesn't cover, and the public fallback guide for the hours both leave empty. Compose state, read and
 * written on the main thread; the downloads and parsing run off it.
 */
class GuideStore(
    private val scope: CoroutineScope,
    private val provider: Provider,
    private val client: IptvClient,
    cacheDir: File,
    private val now: () -> Long = AppClock::now,
) {
    var full by mutableStateOf<Guide>(emptyMap())
        private set
    var short by mutableStateOf<Guide>(emptyMap())
        private set
    var fallback by mutableStateOf<Guide>(emptyMap())
        private set

    /** When the shown whole guide was downloaded. */
    var updatedAtMillis by mutableStateOf<Long?>(null)
        private set
    var isLoading by mutableStateOf(false)
        private set
    var isLoadingFallback by mutableStateOf(false)
        private set
    var lastError by mutableStateOf<String?>(null)
        private set

    private val fullCache = GuideCache(cacheDir, "guides")
    private val fallbackCache = GuideCache(cacheDir, "fallback-guides")
    private var fullJob: Job? = null
    private var fallbackJob: Job? = null
    private var fallbackKey: String? = null

    private class Merged(val full: List<EpgEntry>?, val short: List<EpgEntry>?, val fallback: List<EpgEntry>?, val entries: List<EpgEntry>)

    /** [entries] by channel: rows ask at every recomposition; worked out again only when one of its guides changed. */
    private val merged = HashMap<String, Merged>()

    private val gate = Semaphore(SHORT_REQUESTS)
    private val inFlight = HashSet<String>()
    private val retryAt = HashMap<String, Long>()

    /** The channel's programmes, its guides merged ([GuideMerge.merge]). */
    fun entries(channel: MediaItem): List<EpgEntry> {
        val fromFull = full[channel.id]
        val fromShort = short[channel.id]
        val fromFallback = fallback[channel.id]
        merged[channel.id]?.let { cached ->
            if (cached.full === fromFull && cached.short === fromShort && cached.fallback === fromFallback) return cached.entries
        }
        val entries = GuideMerge.merge(fromFull.orEmpty(), fromShort.orEmpty(), fromFallback.orEmpty())
        merged[channel.id] = Merged(fromFull, fromShort, fromFallback, entries)
        return entries
    }

    fun refresh(channels: List<MediaItem>, preferences: GuidePreferences, force: Boolean = false) {
        refreshFull(channels, preferences, force)
        refreshFallback(channels, preferences, force)
    }

    private fun refreshFull(channels: List<MediaItem>, preferences: GuidePreferences, force: Boolean) {
        if (preferences.lifetimeHours == 0 || provider.kind == ProviderKind.DEMO) {
            fullJob?.cancel()
            full = emptyMap()
            updatedAtMillis = null
            if (preferences.lifetimeHours == 0) fullCache.clear()
            return
        }
        if (channels.isEmpty()) return
        // A download already running stands, unless asked again (Refresh, a new setting): then it starts over.
        if (fullJob?.isActive == true) {
            if (!force) return
            fullJob?.cancel()
        }
        fullJob = scope.launch {
            val cached = if (force) null else fullCache.load(provider.id)
            if (cached != null) {
                full = cached.guide
                updatedAtMillis = cached.savedAtMillis
                if (now() - cached.savedAtMillis < preferences.lifetimeHours * HOUR) return@launch
            }
            isLoading = true
            lastError = null
            // Back off even when cancelled (the guide turned off, another download): Refresh stayed greyed out otherwise.
            val result = try {
                attempt { client.fullGuide(channels, now()) }
            } finally {
                isLoading = false
            }
            val fetched = result.getOrElse {
                lastError = it.message ?: it.javaClass.simpleName
                return@launch
            } ?: return@launch
            // An empty answer most likely means the provider has no whole guide: what is shown stays.
            if (fetched.isEmpty() && full.isNotEmpty()) return@launch
            full = withContext(Dispatchers.Default) { GuideMerge.keepingRunning(full, fetched, now()) }
            updatedAtMillis = now()
            if (fetched.isNotEmpty()) fullCache.save(provider.id, fetched)
        }
    }

    private fun refreshFallback(channels: List<MediaItem>, preferences: GuidePreferences, force: Boolean) {
        val source = preferences.fallback
        if (source == FallbackSource.OFF || provider.kind == ProviderKind.DEMO) {
            fallbackJob?.cancel()
            fallback = emptyMap()
            fallbackKey = null
            return
        }
        val key = "${provider.id}-${source.key}-${preferences.customUrl.hashCode().toUInt().toString(RADIX)}"
        val sameRunning = fallbackJob?.isActive == true && fallbackKey == key
        if (channels.isEmpty() || (sameRunning && !force)) return
        if (fallbackKey != key) fallback = emptyMap()
        fallbackKey = key
        fallbackJob?.cancel()
        fallbackJob = scope.launch {
            val cached = if (force) null else fallbackCache.load(key)
            if (cached != null) {
                fallback = cached.guide
                if (now() - cached.savedAtMillis < FallbackGuide.LIFETIME_MILLIS) return@launch
            }
            isLoadingFallback = true
            val loaded = try {
                attempt { FallbackGuide.load(source, preferences.customUrl, channels, now()) }.getOrNull()
            } finally {
                isLoadingFallback = false
            }
            // A failure keeps what is shown. An empty result (none of these channels in the guide) is kept too.
            if (loaded != null && fallbackKey == key) {
                fallback = loaded
                fallbackCache.save(key, loaded)
            }
        }
    }

    /**
     * Fetches [channel]'s short guide when its other guides have nothing on now: at most every 10 minutes, sooner once its last
     * known programme has ended, a minute later after a failure. A request cancelled because its row scrolled away is asked again
     * the next time the row shows.
     */
    suspend fun loadShortIfNeeded(channel: MediaItem) {
        val time = now()
        if (GuideMerge.merge(full[channel.id].orEmpty(), short[channel.id].orEmpty()).any { it.isOn(time) }) return
        if (channel.id in inFlight || (retryAt[channel.id] ?: 0) > time) return
        inFlight += channel.id
        try {
            gate.withPermit {
                val result = attempt { client.shortEpg(channel) }
                val answeredAt = now()
                val entries = result.getOrElse {
                    retryAt[channel.id] = answeredAt + RETRY_MILLIS
                    return
                }
                // Providers stop listing a programme some time after it starts: one learnt earlier and still on stays.
                val running = short[channel.id].orEmpty().filter { old ->
                    old.isOn(answeredAt) && entries.none { GuideMerge.isSameProgramme(it, old) }
                }
                val kept = (entries.filter { it.endMillis > answeredAt } + running).sortedBy { it.startMillis }
                val refresh = minOf(answeredAt + REFRESH_MILLIS, kept.lastOrNull()?.endMillis ?: Long.MAX_VALUE)
                retryAt[channel.id] = maxOf(refresh, answeredAt + RETRY_MILLIS)
                if (kept.isNotEmpty() || short.containsKey(channel.id)) short = short + (channel.id to kept)
            }
        } finally {
            inFlight -= channel.id
        }
    }

    private companion object {
        const val HOUR = 3_600_000L
        const val SHORT_REQUESTS = 4
        const val REFRESH_MILLIS = 10 * 60_000L
        const val RETRY_MILLIS = 60_000L
        const val RADIX = 36
    }
}
