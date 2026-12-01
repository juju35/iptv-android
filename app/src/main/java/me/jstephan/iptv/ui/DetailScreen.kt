package me.jstephan.iptv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.jstephan.iptv.AppViewModel
import me.jstephan.iptv.R
import me.jstephan.iptv.data.EpisodeMetadata
import me.jstephan.iptv.data.PlaybackProgress
import me.jstephan.iptv.data.ProgressStore
import me.jstephan.iptv.data.attempt
import me.jstephan.iptv.data.toggledInMyList
import me.jstephan.iptv.episodeLabel
import me.jstephan.iptv.model.Episode
import me.jstephan.iptv.model.MediaItem
import me.jstephan.iptv.model.MediaKind
import me.jstephan.iptv.model.SeriesDetail

/** A film's, series' or channel's page: artwork edge to edge, Play, the summary, and a series' seasons and episodes. */
@Composable
fun DetailScreen(model: AppViewModel, item: MediaItem) {
    val layout = LocalAppLayout.current
    val client = model.client
    val plot by produceState(item.plot, item.id) { if (value == null && client != null) value = attempt { client.plot(item) }.getOrNull() }
    val series by produceState<SeriesDetail?>(null, item.id) {
        if (item.kind != MediaKind.SERIES || client == null) return@produceState
        val detail = attempt { client.seriesDetail(item) }.getOrNull() ?: return@produceState
        value = detail
        // Titles and summaries the panel left out, from the catalogues, once the panel's episodes show.
        if (!model.isDemo) value = attempt { EpisodeMetadata.complete(detail) }.getOrDefault(detail)
    }
    val extras = rememberExtras(model, item)
    var season by remember(series?.seasons?.keys) { mutableStateOf(series?.seasons?.keys?.firstOrNull()) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
        item(key = "hero") { Hero(item, onBack = { model.back() }) }
        item(key = "info") {
            Column(
                Modifier.padding(horizontal = layout.gutter).widthIn(max = 760.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Facts(item)
                PlayButton(item, series, model)
                val organize by model.settings.organize.collectAsState()
                MyListButton(item.id in organize.myList, onToggle = { model.settings.updateOrganize { it.toggledInMyList(item.id) } })
                (series?.item?.plot ?: plot ?: extras?.overview)?.let {
                    Text(it, color = Palette.TextDim, style = MaterialTheme.typography.bodyMedium)
                }
                CreditsLine(extras?.credits)
            }
        }
        extras?.let {
            item(key = "videos") { VideosRow(it.videos, layout.gutter) }
            item(key = "cast") { CastRow(it.cast, layout.gutter) }
        }
        if (item.kind == MediaKind.SERIES) {
            val detail = series
            if (detail == null) {
                item(key = "loading") { Box(Modifier.fillMaxWidth().padding(32.dp), Alignment.Center) { CircularProgressIndicator() } }
            } else {
                item(key = "seasons") { SeasonChips(detail.seasons.keys.toList(), season) { season = it } }
                val episodes = detail.seasons.values.flatten()
                items(detail.seasons[season].orEmpty().distinctBy { it.id }, key = { it.id }) { episode ->
                    val progress = model.progress[PlaybackProgress.episodeKey(item, episode.id)]
                    EpisodeRow(episode, progress) { model.play(item, episode, episodes) }
                }
            }
        }
    }
}

@Composable
private fun Hero(item: MediaItem, onBack: () -> Unit) {
    val layout = LocalAppLayout.current
    Box(Modifier.fillMaxWidth().aspectRatio(if (layout.width == WidthClass.COMPACT) 1.3f else 2.6f)) {
        Artwork(item.posterUrl, item.name, Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.4f to Color.Transparent, 1f to Palette.Background)))
        if (!layout.isTv) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.padding(8.dp).background(Palette.Background.copy(alpha = 0.55f), RoundedCornerShape(24.dp)),
            ) {
                Icon(painterResource(R.drawable.ic_back), contentDescription = stringResource(R.string.back))
            }
        }
        Text(
            item.name.uppercase(),
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.ExtraBold,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.BottomStart).padding(horizontal = layout.gutter, vertical = 16.dp),
        )
    }
}

@Composable
private fun Facts(item: MediaItem) {
    val facts = listOfNotNull(
        item.year,
        item.rating?.let { "★ %.1f".format(it) },
    )
    if (facts.isNotEmpty()) Text(facts.joinToString("   "), color = Palette.TextDim, style = MaterialTheme.typography.bodyMedium)
}

/**
 * Play, or Resume where it was left (with "From the beginning" beside it). A series resumes its latest episode in progress,
 * else plays the one after the last watched, else the first.
 */
@Composable
private fun PlayButton(item: MediaItem, series: SeriesDetail?, model: AppViewModel) {
    val episodes = series?.seasons?.values?.flatten().orEmpty()
    if (item.kind == MediaKind.SERIES && episodes.isEmpty()) return
    val target = if (item.kind == MediaKind.SERIES) nextEpisode(item, episodes, model.progress) else null
    val key = target?.let { PlaybackProgress.episodeKey(item, it.id) } ?: PlaybackProgress.movieKey(item)
    val progress = model.progress[key]?.takeIf { it.isResumable && it.positionMillis > ProgressStore.MIN_RESUME_MILLIS }
    val play = { fromStart: Boolean ->
        if (target != null) model.play(item, target, episodes, fromStart) else model.play(item, fromStart = fromStart)
    }
    val minutesLeft = progress?.let { ((it.durationMillis - it.positionMillis) / 60_000).toInt().coerceAtLeast(1) }
    val label = listOfNotNull(
        stringResource(if (progress != null) R.string.resume else R.string.play),
        target?.let { LocalContext.current.episodeLabel(it) },
        minutesLeft?.let { stringResource(R.string.minutes_left, it) },
    ).joinToString(" · ")
    Button(
        onClick = { play(false) },
        colors = ButtonDefaults.buttonColors(containerColor = Palette.Text, contentColor = Palette.Background),
        modifier = Modifier.fillMaxWidth().height(52.dp),
    ) {
        Icon(painterResource(R.drawable.ic_play), contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(10.dp))
        Text(label, fontWeight = FontWeight.Bold)
    }
    if (progress != null) {
        LinearProgressIndicator(progress = { progress.fraction }, modifier = Modifier.fillMaxWidth())
        OutlinedButton(onClick = { play(true) }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.from_start)) }
    }
}

/** The episode in progress watched last, else the one after the last finished, else the first. */
private fun nextEpisode(series: MediaItem, episodes: List<Episode>, progress: Map<String, PlaybackProgress>): Episode {
    val entries = episodes.mapNotNull { episode -> progress[PlaybackProgress.episodeKey(series, episode.id)]?.let { episode to it } }
    entries.filter { it.second.isResumable && it.second.positionMillis > ProgressStore.MIN_RESUME_MILLIS }
        .maxByOrNull { it.second.updatedAtMillis }
        ?.let { return it.first }
    val lastWatched = entries.filter { it.second.isFinished }.maxByOrNull { it.second.updatedAtMillis }?.first
    val index = lastWatched?.let { episodes.indexOf(it) + 1 } ?: 0
    return episodes.getOrNull(index) ?: episodes.first()
}

@Composable
private fun SeasonChips(seasons: List<Int>, selected: Int?, onSelect: (Int) -> Unit) {
    val layout = LocalAppLayout.current
    LazyRow(
        contentPadding = PaddingValues(horizontal = layout.gutter, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(seasons, key = { it }) { number ->
            FilterChip(
                selected = number == selected,
                onClick = { onSelect(number) },
                label = { Text(stringResource(R.string.season, number)) },
            )
        }
    }
}

@Composable
private fun EpisodeRow(episode: Episode, progress: PlaybackProgress?, onClick: () -> Unit) {
    val layout = LocalAppLayout.current
    Row(
        Modifier
            .padding(horizontal = layout.gutter - 8.dp, vertical = 4.dp)
            .widthIn(max = 760.dp)
            .fillMaxWidth()
            .focusLift(RoundedCornerShape(14.dp), onClick)
            .padding(8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(128.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(10.dp)).background(Palette.Surface)) {
            Artwork(episode.posterUrl, episodeTitle(episode), Modifier.fillMaxSize())
            if (progress != null && !progress.isFinished) {
                LinearProgressIndicator(
                    progress = { progress.fraction },
                    modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp),
                )
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                "${episode.number}. ${episodeTitle(episode)}",
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (progress?.isFinished == true) {
                Text("✓ ${stringResource(R.string.watched)}", style = MaterialTheme.typography.labelSmall, color = Palette.AccentSoft)
            }
            episode.plot?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = Palette.TextDim,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** The episode's own title, else "Episode N". */
@Composable
private fun episodeTitle(episode: Episode): String = episode.title.ifEmpty { stringResource(R.string.episode_number, episode.number) }
