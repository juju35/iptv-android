package me.jstephan.iptv.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import me.jstephan.iptv.R
import me.jstephan.iptv.data.KindIndex
import me.jstephan.iptv.model.MediaItem

/**
 * The actions at the end of a screen's top row ("Updating lists…", Cast), or null where they sit elsewhere. Not static: it
 * changes as an update starts and ends, and only the rows that show it need to follow.
 */
val LocalTopActions = compositionLocalOf<(@Composable () -> Unit)?> { null }

/**
 * A screen's top row: [content], then the [LocalTopActions]. Always the same row, with or without them: the field inside
 * keeps its focus and keyboard when they come or go.
 */
@Composable
fun ActionsRow(
    modifier: Modifier = Modifier,
    horizontalArrangement: Arrangement.Horizontal = Arrangement.Start,
    content: @Composable RowScope.() -> Unit,
) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f), horizontalArrangement, Alignment.CenterVertically, content = content)
        LocalTopActions.current?.invoke()
    }
}

/** Material 3 search bar look: a pill-shaped field with the magnifier, then the [LocalTopActions] on the same row. */
@Composable
fun SearchField(query: String, onQuery: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier) {
    ActionsRow(modifier) { Field(query, onQuery, placeholder, Modifier.fillMaxWidth()) }
}

/**
 * A section's search, opened from its header's magnifier: the field alone under the header (the actions are in the header), the
 * keyboard up at once when it opens empty.
 */
@Composable
fun SectionSearch(query: String, onQuery: (String) -> Unit, placeholder: String) {
    val layout = LocalAppLayout.current
    val requester = remember { FocusRequester() }
    Field(
        query,
        onQuery,
        placeholder,
        Modifier.fillMaxWidth().padding(start = layout.gutter, end = layout.gutter, top = 4.dp).focusRequester(requester),
    )
    LaunchedEffect(Unit) { if (query.isEmpty()) requester.requestFocus() }
}

@Composable
private fun Field(query: String, onQuery: (String) -> Unit, placeholder: String, modifier: Modifier) {
    val focus = LocalFocusManager.current
    OutlinedTextField(
        value = query,
        onValueChange = onQuery,
        singleLine = true,
        placeholder = { Text(placeholder) },
        leadingIcon = { Icon(painterResource(R.drawable.ic_search), contentDescription = null) },
        shape = RoundedCornerShape(28.dp),
        colors = OutlinedTextFieldDefaults.colors(
            unfocusedContainerColor = Palette.Surface,
            focusedContainerColor = Palette.Surface,
            unfocusedBorderColor = Palette.Surface,
        ),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
        modifier = modifier,
    )
}

/**
 * The items of [categoryId] matching [query]: the search waits for a 300 ms pause in typing, runs off the main thread, and one
 * overtaken by a newer query is abandoned. Without a query, the list as it is, at once.
 */
@Composable
fun rememberResults(index: KindIndex, categoryId: String?, query: String, list: List<MediaItem>? = null): List<MediaItem> {
    val base = remember(index, categoryId, list) { list ?: index.items(categoryId) }
    var results by remember(index, categoryId, list) { mutableStateOf(base) }
    LaunchedEffect(index, categoryId, query, list) {
        if (query.isBlank()) {
            results = base
            return@LaunchedEffect
        }
        delay(SEARCH_DELAY_MILLIS)
        results = withContext(Dispatchers.Default) {
            // Searching inside a list: the whole kind's index, kept to the list's items.
            val inList = if (categoryId != null || list != null) base.mapTo(HashSet()) { it.id } else null
            index.search.search(query).let { found -> if (inList == null) found else found.filter { it.id in inList } }
        }
    }
    return results
}

private const val SEARCH_DELAY_MILLIS = 300L
