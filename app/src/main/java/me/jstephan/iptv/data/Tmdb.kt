package me.jstephan.iptv.data

import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.text.Normalizer
import java.util.Locale

/** The Movie Database, with the key given in Settings: a v3 API key (sent as `api_key`) or a v4 read token (as a bearer). */
object Tmdb {
    @Volatile
    var apiKey: String? = null

    /** The app's language for TMDB ("fr", "de"…). */
    val language: String get() = Locale.getDefault().language.ifEmpty { "en" }

    /** A v4 token is a JWT ("eyJ…"); a v3 key goes in the query. */
    private fun bearer(key: String) = key.takeIf { it.startsWith("eyJ") }

    fun endpoint(path: String, key: String, query: Map<String, String> = emptyMap()): String =
        "https://api.themoviedb.org/3/$path".toHttpUrl().newBuilder().apply {
            (query + ("language" to language)).forEach { (name, value) -> addQueryParameter(name, value) }
            if (bearer(key) == null) addQueryParameter("api_key", key)
        }.build().toString()

    suspend fun json(path: String, key: String, query: Map<String, String> = emptyMap()): JsonObject? =
        MetadataCache.json(endpoint(path, key, query), bearer(key)).obj()

    /** Whether the key is accepted, for Settings. */
    suspend fun check(key: String): Boolean = json("configuration", key) != null

    /** The series (or film) of that name, of that year when known; the panel's year is sometimes the season's. */
    suspend fun titleId(series: Boolean, name: String, year: String?, key: String): Int? {
        val path = if (series) "search/tv" else "search/movie"
        val yearKey = if (series) "first_air_date_year" else "year"
        var results = json(path, key, mapOf("query" to name) + listOfNotNull(year?.let { yearKey to it })).resultList()
        if (results.isEmpty() && year != null) results = json(path, key, mapOf("query" to name)).resultList()
        val wanted = MetadataText.key(name)
        val exact = results.firstOrNull { result -> names(result).any { MetadataText.key(it) == wanted } }
        return (exact ?: results.firstOrNull())?.get("id").int()
    }

    /** A programme on a live channel: only a film or series of exactly that title (else another one's cast would show). */
    suspend fun programmeMatch(title: String, key: String): Pair<Int, Boolean>? {
        val wanted = MetadataText.key(title)
        return json("search/multi", key, mapOf("query" to title)).resultList().firstNotNullOfOrNull { result ->
            val type = result["media_type"].text()
            val id = result["id"].int()
            val isTitle = type == "movie" || type == "tv"
            if (isTitle && id != null && names(result).any { MetadataText.key(it) == wanted }) {
                id to (type == "tv")
            } else {
                null
            }
        }
    }

    /** Season → episode → title and summary. */
    suspend fun catalogue(name: String, year: String?, seasons: Set<Int>, key: String): EpisodeCatalogue {
        val id = titleId(series = true, name = name, year = year, key = key) ?: return emptyMap()
        return seasons.sorted().associateWith { season ->
            json("tv/$id/season/$season", key)?.get("episodes").objects().mapNotNull { episode ->
                val number = episode["episode_number"].int() ?: return@mapNotNull null
                number to EpisodeInfo(MetadataText.meaningfulTitle(episode["name"].text()), episode["overview"].meaningful())
            }.toMap()
        }.filterValues { it.isNotEmpty() }
    }

    private fun JsonObject?.resultList() = this?.get("results").objects()

    private fun names(result: JsonObject) = listOf("name", "original_name", "title", "original_title").mapNotNull { result[it].text() }
}

/** Comparing and cleaning titles across catalogues. */
object MetadataText {
    private val diacritics = Regex("""\p{Mn}+""")
    private val genericEpisode = Regex("""(?iu)^[ée]pisode\s*\d+$""")
    private val leadingTag = Regex("""^\s*[|\[(]?\s*[A-Za-z]{2,3}\s*[|\])\:-]+\s*""")
    private val trailingYear = Regex("""\s*[(\[]\s*(\d{4})\s*[)\]]\s*$""")
    private val releaseTags = Regex("""(?i)\s*[(\[](multi|vostfr|vf|vo|4k|uhd|hd)[)\]]""")

    /** Letters and digits only, lowercased, without accents. */
    fun key(text: String): String = Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD)
        .replace(diacritics, "")
        .filter(Char::isLetterOrDigit)

    /** A real title, not "Episode 3" / "Épisode 3". */
    fun meaningfulTitle(title: String?): String? = PanelText.meaningful(title)?.takeUnless { genericEpisode.matches(it) }

    /** "|FR| Perdus dans l'espace (2018)" → ("Perdus dans l'espace", "2018"). */
    fun searchName(raw: String, year: String?): Pair<String, String?> {
        var name = raw.replace(leadingTag, "")
        var found = year?.let { Regex("""\d{4}""").find(it)?.value }
        trailingYear.find(name)?.let { match ->
            found = found ?: match.groupValues[1]
            name = name.removeRange(match.range)
        }
        return name.replace(releaseTags, "").trim() to found
    }
}
