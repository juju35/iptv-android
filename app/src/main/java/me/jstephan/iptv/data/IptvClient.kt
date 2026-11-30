package me.jstephan.iptv.data

import me.jstephan.iptv.model.Category
import me.jstephan.iptv.model.EpgEntry
import me.jstephan.iptv.model.Episode
import me.jstephan.iptv.model.MediaItem
import me.jstephan.iptv.model.MediaKind
import me.jstephan.iptv.model.Provider
import me.jstephan.iptv.model.ProviderKind
import me.jstephan.iptv.model.SeriesDetail

/** What the app needs from a provider, whatever its protocol. */
interface IptvClient {
    suspend fun authenticate()

    suspend fun categories(kind: MediaKind): List<Category>

    suspend fun items(kind: MediaKind): List<MediaItem>

    suspend fun seriesDetail(item: MediaItem): SeriesDetail

    /** The playable address of a channel or film. */
    suspend fun streamUrl(item: MediaItem): String

    suspend fun episodeUrl(episode: Episode): String

    /** The next few programmes of a channel; empty when the provider has none. */
    suspend fun shortEpg(channel: MediaItem): List<EpgEntry> = emptyList()

    /**
     * The provider's whole guide (XMLTV) for [channels], by `MediaItem.id`, between 6 h before [now] and 36 h after; null when
     * the protocol has none.
     */
    suspend fun fullGuide(channels: List<MediaItem>, now: Long): Guide? = null

    /** A film's summary when the lists don't carry it. */
    suspend fun plot(item: MediaItem): String? = item.plot

    /** HTTP headers the player sends with the stream (a portal-specific User-Agent). */
    val streamHeaders: Map<String, String> get() = emptyMap()

    /** Called every 30 s while something plays: Stalker portals cut the stream of a box that stops reporting in. */
    suspend fun keepAlive() = Unit

    companion object {
        fun forProvider(provider: Provider): IptvClient = when (provider.kind) {
            ProviderKind.XTREAM -> XtreamClient(provider)
            ProviderKind.STALKER -> StalkerClient(provider)
            ProviderKind.DEMO -> DemoClient(provider)
        }
    }
}

/** A provider that tells when its subscription ends and how many connections it allows. */
interface AccountSource {
    suspend fun accountInfo(): AccountInfo
}
