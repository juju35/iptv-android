package me.jstephan.iptv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.jstephan.iptv.R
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
) {
    val layout = LocalAppLayout.current
    val myListTitle = stringResource(R.string.my_list)
    val rows = remember(index, myListTitle) {
        buildList {
            val myList = index.myList.filter { it.kind != MediaKind.LIVE }
            if (myList.isNotEmpty()) add(HomeRow("my-list", myListTitle, null, myList.take(ROW_SIZE), ranked = false) { myList })
            for (kind in listOf(MediaKind.MOVIE, MediaKind.SERIES)) {
                val kindIndex = index[kind]
                val topTitle = if (kind == MediaKind.MOVIE) R.string.top_movies else R.string.top_series
                if (kindIndex.top.isNotEmpty()) add(HomeRow("top-${kind.key}", null, topTitle, kindIndex.top, ranked = true))
                // The lists chosen in Settings, else the provider's first ones.
                val lists = index.homeLists?.filter { it.first == kind }?.map { it.second } ?: kindIndex.categories.take(ROWS_PER_KIND)
                lists.forEach { entry ->
                    val items = kindIndex.items(entry.category.id).take(ROW_SIZE)
                    add(HomeRow("${kind.key}-${entry.category.id}", entry.category.name, null, items, ranked = false) {
                        kindIndex.items(entry.category.id)
                    })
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
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 12.dp)) {
        if (continueWatching.isNotEmpty()) {
            item(key = "continue", contentType = "continue") { ContinueRow(continueWatching, onOpen, onDismiss) }
        }
        items(rows, key = { it.key }, contentType = { if (it.ranked) "ranked" else "row" }) { row ->
            val title = row.title ?: stringResource(row.titleRes ?: R.string.app_name)
            if (row.ranked) {
                RankedRow(title, row.items, onOpen)
            } else {
                PosterRow(title, row.items, layout.posterWidth, onSeeAll = row.all?.let { { seeAll = row.key } }, onOpen = onOpen)
            }
        }
    }
}

/** A Home row's whole list, as a grid of posters, with its title and Back. */
@Composable
private fun ListGrid(title: String, items: List<MediaItem>, onBack: () -> Unit, onOpen: (MediaItem) -> Unit) {
    val layout = LocalAppLayout.current
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(horizontal = layout.gutter, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_back), contentDescription = stringResource(R.string.back)) }
            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(layout.posterWidth),
            contentPadding = PaddingValues(horizontal = layout.gutter, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            items(items, key = { it.id }, contentType = { "poster" }) { item -> PosterCard(item, null, onClick = { onOpen(item) }) }
        }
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

/** Films and series being watched: wide cards with how far they have gone. */
@Composable
private fun ContinueRow(entries: List<PlaybackProgress>, onOpen: (MediaItem) -> Unit, onDismiss: (PlaybackProgress) -> Unit) {
    val layout = LocalAppLayout.current
    val width = layout.posterWidth * 2
    Column(Modifier.padding(vertical = 8.dp)) {
        Text(
            stringResource(R.string.continue_watching),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = layout.gutter, vertical = 6.dp),
        )
        LazyRow(contentPadding = PaddingValues(horizontal = layout.gutter, vertical = 6.dp)) {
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
