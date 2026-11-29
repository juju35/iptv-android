package me.jstephan.iptv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import me.jstephan.iptv.AppViewModel
import me.jstephan.iptv.R
import me.jstephan.iptv.data.EpgStore
import me.jstephan.iptv.data.KindIndex
import me.jstephan.iptv.model.EpgEntry
import me.jstephan.iptv.model.MediaItem
import java.text.DateFormat
import java.util.Date

/**
 * Live TV. Phones: search, lists as chips and the channels. Tablets in landscape and Android TV: three panes, the lists, the
 * channels and the selected channel with its guide. Each row asks its channel's guide only while it is on screen.
 */
@Composable
fun LiveScreen(model: AppViewModel, index: KindIndex) {
    val layout = LocalAppLayout.current
    var query by rememberSaveable { mutableStateOf("") }
    var categoryId by rememberSaveable { mutableStateOf(index.categories.firstOrNull()?.category?.id) }
    val channels = rememberResults(index, categoryId, query)
    val clock = rememberClock()
    val epg = model.epg
    if (!layout.isWide) {
        Column(Modifier.fillMaxSize()) {
            SearchField(
                query,
                { query = it },
                stringResource(R.string.search_channels),
                Modifier.padding(start = layout.gutter, end = layout.gutter, top = 12.dp),
            )
            CategoryChips(index.categories, categoryId, onSelect = { categoryId = it })
            ChannelList(channels, epg, clock, selectedId = null, onClick = { model.play(it) })
        }
        return
    }
    var selected by remember(channels) { mutableStateOf(channels.firstOrNull()) }
    Row(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.width(240.dp).fillMaxHeight(), contentPadding = PaddingValues(vertical = 16.dp, horizontal = 8.dp)) {
            item(key = "all") { ListEntry(stringResource(R.string.all), index.items.size, categoryId == null) { categoryId = null } }
            items(index.categories, key = { it.category.id }) { entry ->
                ListEntry(entry.category.name, entry.count, categoryId == entry.category.id) { categoryId = entry.category.id }
            }
        }
        Column(Modifier.weight(1f)) {
            SearchField(
                query,
                { query = it },
                stringResource(R.string.search_channels),
                Modifier.padding(start = 12.dp, end = 12.dp, top = 12.dp),
            )
            ChannelList(channels, epg, clock, selected?.id, onClick = { if (selected?.id == it.id) model.play(it) else selected = it })
        }
        selected?.let { channel ->
            ChannelPanel(channel, epg, clock, onPlay = { model.play(channel) }, modifier = Modifier.weight(1f))
        }
    }
}

/** Now, updated every 30 s: enough for programmes' progress bars, no constant recomposition. */
@Composable
fun rememberClock(): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            now = System.currentTimeMillis()
        }
    }
    return now
}

@Composable
private fun ListEntry(name: String, count: Int, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
            .focusLift(RoundedCornerShape(22.dp), onClick)
            .background(if (selected) Palette.SurfaceHigh else Color.Transparent)
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            name,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            fontWeight = if (selected) FontWeight.SemiBold else null,
            modifier = Modifier.weight(1f),
        )
        Text("$count", style = MaterialTheme.typography.labelMedium, color = Palette.TextDim)
    }
}

@Composable
private fun ChannelList(channels: List<MediaItem>, epg: EpgStore?, clock: Long, selectedId: String?, onClick: (MediaItem) -> Unit) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(8.dp)) {
        items(channels, key = { it.id }, contentType = { "channel" }) { channel ->
            ChannelRow(channel, epg, clock, channel.id == selectedId, onClick = { onClick(channel) })
        }
    }
}

/** The guide of [channel], asked while the caller is composed (a row on screen), cancelled when it leaves. */
@Composable
fun rememberGuide(channel: MediaItem, epg: EpgStore?, clock: Long): List<EpgEntry> {
    val guide by produceState(initialValue = emptyList(), channel.id, epg) {
        val store = epg ?: return@produceState
        store.cached(channel)?.let { value = it }
        value = store.guide(channel)
    }
    // Asked again once the last programme known has ended.
    val ended = guide.isNotEmpty() && guide.last().endMillis <= clock
    val refreshed by produceState(initialValue = guide, guide, ended) {
        value = if (ended && epg != null) epg.guide(channel) else guide
    }
    return refreshed
}

@Composable
private fun ChannelRow(channel: MediaItem, epg: EpgStore?, clock: Long, selected: Boolean, onClick: () -> Unit) {
    val guide = rememberGuide(channel, epg, clock)
    val (now, after) = EpgStore.current(guide, clock)
    Row(
        Modifier
            .fillMaxWidth()
            .focusLift(RoundedCornerShape(16.dp), onClick)
            .background(if (selected) Palette.SurfaceHigh else Color.Transparent)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.width(76.dp).aspectRatio(3f / 2f).clip(RoundedCornerShape(10.dp)).background(Palette.Surface)) {
            Artwork(channel.posterUrl, channel.name, Modifier.fillMaxSize().padding(6.dp), ContentScale.Fit)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(channel.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val line = when {
                now != null -> "${time(now.startMillis)} – ${time(now.endMillis)} · ${now.title}"
                after.isNotEmpty() -> stringResource(R.string.next_programme, time(after.first().startMillis), after.first().title)
                else -> null
            }
            line?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = Palette.TextDim,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            now?.let { LinearProgressIndicator(progress = { it.progress(clock) }, modifier = Modifier.fillMaxWidth().height(3.dp)) }
        }
    }
}

@Composable
private fun ChannelPanel(channel: MediaItem, epg: EpgStore?, clock: Long, onPlay: () -> Unit, modifier: Modifier) {
    val guide = rememberGuide(channel, epg, clock)
    val (now, after) = EpgStore.current(guide, clock)
    Column(modifier.fillMaxHeight().padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(18.dp)).background(Palette.Surface)) {
            Artwork(channel.posterUrl, channel.name, Modifier.fillMaxSize().padding(32.dp), ContentScale.Fit)
            Text(
                stringResource(R.string.live_badge),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.ExtraBold,
                modifier = Modifier.padding(12.dp).background(
                    Palette.Accent,
                    RoundedCornerShape(6.dp),
                ).padding(horizontal = 8.dp, vertical = 3.dp),
            )
        }
        Text(now?.title ?: channel.name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        now?.let { Text("${channel.name} · ${time(it.startMillis)} – ${time(it.endMillis)}", color = Palette.TextDim) }
        Button(onClick = onPlay) {
            Icon(painterResource(R.drawable.ic_play), contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.play))
        }
        if (after.isNotEmpty()) {
            Text(stringResource(R.string.next).uppercase(), style = MaterialTheme.typography.labelMedium, color = Palette.TextDim)
            after.take(4).forEach { entry ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(time(entry.startMillis), color = Palette.AccentSoft, modifier = Modifier.width(52.dp))
                    Text(entry.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

private val timeFormat: DateFormat = DateFormat.getTimeInstance(DateFormat.SHORT)

fun time(millis: Long): String = timeFormat.format(Date(millis))
