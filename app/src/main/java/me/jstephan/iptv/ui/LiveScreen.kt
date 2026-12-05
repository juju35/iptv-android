package me.jstephan.iptv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import me.jstephan.iptv.AppViewModel
import me.jstephan.iptv.R
import me.jstephan.iptv.data.AppClock
import me.jstephan.iptv.data.GuideMerge
import me.jstephan.iptv.data.GuideStore
import me.jstephan.iptv.data.KindIndex
import me.jstephan.iptv.data.TitleExtras
import me.jstephan.iptv.data.toggledInMyList
import me.jstephan.iptv.model.EpgEntry
import me.jstephan.iptv.model.MediaItem
import java.text.DateFormat
import java.util.Date

/**
 * Live TV, under its header (title, clock, search). Phones: lists as chips and the channels. Tablets in landscape and Android
 * TV: three panes, the lists, the channels and the selected channel with its guide. Each row asks its channel's guide only
 * while it is on screen.
 */
@Composable
fun LiveScreen(model: AppViewModel, index: KindIndex, myList: List<MediaItem>) {
    val layout = LocalAppLayout.current
    var query by rememberSaveable { mutableStateOf("") }
    var categoryId by rememberSaveable { mutableStateOf(index.categories.firstOrNull()?.category?.id) }
    val channels = rememberResults(index, categoryId, query, myList.takeIf { categoryId == MY_LIST })
    val toggle = { channel: MediaItem -> model.settings.updateOrganize { it.toggledInMyList(channel.id) } }
    val clock = rememberClock()
    val epg = model.guide
    val book = layout.bookFold
    if (book != null) {
        BookLive(model, index, myList, book)
        return
    }
    if (!layout.isWide) {
        Column(Modifier.fillMaxSize()) {
            SearchAndChips(index, myList, query, { query = it }, categoryId, clock) { categoryId = it }
            ChannelList(channels, epg, clock, selectedId = null, onLongClick = toggle) { model.play(it, channels) }
        }
        return
    }
    var searching by rememberSaveable { mutableStateOf(false) }
    val open = searching || query.isNotEmpty()
    Column(Modifier.fillMaxSize()) {
        LiveHeader(clock, open) {
            query = ""
            searching = !open
        }
        WideLive(model, index, myList, channels, categoryId, { categoryId = it }, query, { query = it }, open, clock)
    }
}

/** Tablets in landscape and TV: the lists, the channels (with the search when open) and the selected channel. */
@Composable
private fun WideLive(
    model: AppViewModel,
    index: KindIndex,
    myList: List<MediaItem>,
    channels: List<MediaItem>,
    categoryId: String?,
    onCategory: (String?) -> Unit,
    query: String,
    onQuery: (String) -> Unit,
    searching: Boolean,
    clock: Long,
) {
    val layout = LocalAppLayout.current
    val epg = model.guide
    val toggle = { channel: MediaItem -> model.settings.updateOrganize { it.toggledInMyList(channel.id) } }
    var selected by remember(channels) { mutableStateOf(channels.firstOrNull()) }
    Row(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.width(240.dp).fillMaxHeight(), contentPadding = PaddingValues(vertical = 16.dp, horizontal = 8.dp)) {
            item(key = "all") { ListEntry(stringResource(R.string.all), index.items.size, categoryId == null) { onCategory(null) } }
            if (myList.isNotEmpty()) {
                item(key = MY_LIST) {
                    ListEntry(stringResource(R.string.my_list), myList.size, categoryId == MY_LIST) { onCategory(MY_LIST) }
                }
            }
            items(index.categories, key = { it.category.id }) { entry ->
                ListEntry(entry.category.name, entry.count, categoryId == entry.category.id) { onCategory(entry.category.id) }
            }
        }
        Column(Modifier.weight(1f)) {
            if (searching) SectionSearch(query, onQuery, stringResource(R.string.search_channels))
            // TV, as on Apple TV: the focus selects once it rests a moment (its programme, its guide and TMDB are only asked
            // for then, not for every channel passed), and a click plays.
            var focused by remember(channels) { mutableStateOf<MediaItem?>(null) }
            LaunchedEffect(focused) {
                val channel = focused ?: return@LaunchedEffect
                delay(FOCUS_SELECT_MILLIS)
                selected = channel
            }
            val onFocus: ((MediaItem) -> Unit)? = if (layout.isTv) ({ focused = it }) else null
            ChannelList(channels, epg, clock, selected?.id, onLongClick = toggle, onFocus = onFocus) { channel ->
                if (layout.isTv || selected?.id == channel.id) model.play(channel, channels) else selected = channel
            }
        }
        selected?.let { channel ->
            SelectedChannel(model, channel, channels, myList, clock, toggle, Modifier.weight(1f))
        }
    }
}

/**
 * An open foldable held like a book: the lists and channels on the left page, the selected channel and its guide on the right
 * one, nothing under the hinge.
 */
@Composable
private fun BookLive(model: AppViewModel, index: KindIndex, myList: List<MediaItem>, fold: Fold) {
    val density = LocalDensity.current
    var query by rememberSaveable { mutableStateOf("") }
    var categoryId by rememberSaveable { mutableStateOf(index.categories.firstOrNull()?.category?.id) }
    val channels = rememberResults(index, categoryId, query, myList.takeIf { categoryId == MY_LIST })
    val toggle = { channel: MediaItem -> model.settings.updateOrganize { it.toggledInMyList(channel.id) } }
    val clock = rememberClock()
    var selected by remember(channels) { mutableStateOf(channels.firstOrNull()) }
    // Where this screen starts in the window (after the rail): the hinge is in window coordinates.
    var left by remember { mutableIntStateOf(0) }
    Row(Modifier.fillMaxSize().onGloballyPositioned { left = it.positionInWindow().x.toInt() }) {
        Column(Modifier.width(with(density) { (fold.startPx - left).coerceAtLeast(0).toDp() }).fillMaxHeight()) {
            SearchAndChips(index, myList, query, { query = it }, categoryId, clock) { categoryId = it }
            ChannelList(channels, model.guide, clock, selected?.id, onLongClick = toggle) { channel ->
                if (selected?.id == channel.id) model.play(channel, channels) else selected = channel
            }
        }
        Spacer(Modifier.width(with(density) { (fold.endPx - fold.startPx).toDp() }))
        selected?.let { channel ->
            SelectedChannel(model, channel, channels, myList, clock, toggle, Modifier.weight(1f))
        }
    }
}

/** Live TV's header (with its clock and the search's magnifier), the search when open and the lists as chips, above the channels. */
@Composable
private fun SearchAndChips(
    index: KindIndex,
    myList: List<MediaItem>,
    query: String,
    onQuery: (String) -> Unit,
    categoryId: String?,
    clock: Long,
    onCategory: (String?) -> Unit,
) {
    var searching by rememberSaveable { mutableStateOf(false) }
    val open = searching || query.isNotEmpty()
    LiveHeader(clock, open) {
        onQuery("")
        searching = !open
    }
    if (open) SectionSearch(query, onQuery, stringResource(R.string.search_channels))
    CategoryChips(index.categories, categoryId, withMyList = myList.isNotEmpty(), onSelect = onCategory)
}

/** Live TV's title with the time beside it, as a channel's "live" mark. */
@Composable
private fun LiveHeader(clock: Long, searching: Boolean, onSearch: () -> Unit) {
    val layout = LocalAppLayout.current
    SectionHeader(
        icon = R.drawable.logo_live,
        title = stringResource(R.string.tab_live),
        modifier = Modifier.padding(start = layout.gutter, end = layout.gutter - 4.dp, top = 8.dp),
        searching = searching,
        onSearch = onSearch,
        badge = { LiveClock(clock) },
    )
}

@Composable
private fun SelectedChannel(
    model: AppViewModel,
    channel: MediaItem,
    channels: List<MediaItem>,
    myList: List<MediaItem>,
    clock: Long,
    toggle: (MediaItem) -> Unit,
    modifier: Modifier,
) {
    ChannelPanel(
        model,
        channel,
        model.guide,
        clock,
        inMyList = myList.any { it.id == channel.id },
        onPlay = { model.play(channel, channels) },
        onToggleList = { toggle(channel) },
        modifier = modifier,
    )
}

/** Now, updated every 30 s: enough for programmes' progress bars, no constant recomposition. */
@Composable
fun rememberClock(): Long {
    var now by remember { mutableLongStateOf(AppClock.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            now = AppClock.now()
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
private fun ChannelList(
    channels: List<MediaItem>,
    epg: GuideStore?,
    clock: Long,
    selectedId: String?,
    onLongClick: (MediaItem) -> Unit,
    onFocus: ((MediaItem) -> Unit)? = null,
    onClick: (MediaItem) -> Unit,
) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(8.dp)) {
        items(channels, key = { it.id }, contentType = { "channel" }) { channel ->
            ChannelRow(
                channel,
                epg,
                clock,
                channel.id == selectedId,
                onClick = { onClick(channel) },
                onLongClick = { onLongClick(channel) },
                onFocused = onFocus?.let { { it(channel) } },
            )
        }
    }
}

/**
 * [channel]'s programmes, its guides merged. While the caller is composed (a row on screen) its short guide is asked when the
 * other guides have nothing on now; the request is cancelled when the row leaves.
 */
@Composable
fun rememberGuide(channel: MediaItem, guide: GuideStore?, clock: Long): List<EpgEntry> {
    LaunchedEffect(channel.id, guide, clock) { guide?.loadShortIfNeeded(channel) }
    return guide?.entries(channel).orEmpty()
}

@Composable
internal fun ChannelRow(
    channel: MediaItem,
    epg: GuideStore?,
    clock: Long,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    onFocused: (() -> Unit)? = null,
) {
    val guide = rememberGuide(channel, epg, clock)
    val (now, after) = GuideMerge.schedule(guide, clock)
    Row(
        Modifier
            .fillMaxWidth()
            .onFocusChanged { if (it.isFocused) onFocused?.invoke() }
            .focusLift(RoundedCornerShape(16.dp), onClick, onLongClick)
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
private fun ChannelPanel(
    model: AppViewModel,
    channel: MediaItem,
    epg: GuideStore?,
    clock: Long,
    inMyList: Boolean,
    onPlay: () -> Unit,
    onToggleList: () -> Unit,
    modifier: Modifier,
) {
    val guide = rememberGuide(channel, epg, clock)
    val (now, after) = GuideMerge.schedule(guide, clock)
    val extras = rememberProgrammeExtras(model, now?.title)
    Column(
        modifier.fillMaxHeight().verticalScroll(rememberScrollState()).padding(vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        ChannelSummary(model, channel, now, extras, inMyList, onPlay, onToggleList)
        if (after.isNotEmpty()) {
            Column(Modifier.padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.next).uppercase(), style = MaterialTheme.typography.labelMedium, color = Palette.TextDim)
                after.take(4).forEach { entry ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        // On one line, 12-hour times ("10:00 AM") included.
                        Text(time(entry.startMillis), color = Palette.AccentSoft, maxLines = 1, modifier = Modifier.widthIn(min = 52.dp))
                        Text(entry.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        extras?.let {
            CastRow(it.cast, 24.dp)
            VideosRow(it.videos, 24.dp)
        }
    }
}

/**
 * The channel's preview (its logo until the picture comes), what it shows now (with TMDB's summary and credits when the guide
 * has none), Play and My list.
 */
@Composable
private fun ChannelSummary(
    model: AppViewModel,
    channel: MediaItem,
    now: EpgEntry?,
    extras: TitleExtras?,
    inMyList: Boolean,
    onPlay: () -> Unit,
    onToggleList: () -> Unit,
) {
    Column(Modifier.padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(18.dp)).clickable(onClick = onPlay)) {
            // The channel playing, silent, once the selection rests; its logo until then.
            ChannelPreview(model, channel, Modifier.fillMaxSize())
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
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = onPlay) {
                Icon(painterResource(R.drawable.ic_play), contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.play))
            }
            MyListButton(inMyList, onToggleList)
        }
        // The programme's poster (TMDB) beside its summary, as on iptv for Apple.
        val summary = now?.description ?: extras?.overview
        val poster = extras?.posterUrl
        if (summary != null || poster != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                poster?.let {
                    Artwork(
                        it,
                        now?.title ?: channel.name,
                        Modifier.width(96.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(10.dp)).background(Palette.Surface),
                    )
                }
                summary?.let {
                    Text(
                        it,
                        color = Palette.TextDim,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 8,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        CreditsLine(extras?.credits)
    }
}

private val timeFormat: DateFormat = DateFormat.getTimeInstance(DateFormat.SHORT)

fun time(millis: Long): String = timeFormat.format(Date(millis))

/** TV: how long the focus rests on a channel before it is selected. */
private const val FOCUS_SELECT_MILLIS = 300L
