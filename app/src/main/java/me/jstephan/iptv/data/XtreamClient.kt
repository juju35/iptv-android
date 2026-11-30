package me.jstephan.iptv.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import me.jstephan.iptv.model.Category
import me.jstephan.iptv.model.EpgEntry
import me.jstephan.iptv.model.Episode
import me.jstephan.iptv.model.IptvException
import me.jstephan.iptv.model.MediaItem
import me.jstephan.iptv.model.MediaKind
import me.jstephan.iptv.model.Provider
import me.jstephan.iptv.model.SeriesDetail
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.util.Base64

/** Xtream Codes client (`player_api.php`). */
class XtreamClient(private val provider: Provider) : IptvClient, AccountSource {
    /** Live output formats the panel allows for this account (`m3u8`, `ts`). */
    private var allowedOutputFormats: List<String> = emptyList()

    private val baseUrl: HttpUrl
        get() = provider.serverUrl.trim().trimEnd('/').toHttpUrlOrNull() ?: throw IptvException("Invalid server URL")

    private fun apiRequest(action: String?, vararg extra: Pair<String, String>): Request {
        val url = baseUrl.newBuilder()
            .addPathSegment("player_api.php")
            .addQueryParameter("username", provider.username)
            .addQueryParameter("password", provider.password)
            .apply {
                action?.let { addQueryParameter("action", it) }
                extra.forEach { (name, value) -> addQueryParameter(name, value) }
            }
            .build()
        return Request.Builder().url(url).header("User-Agent", Http.USER_AGENT).build()
    }

    private suspend fun api(action: String?, vararg extra: Pair<String, String>): JsonElement = Http.json(apiRequest(action, *extra))

    override suspend fun authenticate() {
        val userInfo = api(null).obj()?.get("user_info").obj() ?: throw IptvException("No user_info in the answer")
        if (userInfo["auth"].int() != 1) {
            throw IptvException("Authentication failed: ${userInfo["status"].text() ?: "unknown"}")
        }
        allowedOutputFormats = userInfo["allowed_output_formats"].array()?.mapNotNull { it.text()?.lowercase() }.orEmpty()
    }

    override suspend fun accountInfo(): AccountInfo {
        val userInfo = api(null).obj()?.get("user_info").obj() ?: return AccountInfo()
        // `exp_date` is a Unix timestamp, or null / empty for accounts that never expire.
        val expiresAt = AccountInfo.date(userInfo["exp_date"].text())
        return AccountInfo(
            expiresAtMillis = expiresAt,
            isUnlimited = expiresAt == null,
            maxConnections = userInfo["max_connections"].int(),
            activeConnections = userInfo["active_cons"].int(),
        )
    }

    override suspend fun categories(kind: MediaKind): List<Category> {
        val action = when (kind) {
            MediaKind.LIVE -> "get_live_categories"
            MediaKind.MOVIE -> "get_vod_categories"
            MediaKind.SERIES -> "get_series_categories"
        }
        return Http.stream(apiRequest(action)) { category ->
            val id = category["category_id"] ?: return@stream null
            val name = category["category_name"] ?: return@stream null
            Category(id, name.trim())
        }
    }

    override suspend fun items(kind: MediaKind): List<MediaItem> {
        val action = when (kind) {
            MediaKind.LIVE -> "get_live_streams"
            MediaKind.MOVIE -> "get_vod_streams"
            MediaKind.SERIES -> "get_series"
        }
        val idKey = if (kind == MediaKind.SERIES) "series_id" else "stream_id"
        val posterKey = if (kind == MediaKind.SERIES) "cover" else "stream_icon"
        return Http.stream(apiRequest(action)) { entry ->
            val rawId = entry[idKey] ?: return@stream null
            val name = entry["name"] ?: return@stream null
            // Recent panels list every category in `category_ids` and may leave `category_id` empty.
            val categories = (listOfNotNull(entry["category_id"]) + entry.list("category_ids")).distinct()
            MediaItem(
                id = "${provider.id}-${kind.key}-$rawId",
                kind = kind,
                name = name.trim(),
                posterUrl = entry.imageUrl(posterKey),
                categoryIds = categories,
                playbackRef = rawId,
                containerExtension = entry.meaningful("container_extension"),
                rating = (entry.double("rating") ?: entry.double("rating_5based"))?.takeIf { it > 0 },
                plot = entry.meaningful("plot"),
                year = (entry.meaningful("year") ?: entry.meaningful("releaseDate"))?.take(4),
                epgChannelId = entry.meaningful("epg_channel_id"),
            )
        }
    }

    /** `get_vod_streams` carries no summary: `get_vod_info` has it. */
    override suspend fun plot(item: MediaItem): String? {
        item.plot?.let { return it }
        if (item.kind != MediaKind.MOVIE) return null
        val info = api("get_vod_info", "vod_id" to item.playbackRef).obj()?.get("info").obj()
        return info?.let(::summary)
    }

    override suspend fun seriesDetail(item: MediaItem): SeriesDetail {
        val root = api("get_series_info", "series_id" to item.playbackRef).obj() ?: return SeriesDetail(item, emptyMap())
        val seriesPlot = root["info"].obj()?.let(::summary)
        val series = if (item.plot == null && seriesPlot != null) item.copy(plot = seriesPlot) else item
        // Many panels copy the series' (or a season's) summary into every episode: that's not the episode's.
        val shared = (listOfNotNull(seriesPlot, item.plot) + root["seasons"].objects().mapNotNull { it["overview"].meaningful() })
            .map(EpisodeText::normalized)
            .toSet()
        // Panels send `episodes` either as {"1": [...], "2": [...]} or as an array of season arrays.
        val groups: List<Pair<Int?, List<JsonObject>>> = when (val episodes = root["episodes"]) {
            is JsonObject -> episodes.map { (key, list) -> key.toIntOrNull() to list.objects() }
            else -> episodes.array().orEmpty().map { null to it.objects() }
        }
        val seasons = mutableMapOf<Int, MutableList<Episode>>()
        for ((key, list) in groups) {
            list.forEachIndexed { index, entry ->
                episode(entry, key, index, series.name, shared)?.let { seasons.getOrPut(it.season) { mutableListOf() } += it }
            }
        }
        return SeriesDetail(series, seasons.mapValues { (_, list) -> list.sortedBy { it.number } }.toSortedMap())
    }

    private fun episode(entry: JsonObject, seasonKey: Int?, index: Int, seriesName: String, shared: Set<String>): Episode? {
        val id = entry["id"].text() ?: return null
        val info = entry["info"].obj()
        // The episode's own `season` field is more reliable than the grouping key.
        val season = entry["season"].int() ?: seasonKey ?: 1
        val number = entry["episode_num"].int()?.takeIf { it > 0 } ?: (index + 1)
        val ownNames = listOfNotNull(info?.get("name").meaningful(), info?.get("title").meaningful())
        val title = EpisodeText.title(ownNames, entry["title"].text(), seriesName)
        val plot = listOf(info?.get("plot"), info?.get("overview"), info?.get("description"), entry["plot"])
            .mapNotNull { it.meaningful() }
            .firstOrNull { EpisodeText.normalized(it) !in shared }
        return Episode(
            id = id,
            title = title ?: "",
            season = season,
            number = number,
            plot = plot,
            posterUrl = info?.get("movie_image").imageUrl(),
            playbackRef = id,
            containerExtension = entry["container_extension"].meaningful(),
        )
    }

    override suspend fun streamUrl(item: MediaItem): String {
        val (path, extension) = when (item.kind) {
            // HLS when the account allows it, raw MPEG-TS otherwise.
            MediaKind.LIVE -> "live" to if (allowedOutputFormats.isEmpty() || "m3u8" in allowedOutputFormats) "m3u8" else "ts"
            MediaKind.MOVIE -> "movie" to (item.containerExtension ?: "mp4")
            MediaKind.SERIES -> throw IptvException("A series plays its episodes")
        }
        return mediaUrl(path, "${item.playbackRef}.$extension")
    }

    override suspend fun episodeUrl(episode: Episode): String =
        mediaUrl("series", "${episode.playbackRef}.${episode.containerExtension ?: "mp4"}")

    private fun mediaUrl(kind: String, file: String): String = baseUrl.newBuilder()
        .addPathSegment(kind)
        .addPathSegment(provider.username)
        .addPathSegment(provider.password)
        .addPathSegment(file)
        .build()
        .toString()

    /** Set once `get_simple_data_table` answers nothing: not asked again for this client. */
    @Volatile
    private var dayTableUnavailable = false

    /**
     * The next programmes (`get_short_epg`), and the day's table (`get_simple_data_table`, 6 h back to 24 h ahead) when the
     * panel has one: it often still lists the programme on now, which the short guide has dropped.
     */
    override suspend fun shortEpg(channel: MediaItem): List<EpgEntry> {
        val upcoming = listings("get_short_epg", "stream_id" to channel.playbackRef, "limit" to "10")
        if (dayTableUnavailable) return upcoming
        val table = attempt { listings("get_simple_data_table", "stream_id" to channel.playbackRef) }.getOrDefault(emptyList())
        if (table.isEmpty()) dayTableUnavailable = true
        val now = System.currentTimeMillis()
        val day = table.filter { it.endMillis > now - 6 * HOUR && it.startMillis < now + 24 * HOUR }
        return day.ifEmpty { upcoming }
    }

    private suspend fun listings(action: String, vararg extra: Pair<String, String>): List<EpgEntry> =
        api(action, *extra).obj()?.get("epg_listings").objects().mapNotNull { entry ->
            val start = entry["start_timestamp"].double() ?: return@mapNotNull null
            val end = entry["stop_timestamp"].double() ?: return@mapNotNull null
            EpgEntry(
                title = decoded(entry["title"].text()) ?: "—",
                startMillis = (start * 1000).toLong(),
                endMillis = (end * 1000).toLong(),
                description = decoded(entry["description"].text())?.takeIf { it.isNotBlank() },
            )
        }

    /** The panel's XMLTV guide (`xmltv.php`), streamed, matched to channels through their `epg_channel_id`. */
    override suspend fun fullGuide(channels: List<MediaItem>, now: Long): Guide? {
        val byGuideId = HashMap<String, MutableList<String>>()
        channels.forEach { channel -> channel.epgChannelId?.let { byGuideId.getOrPut(it.lowercase()) { ArrayList(1) } += channel.id } }
        if (byGuideId.isEmpty()) return emptyMap()
        val url = baseUrl.newBuilder()
            .addPathSegment("xmltv.php")
            .addQueryParameter("username", provider.username)
            .addQueryParameter("password", provider.password)
            .build()
        val request = Request.Builder().url(url).header("User-Agent", Http.USER_AGENT).build()
        return withContext(Dispatchers.IO) {
            Http.client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw IptvException("HTTP ${response.code}")
                val guide = HashMap<String, MutableList<EpgEntry>>()
                val handler = object : XmltvReader.Handler {
                    override fun wants(channel: String) = channel.lowercase() in byGuideId

                    override fun programme(channel: String, startMillis: Long, stopMillis: Long, title: String, description: String?) {
                        if (stopMillis <= now - 6 * HOUR || startMillis >= now + 36 * HOUR) return
                        val entry = EpgEntry(title, startMillis, stopMillis, description)
                        byGuideId[channel.lowercase()]?.forEach { guide.getOrPut(it) { ArrayList() } += entry }
                    }
                }
                try {
                    XmltvReader(response.body.charStream()).read(handler)
                } catch (error: IOException) {
                    if (guide.isEmpty()) throw error
                }
                guide.mapValues { (_, entries) -> entries.sortedBy { it.startMillis } }
            }
        }
    }

    private companion object {
        const val HOUR = 3_600_000L
    }

    private fun summary(info: JsonObject): String? = info["plot"].meaningful() ?: info["description"].meaningful()

    /** Guide titles and summaries are base64; some panels send them in clear. */
    private fun decoded(value: String?): String? {
        value ?: return null
        return try {
            val bytes = Base64.getDecoder().decode(value.trim())
            // Clear text that happens to be valid base64 ("News") decodes to bytes that aren't UTF-8.
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
                .toString()
        } catch (error: IllegalArgumentException) {
            value
        } catch (error: CharacterCodingException) {
            value
        }
    }
}
