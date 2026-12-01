package me.jstephan.iptv.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import me.jstephan.iptv.model.SeriesDetail
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.io.IOException

data class EpisodeInfo(val title: String?, val summary: String?)

/** Season → episode number → what a catalogue knows. */
typealias EpisodeCatalogue = Map<Int, Map<Int, EpisodeInfo>>

/**
 * Episode titles and summaries the panel left out: from TMDB in the app's language with a key, then from catalogues that need
 * none, the French iTunes Store (the series it sells) and TVmaze (English, most series). Only fills gaps; kept a week.
 */
object EpisodeMetadata {
    private const val LIFETIME_MILLIS = 7 * 24 * 3_600_000L
    private val seasonNumber = Regex("""(?i)(saison|season|staffel|temporada)\s*(\d{1,2})""")
    private val tags = Regex("<[^>]+>")

    suspend fun complete(detail: SeriesDetail): SeriesDetail {
        val episodes = detail.seasons.values.flatten()
        val missing = episodes.filter { it.title.isEmpty() || it.plot == null }
        if (missing.isEmpty()) return detail
        val (name, year) = MetadataText.searchName(detail.item.name, detail.item.year)
        if (name.isEmpty()) return detail
        val catalogue = catalogue(name, year, missing.mapTo(HashSet()) { it.season })
        if (catalogue.isEmpty()) return detail
        val seasons = detail.seasons.mapValues { (_, list) ->
            list.map { episode ->
                val info = catalogue[episode.season]?.get(episode.number) ?: return@map episode
                episode.copy(title = episode.title.ifEmpty { info.title.orEmpty() }, plot = episode.plot ?: info.summary)
            }
        }
        return detail.copy(seasons = seasons)
    }

    private suspend fun catalogue(name: String, year: String?, seasons: Set<Int>): EpisodeCatalogue {
        val key = Tmdb.apiKey
        // A key added later must not be hidden by what was found without it.
        val cacheKey = "${name.lowercase()}-${year.orEmpty()}${if (key == null) "" else "-tmdb-${Tmdb.language}"}"
        load(cacheKey)?.let { return it }
        var result: EpisodeCatalogue = emptyMap()
        if (key != null) result = merge(result, attempt { Tmdb.catalogue(name, year, seasons, key) }.getOrDefault(emptyMap()))
        if (isMissing(seasons, result)) result = merge(result, attempt { iTunes(name, seasons) }.getOrDefault(emptyMap()))
        if (isMissing(seasons, result)) result = merge(result, attempt { tvMaze(name, year) }.getOrDefault(emptyMap()))
        save(cacheKey, result)
        return result
    }

    private fun isMissing(seasons: Set<Int>, catalogue: EpisodeCatalogue) = seasons.any { season ->
        val episodes = catalogue[season].orEmpty()
        episodes.isEmpty() || episodes.values.any { it.title == null || it.summary == null }
    }

    /** What [other] knows that [catalogue] doesn't, nothing replaced. */
    internal fun merge(catalogue: EpisodeCatalogue, other: EpisodeCatalogue): EpisodeCatalogue {
        val result = catalogue.mapValues { it.value.toMutableMap() }.toMutableMap()
        for ((season, episodes) in other) {
            val target = result.getOrPut(season) { mutableMapOf() }
            for ((number, info) in episodes) {
                val known = target[number]
                target[number] = EpisodeInfo(known?.title ?: info.title, known?.summary ?: info.summary)
            }
        }
        return result
    }

    private suspend fun iTunes(name: String, seasons: Set<Int>): EpisodeCatalogue {
        val search = "https://itunes.apple.com/search".toHttpUrl().newBuilder()
            .addQueryParameter("term", name)
            .addQueryParameter("media", "tvShow")
            .addQueryParameter("entity", "tvSeason")
            .addQueryParameter("country", "fr")
            .addQueryParameter("lang", "fr_fr")
            .addQueryParameter("limit", "50")
            .build().toString()
        val wanted = MetadataText.key(name)
        val catalogue = HashMap<Int, Map<Int, EpisodeInfo>>()
        for (result in MetadataCache.json(search).obj()?.get("results").objects()) {
            val collection = result["collectionName"].text().orEmpty()
            val artist = MetadataText.key(result["artistName"].text().orEmpty())
            val matches = artist == wanted || MetadataText.key(collection).startsWith(wanted)
            val id = result["collectionId"].text()
            val season = seasonNumber.find(collection)?.groupValues?.get(2)?.toIntOrNull() ?: 1
            val wantedSeason = season in seasons && season !in catalogue
            if (!matches || id == null || !wantedSeason) continue
            val lookup = "https://itunes.apple.com/lookup".toHttpUrl().newBuilder()
                .addQueryParameter("id", id)
                .addQueryParameter("entity", "tvEpisode")
                .addQueryParameter("country", "fr")
                .addQueryParameter("lang", "fr_fr")
                .addQueryParameter("limit", "200")
                .build().toString()
            val episodes = MetadataCache.json(lookup).obj()?.get("results").objects()
                .filter { it["kind"].text() == "tv-episode" }
                .mapNotNull { track ->
                    val number = track["trackNumber"].int() ?: return@mapNotNull null
                    val summary = track["longDescription"].meaningful() ?: track["description"].meaningful()
                    number to EpisodeInfo(MetadataText.meaningfulTitle(track["trackName"].text()), summary)
                }.toMap()
            if (episodes.isNotEmpty()) catalogue[season] = episodes
        }
        return catalogue
    }

    private suspend fun tvMaze(name: String, year: String?): EpisodeCatalogue {
        val id = TvMaze.showId(name, year) ?: return emptyMap()
        val catalogue = HashMap<Int, MutableMap<Int, EpisodeInfo>>()
        for (episode in MetadataCache.json("https://api.tvmaze.com/shows/$id/episodes").objects()) {
            val season = episode["season"].int() ?: continue
            val number = episode["number"].int() ?: continue
            val summary = PanelText.meaningful(episode["summary"].text()?.let(::plainText))
            catalogue.getOrPut(season) { HashMap() }[number] = EpisodeInfo(MetadataText.meaningfulTitle(episode["name"].text()), summary)
        }
        return catalogue
    }

    /** TVmaze summaries are HTML ("<p>…</p>"). */
    fun plainText(html: String) = XmltvReader.decodeEntities(html.replace(tags, "")).trim()

    private suspend fun load(key: String): EpisodeCatalogue? = withContext(Dispatchers.IO) {
        val file = MetadataCache.derivedFile(key)
            ?.takeIf { it.exists() && System.currentTimeMillis() - it.lastModified() < LIFETIME_MILLIS }
            ?: return@withContext null
        val json = runCatching { Json.parseToJsonElement(file.readText()) }.getOrNull().obj() ?: return@withContext null
        json.mapNotNull { (season, episodes) ->
            val number = season.toIntOrNull() ?: return@mapNotNull null
            number to episodes.obj().orEmpty().mapNotNull { (episode, info) ->
                val value = info.obj() ?: return@mapNotNull null
                episode.toIntOrNull()?.let { it to EpisodeInfo(value["t"].text(), value["s"].text()) }
            }.toMap()
        }.toMap()
    }

    private suspend fun save(key: String, catalogue: EpisodeCatalogue) = withContext(Dispatchers.IO) {
        val file = MetadataCache.derivedFile(key) ?: return@withContext
        val json = JsonObject(
            catalogue.map { (season, episodes) ->
                season.toString() to JsonObject(
                    episodes.map { (number, info) ->
                        number.toString() to JsonObject(
                            listOfNotNull(
                                info.title?.let { "t" to JsonPrimitive(it) },
                                info.summary?.let { "s" to JsonPrimitive(it) },
                            ).toMap(),
                        )
                    }.toMap(),
                )
            }.toMap(),
        )
        try {
            file.parentFile?.mkdirs()
            file.writeText(json.toString())
        } catch (error: IOException) {
            // Asked again next time.
        }
    }
}

/** TVmaze: series' casts and episodes, without a key. */
object TvMaze {
    /** The first show of that name (exactly, when [exactly]), of that year when known. */
    suspend fun showId(name: String, year: String?, exactly: Boolean = false): Int? {
        val url = "https://api.tvmaze.com/search/shows".toHttpUrl().newBuilder().addQueryParameter("q", name).build().toString()
        var shows = MetadataCache.json(url).objects().mapNotNull { it["show"].obj() }
        if (exactly) shows = shows.filter { MetadataText.key(it["name"].text().orEmpty()) == MetadataText.key(name) }
        val show = shows.firstOrNull { year != null && it["premiered"].text()?.startsWith(year) == true } ?: shows.firstOrNull()
        return show?.get("id").int()
    }
}
