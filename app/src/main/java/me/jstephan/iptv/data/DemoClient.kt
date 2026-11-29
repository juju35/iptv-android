package me.jstephan.iptv.data

import me.jstephan.iptv.model.Category
import me.jstephan.iptv.model.EpgEntry
import me.jstephan.iptv.model.Episode
import me.jstephan.iptv.model.IptvException
import me.jstephan.iptv.model.MediaItem
import me.jstephan.iptv.model.MediaKind
import me.jstephan.iptv.model.Provider
import me.jstephan.iptv.model.SeriesDetail

/** Made-up catalogue for the demo mode (screenshots): no network, no real titles, no personal data. */
class DemoClient(private val provider: Provider) : IptvClient {
    private val categories = mapOf(
        MediaKind.LIVE to listOf(Category("news", "News"), Category("sport", "Sport"), Category("kids", "Kids")),
        MediaKind.MOVIE to listOf(Category("action", "Action"), Category("drama", "Drama"), Category("comedy", "Comedy")),
        MediaKind.SERIES to listOf(Category("scifi", "Sci-Fi"), Category("crime", "Crime")),
    )

    private val titles = mapOf(
        MediaKind.LIVE to listOf(
            "Northwind News" to "news", "Harbour 24" to "news", "Stadium One" to "sport", "Velocity Sport" to "sport",
            "Pebble Kids" to "kids", "Lantern TV" to "kids",
        ),
        MediaKind.MOVIE to listOf(
            "The Copper Horizon" to "action", "Last Train to Avalon" to "action", "Glass Orchard" to "drama",
            "Winter of Lanterns" to "drama", "Paper Moons" to "comedy", "The Borrowed Summer" to "comedy",
        ),
        MediaKind.SERIES to listOf(
            "Starfall Station" to "scifi", "The Quiet Frontier" to "scifi", "Harbour Lights" to "crime", "Ninth Precinct" to "crime",
        ),
    )

    override suspend fun authenticate() = Unit

    override suspend fun categories(kind: MediaKind): List<Category> = categories[kind].orEmpty()

    override suspend fun items(kind: MediaKind): List<MediaItem> = titles[kind].orEmpty().mapIndexed { index, (name, category) ->
        MediaItem(
            id = "${provider.id}-${kind.key}-$index",
            kind = kind,
            name = name,
            categoryIds = listOf(category),
            playbackRef = index.toString(),
            rating = 6.0 + (index * 7 % 30) / 10.0,
            plot = if (kind == MediaKind.LIVE) null else "A made-up story for the demo mode, with no real title or person in it.",
            year = if (kind == MediaKind.LIVE) null else (2018 + index).toString(),
        )
    }

    override suspend fun seriesDetail(item: MediaItem): SeriesDetail = SeriesDetail(
        item,
        (1..2).associateWith { season ->
            (1..6).map { number ->
                Episode(
                    id = "${item.id}-$season-$number",
                    title = "Chapter $number",
                    season = season,
                    number = number,
                    plot = "Episode $number of season $season.",
                    playbackRef = "$season-$number",
                )
            }
        },
    )

    override suspend fun shortEpg(channel: MediaItem): List<EpgEntry> {
        val hour = 3_600_000L
        val start = System.currentTimeMillis() / hour * hour
        return listOf("Morning Edition", "The Long Interview", "Weather & Traffic").mapIndexed { index, title ->
            EpgEntry(title, start + index * hour, start + (index + 1) * hour, "A made-up programme.")
        }
    }

    override suspend fun streamUrl(item: MediaItem): String = throw IptvException("The demo mode has no streams")

    override suspend fun episodeUrl(episode: Episode): String = throw IptvException("The demo mode has no streams")
}
