package me.jstephan.iptv.model

import java.util.UUID

/** An IPTV provider account: Xtream Codes (username / password) or a Stalker / Ministra portal (MAC address). */
data class Provider(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val kind: ProviderKind,
    /** Base URL of the portal: `http://host:8080` (Xtream) or `http://host/stalker_portal` (Stalker). */
    val serverUrl: String,
    val username: String = "",
    val password: String = "",
    val macAddress: String = "",
)

enum class ProviderKind { XTREAM, STALKER, DEMO }

enum class MediaKind(val key: String) {
    LIVE("live"),
    MOVIE("movie"),
    SERIES("series"),
}

data class Category(val id: String, val name: String)

/** A channel, film or series, whatever the protocol. */
data class MediaItem(
    /** `<provider>-<kind>-<portal id>`: unique across providers. */
    val id: String,
    val kind: MediaKind,
    val name: String,
    val posterUrl: String? = null,
    val categoryIds: List<String> = emptyList(),
    /** Xtream: stream / vod / series id. Stalker: the channel or film `cmd`. */
    val playbackRef: String,
    /** Xtream VOD container (mp4, mkv…). */
    val containerExtension: String? = null,
    val rating: Double? = null,
    val plot: String? = null,
    val year: String? = null,
    /** The channel's id in the provider's XMLTV guide (Xtream `epg_channel_id`). */
    val epgChannelId: String? = null,
) {
    fun belongsTo(category: String) = category in categoryIds
}

data class Episode(
    val id: String,
    val title: String,
    val season: Int,
    val number: Int,
    val plot: String? = null,
    val posterUrl: String? = null,
    val playbackRef: String,
    val containerExtension: String? = null,
)

data class SeriesDetail(val item: MediaItem, val seasons: Map<Int, List<Episode>>)

data class EpgEntry(
    val title: String,
    val startMillis: Long,
    val endMillis: Long,
    val description: String? = null,
) {
    fun isOn(now: Long) = now in startMillis until endMillis

    /** How far the programme has gone at [now], from 0 to 1. */
    fun progress(now: Long): Float {
        val length = endMillis - startMillis
        if (length <= 0) return 0f
        return ((now - startMillis).toFloat() / length).coerceIn(0f, 1f)
    }
}

/** Everything the player needs to start a stream. */
data class PlaybackRequest(
    val url: String,
    val title: String,
    val headers: Map<String, String> = emptyMap(),
    /** The channel, for live TV: its guide shows in the player, and the list around it is zapped through. */
    val channel: MediaItem? = null,
    val subtitle: String? = null,
    /** Where to start (resuming a film or an episode). */
    val startPositionMillis: Long = 0,
    /** What the progress is saved under; null for live TV. */
    val progress: ProgressContext? = null,
    /** The episode after this one, offered 30 s before the end and played when this one ends. */
    val nextLabel: String? = null,
    /** [url] by address when the network's DNS blocks its host and an encrypted resolver is chosen: VLC resolves on its own. */
    val vlcUrl: String? = null,
) {
    val isLive: Boolean get() = channel != null

    /**
     * A film or an episode in a container other than HLS or MP4 (Stalker's `…?stream=123.mkv`, `.mkv`, `.avi`…): played in
     * VLC from the start, as on iptv for Apple. Media3 shows such files' picture but often can't decode their sound (AC3,
     * DTS…), and plays on silently instead of failing over. Live channels stay with Media3.
     */
    val prefersVlc: Boolean
        get() {
            if (isLive) return false
            return streamContainers(url).none { it in MEDIA3_CONTAINERS }
        }

    /** The channel's logo, or the film's / series' poster: shown in the player, the Cast bar and the system's media controls. */
    val artworkUrl: String? get() = channel?.posterUrl ?: progress?.item?.posterUrl
}

/**
 * The file extensions a stream address hints at, lowercase: its path's (`…/42.mkv`), then those in its query values (Stalker's
 * `…/movie.php?stream=123.mkv`). Picks the player engine and tells the Chromecast what it receives.
 */
fun streamContainers(url: String): List<String> {
    val path = url.substringBefore('?').substringBefore('#')
    val query = url.substringAfter('?', "").substringBefore('#')
    return (
        listOf(path.substringAfterLast('/').substringAfterLast('.', "")) +
            query.split('&').map { it.substringAfter('=', "") }.filter { '.' in it }.map { it.substringAfterLast('.') }
        ).map { it.lowercase() }.filter { it.isNotEmpty() }
}

/** Containers Media3 plays with their sound; anything else goes to VLC (films and episodes). */
private val MEDIA3_CONTAINERS = setOf("m3u8", "mp4", "m4v", "mov")

/** What a film's or an episode's progress is saved under. */
data class ProgressContext(
    val key: String,
    val item: MediaItem,
    val episodeId: String? = null,
    val season: Int? = null,
    val episode: Int? = null,
)

/** The catalog of a provider, as its client returns it. */
data class Catalog(
    val categories: Map<MediaKind, List<Category>> = emptyMap(),
    val items: Map<MediaKind, List<MediaItem>> = emptyMap(),
) {
    fun items(kind: MediaKind): List<MediaItem> = items[kind].orEmpty()

    fun categories(kind: MediaKind): List<Category> = categories[kind].orEmpty()

    val isEmpty: Boolean get() = items.values.all { it.isEmpty() }

    /**
     * The kinds this catalogue lacks (a list that failed to download) taken from [older], the copy on the device: a kind that
     * failed this time must not wipe it on screen and on disk.
     */
    fun completedWith(older: Catalog?): Catalog {
        older ?: return this
        val missing = MediaKind.entries.filter { items(it).isEmpty() && older.items(it).isNotEmpty() }
        if (missing.isEmpty()) return this
        return Catalog(
            categories = categories + missing.associateWith { older.categories(it) },
            items = items + missing.associateWith { older.items(it) },
        )
    }
}

class IptvException(message: String) : Exception(message)
