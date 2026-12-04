package me.jstephan.iptv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.jstephan.iptv.R
import me.jstephan.iptv.Tab
import me.jstephan.iptv.data.CatalogIndex
import me.jstephan.iptv.data.PlaybackProgress
import me.jstephan.iptv.model.MediaItem
import me.jstephan.iptv.model.MediaKind

/** A row of the home screen, worked out once per catalog. */
/** [all]: the whole list, for See all; the row shows its first [ROW_SIZE]. */
private data class HomeRow(
    val key: String,
    val title: String?,
    val titleRes: Int?,
    val items: List<MediaItem>,
    val ranked: Boolean,
    val all: (() -> List<MediaItem>)? = null,
)

/**
 * Top 10 of the films, then the provider's first film lists, the Top 10 of the series and their lists. Rows and their posters are
 * lazy: only what is on screen is composed, whatever the size of the catalog.
 */
@Composable
fun HomeScreen(
    index: CatalogIndex,
    continueWatching: List<PlaybackProgress>,
    onOpen: (MediaItem) -> Unit,
    onDismiss: (PlaybackProgress) -> Unit,
    onSearch: () -> Unit,
    onTab: (Tab) -> Unit,
) {
    val layout = LocalAppLayout.current
    val myListTitle = stringResource(R.string.my_list)
    val rows = remember(index, myListTitle) {
        buildList {
            val myList = index.myList.filter { it.kind != MediaKind.LIVE }
            if (myList.isNotEmpty()) add(HomeRow(MY_LIST_ROW, myListTitle, null, myList.take(ROW_SIZE), ranked = false) { myList })
            for (kind in listOf(MediaKind.MOVIE, MediaKind.SERIES)) {
                val kindIndex = index[kind]
                val topTitle = if (kind == MediaKind.MOVIE) R.string.top_movies else R.string.top_series
                if (kindIndex.top.isNotEmpty()) add(HomeRow("top-${kind.key}", null, topTitle, kindIndex.top, ranked = true))
                // The lists chosen in Settings, else the provider's first ones.
                val lists = index.homeLists?.filter { it.first == kind }?.map { it.second } ?: kindIndex.categories.take(ROWS_PER_KIND)
                lists.forEach { entry ->
                    val items = kindIndex.items(entry.category.id).take(ROW_SIZE)
                    val all = { kindIndex.items(entry.category.id) }
                    add(HomeRow("${kind.key}-${entry.category.id}", entry.category.name, null, items, ranked = false, all = all))
                }
            }
        }
    }
    var seeAll by rememberSaveable(index) { mutableStateOf<String?>(null) }
    val opened = rows.firstOrNull { it.key == seeAll }
    if (opened != null) {
        BackHandler { seeAll = null }
        val all = remember(opened) { opened.all?.invoke() ?: opened.items }
        ListGrid(opened.title ?: stringResource(opened.titleRes ?: R.string.app_name), all, onBack = { seeAll = null }, onOpen = onOpen)
        return
    }
    Column(Modifier.fillMaxSize()) {
        // Phones and tablets (TV: Search is in the rail, and nothing to Cast).
        if (!layout.isTv) {
            HomeSearch(onSearch)
            val hasMyList = rows.any { it.key == MY_LIST_ROW }
            HomeChips(onTab, onMyList = { seeAll = MY_LIST_ROW }.takeIf { hasMyList })
        }
        HomeRows(continueWatching, rows, onOpen, onDismiss, onSeeAll = { seeAll = it })
    }
}

@Composable
private fun HomeRows(
    continueWatching: List<PlaybackProgress>,
    rows: List<HomeRow>,
    onOpen: (MediaItem) -> Unit,
    onDismiss: (PlaybackProgress) -> Unit,
    onSeeAll: (String) -> Unit,
) {
    val layout = LocalAppLayout.current
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 12.dp)) {
        if (continueWatching.isNotEmpty()) {
            item(key = "continue", contentType = "continue") { ContinueRow(continueWatching, onOpen, onDismiss) }
        }
        items(rows, key = { it.key }, contentType = { if (it.ranked) "ranked" else "row" }) { row ->
            val title = row.title ?: stringResource(row.titleRes ?: R.string.app_name)
            if (row.ranked) {
                RankedRow(title, row.items, onOpen)
            } else {
                PosterRow(title, row.items, layout.posterWidth, onSeeAll = row.all?.let { { onSeeAll(row.key) } }, onOpen = onOpen)
            }
        }
    }
}

/**
 * Home's search bar, opening Search (not in the bottom bar or the rails): Material 3's pill on the backdrop, the app's logo at its
 * start where no rail shows it, the provider's avatar at its end on phones, then the actions (Cast) after it.
 */
@Composable
private fun HomeSearch(onSearch: () -> Unit) {
    val layout = LocalAppLayout.current
    val label = stringResource(R.string.search_everything)
    ActionsRow(Modifier.padding(start = layout.gutter, end = layout.gutter, top = 12.dp)) {
        Row(
            Modifier
                .weight(1f)
                .height(56.dp)
                .clip(RoundedCornerShape(28.dp))
                .background(Palette.Surface)
                .clickable(role = Role.Button, onClick = onSearch)
                .padding(start = 16.dp, end = if (layout.usesRail) 16.dp else 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // The tablet's expanded rail already carries the logo: the magnifier instead.
            if (layout.width == WidthClass.EXPANDED) {
                Icon(painterResource(R.drawable.ic_search), contentDescription = null, tint = Palette.TextDim)
            } else {
                AppLogo(28.dp)
            }
            Text(label, color = Palette.TextDim, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (!layout.usesRail) ProviderAvatar()
        }
    }
}

/**
 * Under Home's search bar, Material 3's assist chips to the sections, then My list when it holds anything (TV: the sections are
 * in its bar).
 */
@Composable
private fun HomeChips(onTab: (Tab) -> Unit, onMyList: (() -> Unit)?) {
    val layout = LocalAppLayout.current
    LazyRow(
        contentPadding = PaddingValues(start = layout.gutter, end = layout.gutter, top = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(homeChips, key = { it.first.name }) { (tab, label) ->
            AssistChip(onClick = { onTab(tab) }, label = { Text(stringResource(label)) })
        }
        onMyList?.let { open ->
            item(key = MY_LIST_ROW) { AssistChip(onClick = open, label = { Text(stringResource(R.string.my_list)) }) }
        }
    }
}

private val homeChips = listOf(
    Tab.MOVIES to R.string.tab_movies,
    Tab.SERIES to R.string.tab_series,
    Tab.LIVE to R.string.tab_live,
)

private const val MY_LIST_ROW = "my-list"

/** A Home row's whole list, as a grid of posters, with its title and Back. */
@Composable
private fun ListGrid(title: String, items: List<MediaItem>, onBack: () -> Unit, onOpen: (MediaItem) -> Unit) {
    val layout = LocalAppLayout.current
    Column(Modifier.fillMaxSize()) {
        ActionsRow(Modifier.padding(horizontal = layout.gutter, vertical = 8.dp)) {
            IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_back), contentDescription = stringResource(R.string.back)) }
            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }
        PosterGrid(items, onOpen)
    }
}

/** Top 10: big outlined numbers behind the posters. */
@Composable
private fun RankedRow(title: String, items: List<MediaItem>, onOpen: (MediaItem) -> Unit) {
    val layout = LocalAppLayout.current
    Column(Modifier.padding(vertical = 8.dp)) {
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = layout.gutter, vertical = 6.dp),
        )
        LazyRow(contentPadding = PaddingValues(horizontal = layout.gutter - 8.dp, vertical = 6.dp)) {
            itemsIndexed(items, key = { _, item -> item.id }) { rank, item ->
                Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.padding(end = 4.dp)) {
                    Box {
                        Text(
                            "${rank + 1}",
                            style = TextStyle(fontSize = 104.sp, fontWeight = FontWeight.ExtraBold, drawStyle = Stroke(width = 5f)),
                            color = Palette.Accent,
                        )
                    }
                    PosterCard(item, layout.posterWidth, onClick = { onOpen(item) }, modifier = Modifier.offset(x = (-16).dp))
                }
            }
        }
    }
}

/** Films and series being watched: wide cards with how far they have gone. [inset]: the screen's side margin, none in a grid. */
@Composable
fun ContinueRow(
    entries: List<PlaybackProgress>,
    onOpen: (MediaItem) -> Unit,
    onDismiss: (PlaybackProgress) -> Unit,
    inset: Dp = LocalAppLayout.current.gutter,
) {
    val layout = LocalAppLayout.current
    val width = layout.posterWidth * 2
    Column(Modifier.padding(vertical = 8.dp)) {
        Text(
            stringResource(R.string.continue_watching),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = inset, vertical = 6.dp),
        )
        LazyRow(contentPadding = PaddingValues(horizontal = inset, vertical = 6.dp)) {
            items(entries, key = { it.key }) { entry ->
                val item = entry.item ?: return@items
                Column(Modifier.padding(end = 12.dp).width(width)) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .aspectRatio(16f / 9f)
                            .focusLift(RoundedCornerShape(14.dp), onClick = { onOpen(item) }, onLongClick = { onDismiss(entry) })
                            .background(Palette.Surface),
                    ) {
                        Artwork(item.posterUrl, item.name, Modifier.fillMaxSize())
                        LinearProgressIndicator(
                            progress = { entry.fraction },
                            modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp),
                        )
                    }
                    val episode = if (entry.season != null && entry.episode != null) {
                        stringResource(R.string.episode_line, entry.season, entry.episode)
                    } else {
                        null
                    }
                    Text(
                        listOfNotNull(item.name, episode).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = Palette.TextDim,
                        maxLines = 1,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }
        }
    }
}

private const val ROWS_PER_KIND = 12
private const val ROW_SIZE = 40
