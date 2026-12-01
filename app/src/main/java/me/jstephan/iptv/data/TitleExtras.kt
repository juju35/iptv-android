package me.jstephan.iptv.data

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import me.jstephan.iptv.model.MediaItem
import me.jstephan.iptv.model.MediaKind

/**
 * A film's or series' videos (trailers, teasers, clips…) and cast, for its detail screen, and the same for what a live channel
 * shows now: from TMDB with the key given in Settings; without one, a series' cast from TVmaze (no key, no videos).
 */
data class TitleExtras(
    val videos: List<TitleVideo> = emptyList(),
    val cast: List<CastMember> = emptyList(),
    val credits: Credits? = null,
    /** TMDB's summary and poster: shown for a live programme, whose guide often has neither. */
    val overview: String? = null,
    val posterUrl: String? = null,
) {
    val isEmpty get() = videos.isEmpty() && cast.isEmpty() && credits == null && overview == null
}

/** "Directed by …" (films) or "Created by …" (series), then the music; up to two names each. */
data class Credits(val series: Boolean, val makers: List<String>, val music: List<String>)

data class TitleVideo(
    /** The site's own id (YouTube or Vimeo). */
    val id: String,
    val name: String,
    /** TMDB's type: Trailer, Teaser, Clip, Featurette, Behind the Scenes, Bloopers… */
    val type: String,
    val site: String,
) {
    val isYouTube get() = site == "YouTube"

    val pageUrl get() = if (isYouTube) "https://www.youtube.com/watch?v=$id" else "https://vimeo.com/$id"

    val thumbnailUrl get() = if (isYouTube) "https://img.youtube.com/vi/$id/hqdefault.jpg" else null
}

data class CastMember(val id: String, val name: String, val role: String?, val photoUrl: String?)

object TitleExtrasLoader {
    private const val MAX_CAST = 15
    private const val MAX_VIDEOS = 12
    private const val MAX_NAMES = 2
    private val videoOrder = listOf("Trailer", "Teaser", "Clip", "Featurette", "Behind the Scenes", "Bloopers")
    private val programmePrefix = Regex("""(?iu)^(film|série|serie|téléfilm|telefilm|documentaire)\s*:\s*""")
    private val programmeSuffix = Regex("""\s*\([^)]*\)\s*$""")
    private val programmeEpisode = Regex("""(?iu)\s+[-–:]\s+(saison|season|épisode|episode|ép\.?|s\d).*$""")

    private val mutex = Mutex()
    private const val CACHE_SIZE = 200

    /** The last [CACHE_SIZE] pages' extras, least recently used out first. */
    private val cache = object : LinkedHashMap<String, TitleExtras>(CACHE_SIZE, LOAD_FACTOR, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, TitleExtras>?) = size > CACHE_SIZE
    }
    private const val LOAD_FACTOR = 0.75f

    private suspend fun cached(key: String) = mutex.withLock { cache[key] }

    private suspend fun remember(key: String, extras: TitleExtras) = mutex.withLock { cache[key] = extras }

    /** Forgets what was found, when the TMDB key changes. */
    suspend fun reset() = mutex.withLock { cache.clear() }

    suspend fun load(item: MediaItem): TitleExtras? {
        if (item.kind == MediaKind.LIVE) return null
        cached(item.id)?.let { return it }
        val (name, year) = MetadataText.searchName(item.name, item.year)
        if (name.isEmpty()) return null
        val series = item.kind == MediaKind.SERIES
        var extras = Tmdb.apiKey?.let { key ->
            attempt { Tmdb.titleId(series, name, year, key)?.let { fromTmdb(series, it, key) } }.getOrNull()
        } ?: TitleExtras()
        if (extras.cast.isEmpty() && series) extras = extras.copy(cast = castFromTvMaze(name, year))
        remember(item.id, extras)
        return extras
    }

    /** What a live channel shows now, by the guide's title: only a film or series of exactly that title. */
    suspend fun load(programme: String): TitleExtras? {
        val name = programmeName(programme)
        if (name.isEmpty()) return null
        val cacheKey = "programme|${MetadataText.key(name)}"
        cached(cacheKey)?.let { return it }
        val key = Tmdb.apiKey
        val extras = if (key != null) {
            attempt { Tmdb.programmeMatch(name, key)?.let { (id, series) -> fromTmdb(series, id, key) } }.getOrNull() ?: TitleExtras()
        } else {
            TitleExtras(cast = castFromTvMaze(name, null, exactly = true))
        }
        remember(cacheKey, extras)
        return extras
    }

    /** The guide's title without what isn't the programme's ("Film : Titre", "Titre (S2, ép. 3)", "Titre - Épisode 3"). */
    fun programmeName(title: String): String = title
        .replace(programmePrefix, "")
        .replace(programmeSuffix, "")
        .replace(programmeEpisode, "")
        .trim()

    private suspend fun fromTmdb(series: Boolean, id: Int, key: String): TitleExtras? {
        val language = Tmdb.language
        val query = mapOf(
            "append_to_response" to if (series) "videos,aggregate_credits" else "videos,credits",
            "include_video_language" to "$language,en,null",
        )
        val json = Tmdb.json("${if (series) "tv" else "movie"}/$id", key, query) ?: return null
        val credits = json[if (series) "aggregate_credits" else "credits"].obj()
        val crew = credits?.get("crew").objects()
        return TitleExtras(
            videos = videos(json["videos"].obj()?.get("results").objects(), language),
            cast = cast(credits?.get("cast").objects()).distinctBy { it.id },
            credits = credits(json, crew, series),
            overview = json["overview"].meaningful(),
            posterUrl = json["poster_path"].text()?.let { "https://image.tmdb.org/t/p/w342$it" },
        )
    }

    /** YouTube and Vimeo videos: trailers first, in the app's language first, the official ones first. */
    fun videos(results: List<JsonObject>, language: String): List<TitleVideo> = results
        .mapNotNull { video ->
            val key = video["key"].text() ?: return@mapNotNull null
            val site = video["site"].text()?.takeIf { it == "YouTube" || it == "Vimeo" } ?: return@mapNotNull null
            val type = video["type"].text().orEmpty()
            val typeRank = videoOrder.indexOf(type).takeIf { it >= 0 } ?: videoOrder.size
            val languageRank = if (video["iso_639_1"].text() == language) 0 else 1
            val officialRank = if ((video["official"] as? JsonPrimitive)?.booleanOrNull == true) 0 else 1
            TitleVideo(key, video["name"].text() ?: type, type, site) to Triple(typeRank, languageRank, officialRank)
        }
        .sortedWith(compareBy({ it.second.first }, { it.second.second }, { it.second.third }))
        .map { it.first }
        .distinctBy { it.id }
        .take(MAX_VIDEOS)

    /** The first fifteen, in the credits' order. */
    private fun cast(results: List<JsonObject>): List<CastMember> = results.take(MAX_CAST).mapNotNull { person ->
        val name = person["name"].text() ?: return@mapNotNull null
        // Films: `character`; series (aggregate credits): their roles.
        val role = person["character"].meaningful() ?: person["roles"].objects().firstOrNull()?.get("character").meaningful()
        CastMember(
            id = person["id"].text() ?: name,
            name = name,
            role = role,
            photoUrl = person["profile_path"].text()?.let { "https://image.tmdb.org/t/p/w185$it" },
        )
    }

    private fun credits(json: JsonObject, crew: List<JsonObject>, series: Boolean): Credits? {
        fun names(people: List<JsonObject>) = people.mapNotNull { it["name"].text() }.distinct().take(MAX_NAMES)
        fun jobs(person: JsonObject) = person["job"].text()?.let(::listOf) ?: person["jobs"].objects().mapNotNull { it["job"].text() }
        val makers = if (series) names(json["created_by"].objects()) else names(crew.filter { "Director" in jobs(it) })
        val music = names(crew.filter { "Original Music Composer" in jobs(it) })
        return Credits(series, makers, music).takeIf { makers.isNotEmpty() || music.isNotEmpty() }
    }

    /** [exactly]: only a show of exactly that name (a live programme), not the search's best guess. */
    private suspend fun castFromTvMaze(name: String, year: String?, exactly: Boolean = false): List<CastMember> = attempt {
        val id = TvMaze.showId(name, year, exactly) ?: return@attempt emptyList()
        MetadataCache.json("https://api.tvmaze.com/shows/$id/cast").objects().take(MAX_CAST).mapNotNull { entry ->
            val person = entry["person"].obj() ?: return@mapNotNull null
            val personName = person["name"].text() ?: return@mapNotNull null
            CastMember(
                id = person["id"].text() ?: personName,
                name = personName,
                role = entry["character"].obj()?.get("name").meaningful(),
                photoUrl = person["image"].obj()?.get("medium").text()?.replace("http://", "https://"),
            )
        }.distinctBy { it.id } // Someone playing two roles comes twice.
    }.getOrDefault(emptyList())
}
