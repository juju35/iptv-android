package me.jstephan.iptv.data

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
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
import java.util.TimeZone
import kotlin.math.ceil

/** Stalker / Ministra middleware client (`portal.php` or `server/load.php`, MAC-address authentication). */
class StalkerClient(private val provider: Provider) : IptvClient, AccountSource {
    @Volatile
    private var token: String? = null
    private val authLock = Mutex()

    private val baseUrl: HttpUrl
        get() = provider.serverUrl.trim().trimEnd('/').toHttpUrlOrNull() ?: throw IptvException("Invalid portal URL")

    /** Accepts `http://host`, `http://host/c`, `http://host/stalker_portal` or the full `…/portal.php` address. */
    private val portalUrl: HttpUrl
        get() {
            val base = baseUrl
            val path = base.encodedPath.trimEnd('/')
            return when {
                path.endsWith("portal.php") || path.endsWith("load.php") -> base
                "stalker_portal" in path -> base.newBuilder().addPathSegments("server/load.php").build()
                path.endsWith("/c") -> base.newBuilder().encodedPath("${path.removeSuffix("/c")}/portal.php").build()
                else -> base.newBuilder().addPathSegment("portal.php").build()
            }
        }

    private fun request(type: String, action: String, vararg extra: Pair<String, String>): Request {
        val url = portalUrl.newBuilder()
            .addQueryParameter("type", type)
            .addQueryParameter("action", action)
            .apply { extra.forEach { (name, value) -> addQueryParameter(name, value) } }
            .addQueryParameter("JsHttpRequest", "1-xml")
            .build()
        return Request.Builder()
            .url(url)
            .header("Cookie", "mac=${provider.macAddress.uppercase()}; stb_lang=en; timezone=${TimeZone.getDefault().id}")
            .header("User-Agent", STB_USER_AGENT)
            .header("X-User-Agent", "Model: MAG250; Link: WiFi")
            .apply { token?.let { header("Authorization", "Bearer $it") } }
            .build()
    }

    private suspend fun call(type: String, action: String, vararg extra: Pair<String, String>): JsonElement? =
        Http.json(request(type, action, *extra)).obj()?.get("js")

    /** A portal call, signed in again once when the token has expired or another session took the MAC's. */
    private suspend fun js(type: String, action: String, vararg extra: Pair<String, String>): JsonElement? =
        signedIn(retryIf = { false }) { call(type, action, *extra) }

    /**
     * [block], and once more after a new handshake when the portal refuses it (an error, or an answer that isn't JSON:
     * "Authorization failed") or when [retryIf] finds the answer suspicious. Calls made at once share a single handshake.
     */
    private suspend fun <T> signedIn(retryIf: (T) -> Boolean, block: suspend () -> T): T {
        val used = token
        try {
            val result = block()
            if (!retryIf(result)) return result
        } catch (expected: IptvException) {
            // Refused: signed in again below.
        }
        authLock.withLock { if (token == used) authenticate() }
        return block()
    }

    override suspend fun authenticate() {
        val handshake = call("stb", "handshake", "token" to "").obj()
        token = handshake?.get("token").text()?.takeIf { it.isNotEmpty() }
            ?: throw IptvException("Handshake rejected: check the MAC address")
        // get_profile completes the login; some portals require it before any content call.
        attempt { call("stb", "get_profile") }
    }

    /** The end date from the account's info or the box's profile, under whichever name the portal uses. */
    override suspend fun accountInfo(): AccountInfo {
        ensureToken()
        for ((type, action) in listOf("account_info" to "get_main_info", "stb" to "get_profile")) {
            val info = attempt { js(type, action).obj() }.getOrNull() ?: continue
            for (key in EXPIRY_KEYS) {
                val value = info[key].text() ?: continue
                if ("unlimited" in value.lowercase()) return AccountInfo(isUnlimited = true)
                // `phone` only counts when it really holds a date.
                AccountInfo.date(value)?.let { return AccountInfo(expiresAtMillis = it) }
            }
        }
        return AccountInfo()
    }

    private suspend fun ensureToken() {
        if (token == null) authenticate()
    }

    /** The MAG box watchdog: without it, many portals end the stream after a minute or so. */
    override suspend fun keepAlive() {
        attempt { js("watchdog", "get_events", "init" to "0", "cur_play_type" to "1", "event_active_id" to "0") }
    }

    override val streamHeaders: Map<String, String> get() = mapOf("User-Agent" to STB_USER_AGENT)

    override suspend fun categories(kind: MediaKind): List<Category> {
        ensureToken()
        val (type, action) = when (kind) {
            MediaKind.LIVE -> "itv" to "get_genres"
            MediaKind.MOVIE -> "vod" to "get_categories"
            MediaKind.SERIES -> "series" to "get_categories"
        }
        return js(type, action).objects().mapNotNull { genre ->
            val id = genre["id"].text() ?: return@mapNotNull null
            val name = genre["title"].text() ?: return@mapNotNull null
            // "All" is every channel together: the app has its own.
            Category(id, name).takeUnless { id == "*" }
        }
    }

    override suspend fun items(kind: MediaKind): List<MediaItem> {
        ensureToken()
        return if (kind == MediaKind.LIVE) channels() else vodItems(kind)
    }

    /** Every channel at once (thousands), streamed; an empty list is an expired token's answer: signed in again once. */
    private suspend fun channels(): List<MediaItem> = signedIn(retryIf = { it.isEmpty() }) {
        Http.stream(request("itv", "get_all_channels"), listOf("js", "data")) { channel ->
            val id = channel["id"] ?: return@stream null
            val name = channel["name"] ?: return@stream null
            val cmd = channel["cmd"] ?: return@stream null
            MediaItem(
                id = "${provider.id}-live-$id",
                kind = MediaKind.LIVE,
                name = name.trim(),
                posterUrl = baseUrl.absolute(channel.meaningful("logo")),
                categoryIds = listOfNotNull(channel["tv_genre_id"]),
                playbackRef = cmd,
            )
        }
    }

    private suspend fun vodItems(kind: MediaKind): List<MediaItem> {
        val type = if (kind == MediaKind.MOVIE) "vod" else "series"
        return pages { page -> js(type, "get_ordered_list", "p" to page.toString(), "sortby" to "added") }.mapNotNull { vod ->
            val id = vod["id"].text() ?: return@mapNotNull null
            val name = vod["name"].text() ?: return@mapNotNull null
            MediaItem(
                id = "${provider.id}-${kind.key}-$id",
                kind = kind,
                name = name.trim(),
                posterUrl = baseUrl.absolute(vod["screenshot_uri"].meaningful()),
                categoryIds = listOfNotNull(vod["category_id"].text()),
                playbackRef = vod["cmd"].text() ?: "/media/$id.mpg",
                rating = vod["rating_imdb"].double()?.takeIf { it > 0 },
                plot = vod["description"].meaningful(),
                year = vod["year"].meaningful()?.take(4),
            )
        }
    }

    /**
     * Ministra: `movie_id=<series>&season_id=0` lists the seasons, `season_id=<season>` its episodes. Episodes listed inline in
     * the season (`series: [1, 2, …]`) play through the season's cmd.
     */
    override suspend fun seriesDetail(item: MediaItem): SeriesDetail {
        ensureToken()
        val seriesId = item.id.substringAfterLast("-series-")
        val seasonEntries = orderedList(seriesId, "0").filter { entry ->
            val id = entry["id"].text() ?: return@filter false
            id != seriesId && (entry["is_season"].flag() || id.startsWith("${seriesId.substringBefore(':')}:"))
        }
        val seasons = sortedMapOf<Int, List<Episode>>()
        seasonEntries.forEachIndexed { index, entry ->
            val seasonId = entry["id"].text() ?: return@forEachIndexed
            val season = entry["season_number"].int() ?: seasonId.substringAfterLast(':').toIntOrNull() ?: (index + 1)
            seasons[season] = episodes(entry, seriesId, seasonId, season, item.name).sortedBy { it.number }
        }
        return SeriesDetail(item, seasons.filterValues { it.isNotEmpty() })
    }

    private suspend fun episodes(season: JsonObject, seriesId: String, seasonId: String, number: Int, seriesName: String): List<Episode> {
        val poster = baseUrl.absolute(season["screenshot_uri"].meaningful())
        val inline = season["series"].array().orEmpty().mapNotNull { it.int() }
        val seasonCmd = season["cmd"].text()
        if (inline.isNotEmpty() && !seasonCmd.isNullOrEmpty()) {
            return inline.map { episode ->
                Episode(
                    id = "$seasonId-$episode",
                    title = "",
                    season = number,
                    number = episode,
                    posterUrl = poster,
                    playbackRef = "$seasonCmd$EPISODE_SEPARATOR$episode",
                )
            }
        }
        return orderedList(seriesId, seasonId).mapIndexedNotNull { index, entry ->
            val id = entry["id"].text()?.takeIf { it != seasonId } ?: return@mapIndexedNotNull null
            val cmd = entry["cmd"].text()?.takeIf { it.isNotEmpty() } ?: return@mapIndexedNotNull null
            val name = entry["name"].text()
            Episode(
                id = id,
                title = EpisodeText.title(emptyList(), name, seriesName).orEmpty(),
                season = number,
                number = entry["series_number"].int() ?: (index + 1),
                plot = entry["description"].meaningful(),
                posterUrl = baseUrl.absolute(entry["screenshot_uri"].meaningful()) ?: poster,
                playbackRef = cmd,
            )
        }
    }

    private suspend fun orderedList(movieId: String, seasonId: String): List<JsonObject> = pages { page ->
        js("series", "get_ordered_list", "movie_id" to movieId, "season_id" to seasonId, "episode_id" to "0", "p" to page.toString())
    }

    override suspend fun streamUrl(item: MediaItem): String = link(if (item.kind == MediaKind.LIVE) "itv" else "vod", item.playbackRef)

    override suspend fun episodeUrl(episode: Episode): String = link("vod", episode.playbackRef)

    /** `create_link` answers "ffmpeg http://…" or "auto http://…": the address in it is the stream. */
    private suspend fun link(type: String, playbackRef: String): String {
        ensureToken()
        val cmd = playbackRef.substringBefore(EPISODE_SEPARATOR)
        val episode = playbackRef.substringAfter(EPISODE_SEPARATOR, "").takeIf { it.isNotEmpty() }
        val answer = if (episode == null) {
            js(type, "create_link", "cmd" to cmd)
        } else {
            js(type, "create_link", "cmd" to cmd, "series" to episode)
        }
        val raw = answer.obj()?.get("cmd").text()
            ?: throw IptvException("The portal gave no stream link")
        val address = raw.split(' ').firstOrNull { it.startsWith("http") } ?: throw IptvException("Unexpected stream link: $raw")
        return baseUrl.hosting(address)
    }

    /** Some portals answer `localhost` in their links: the portal's own host is meant. */
    override suspend fun shortEpg(channel: MediaItem): List<EpgEntry> {
        ensureToken()
        val channelId = channel.id.substringAfterLast("-live-")
        val answer = js("itv", "get_short_epg", "ch_id" to channelId, "size" to "10")
        val programmes = answer.array()?.let { answer.objects() } ?: answer.obj()?.get("data").objects()
        return programmes.mapNotNull { programme ->
            val start = (programme["start_timestamp"] ?: programme["time"]).double() ?: return@mapNotNull null
            val end = (programme["stop_timestamp"] ?: programme["time_to"]).double() ?: return@mapNotNull null
            EpgEntry(
                title = programme["name"].meaningful() ?: "—",
                startMillis = (start * 1000).toLong(),
                endMillis = (end * 1000).toLong(),
                description = programme["descr"].meaningful(),
            )
        }
    }

    private companion object {
        /**
         * Follows `get_ordered_list` pagination (portals return ~14 entries a page): the first page gives the total, the others
         * come [PAGE_REQUESTS] at a time, in order, [MAX_PAGES] at most.
         */
        private suspend fun pages(fetch: suspend (Int) -> JsonElement?): List<JsonObject> = coroutineScope {
            val first = attempt { fetch(1) }.getOrNull().obj() ?: return@coroutineScope emptyList()
            val data = first["data"].objects()
            if (data.isEmpty()) return@coroutineScope emptyList()
            val total = first["total_items"].int() ?: data.size
            val pageCount = minOf(MAX_PAGES, maxOf(1, ceil(total.toDouble() / data.size).toInt()))
            val gate = Semaphore(PAGE_REQUESTS)
            val rest = (2..pageCount).map { page ->
                async { gate.withPermit { attempt { fetch(page) }.getOrNull().obj()?.get("data").objects() } }
            }
            data + rest.awaitAll().flatten()
        }

        val EXPIRY_KEYS = listOf(
            "end_date",
            "expire_billing_date",
            "tariff_expired_date",
            "expire_date",
            "exp_date",
            "expiry_date",
            "phone",
        )
        const val STB_USER_AGENT =
            "Mozilla/5.0 (QtEmbedded; U; Linux; C) AppleWebKit/533.3 (KHTML, like Gecko) MAG200 stbapp ver: 2 rev: 250 Safari/533.3"
        const val EPISODE_SEPARATOR = "|episode="
        const val MAX_PAGES = 400
        const val PAGE_REQUESTS = 4
    }
}

/** [path] (a logo, a cover) against the portal, unless already absolute. */
private fun HttpUrl.absolute(path: String?): String? {
    path ?: return null
    if (path.startsWith("http://") || path.startsWith("https://")) return path
    return resolve(path)?.toString()
}

/** A stream link the portal gave on localhost: the same on the portal's host. */
private fun HttpUrl.hosting(address: String): String {
    val url = address.toHttpUrlOrNull() ?: return address
    if (url.host != "localhost" && url.host != "127.0.0.1") return address
    return url.newBuilder().host(host).port(port).build().toString()
}
