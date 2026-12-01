package me.jstephan.iptv.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import me.jstephan.iptv.R
import me.jstephan.iptv.data.CatalogIndex
import me.jstephan.iptv.model.MediaItem
import me.jstephan.iptv.model.MediaKind

private const val SEARCH_DELAY_MILLIS = 300L
private const val RESULTS_PER_KIND = 40
private val kinds = listOf(
    MediaKind.LIVE to R.string.channels,
    MediaKind.MOVIE to R.string.tab_movies,
    MediaKind.SERIES to R.string.tab_series,
)

/**
 * Channels, films and series at once, as one row each, best matches first; searched once typing pauses, off the main thread,
 * in each kind's index.
 */
@Composable
fun SearchScreen(
    index: CatalogIndex,
    initialQuery: String = "",
    onOpen: (MediaItem) -> Unit,
    onPlay: (MediaItem, List<MediaItem>) -> Unit,
) {
    val layout = LocalAppLayout.current
    var query by rememberSaveable { mutableStateOf(initialQuery) }
    var results by remember(index) { mutableStateOf<Map<MediaKind, List<MediaItem>>>(emptyMap()) }
    var searched by remember(index) { mutableStateOf("") }
    LaunchedEffect(index, query) {
        if (query.isBlank()) {
            results = emptyMap()
            searched = ""
            return@LaunchedEffect
        }
        delay(SEARCH_DELAY_MILLIS)
        results = withContext(Dispatchers.Default) {
            kinds.associate { (kind, _) -> kind to index[kind].search.search(query, RESULTS_PER_KIND) }
        }
        searched = query
    }
    Column(Modifier.fillMaxSize()) {
        SearchField(
            query,
            { query = it },
            stringResource(R.string.search_everything),
            Modifier.padding(start = layout.gutter, end = layout.gutter, top = 12.dp),
        )
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 8.dp)) {
            kinds.forEach { (kind, title) ->
                val items = results[kind].orEmpty()
                if (items.isNotEmpty()) {
                    item(key = kind.key, contentType = "row") {
                        PosterRow(stringResource(title), items, layout.posterWidth) { item ->
                            if (kind == MediaKind.LIVE) onPlay(item, items) else onOpen(item)
                        }
                    }
                }
            }
            // Only once this query was searched: no "No results" flash while typing.
            if (query.isNotBlank() && searched == query && results.values.all { it.isEmpty() }) {
                item(key = "none") {
                    Text(
                        stringResource(R.string.no_results),
                        style = MaterialTheme.typography.titleMedium,
                        color = Palette.TextDim,
                        modifier = Modifier.padding(layout.gutter),
                    )
                }
            }
        }
    }
}
