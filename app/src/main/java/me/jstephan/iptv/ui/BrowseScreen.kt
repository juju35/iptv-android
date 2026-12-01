package me.jstephan.iptv.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import me.jstephan.iptv.R
import me.jstephan.iptv.data.CategoryEntry
import me.jstephan.iptv.data.KindIndex
import me.jstephan.iptv.data.PlaybackProgress
import me.jstephan.iptv.model.MediaItem

/**
 * Films or series: search, My list and the provider's lists as chips, Continue watching (that kind's, under "All" without a search, as on
 * iptv for Apple), and a lazy grid of posters sized to the window.
 */
@Composable
fun BrowseScreen(
    index: KindIndex,
    continueWatching: List<PlaybackProgress>,
    myList: List<MediaItem>,
    onOpen: (MediaItem) -> Unit,
    onDismiss: (PlaybackProgress) -> Unit,
) {
    val layout = LocalAppLayout.current
    var query by rememberSaveable(index.kind) { mutableStateOf("") }
    var categoryId by rememberSaveable(index.kind) { mutableStateOf<String?>(null) }
    // My list, this kind's part: a chip like on Live TV.
    val mine = remember(myList, index.kind) { myList.filter { it.kind == index.kind } }
    val results = rememberResults(index, categoryId, query, mine.takeIf { categoryId == MY_LIST })
    Column(Modifier.fillMaxSize()) {
        SearchField(
            query,
            { query = it },
            stringResource(R.string.search),
            Modifier.padding(start = layout.gutter, end = layout.gutter, top = 12.dp),
        )
        CategoryChips(index.categories, categoryId, withMyList = mine.isNotEmpty(), onSelect = { categoryId = it })
        if (results.isEmpty() && query.isNotBlank()) {
            Centered { Text(stringResource(R.string.no_results), color = Palette.TextDim) }
        } else {
            val resume = continueWatching.filter { it.item?.kind == index.kind }.takeIf { categoryId == null && query.isBlank() }
            val entries = resume.orEmpty()
            PosterGrid(
                results,
                onOpen,
                header = if (entries.isEmpty()) null else ({ ContinueRow(entries, onOpen, onDismiss, inset = 0.dp) }),
            )
        }
    }
}

/** "All" then the provider's lists that hold something. */
@Composable
fun CategoryChips(categories: List<CategoryEntry>, selected: String?, withMyList: Boolean = false, onSelect: (String?) -> Unit) {
    val layout = LocalAppLayout.current
    LazyRow(
        contentPadding = PaddingValues(horizontal = layout.gutter, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "all") {
            FilterChip(selected = selected == null, onClick = { onSelect(null) }, label = { Text(stringResource(R.string.all)) })
        }
        if (withMyList) {
            item(key = MY_LIST) {
                FilterChip(
                    selected = selected == MY_LIST,
                    onClick = { onSelect(MY_LIST) },
                    label = { Text(stringResource(R.string.my_list)) },
                )
            }
        }
        items(categories, key = { it.category.id }) { entry ->
            FilterChip(
                selected = selected == entry.category.id,
                onClick = { onSelect(entry.category.id) },
                label = { Text(entry.category.name, maxLines = 1) },
            )
        }
    }
}

/** The list id standing for My list among a kind's lists. */
const val MY_LIST = "__my_list__"
