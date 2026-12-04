package me.jstephan.iptv.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import me.jstephan.iptv.R
import me.jstephan.iptv.data.CatalogIndex
import me.jstephan.iptv.data.ContentTags
import me.jstephan.iptv.data.ListOption
import me.jstephan.iptv.data.Organize
import me.jstephan.iptv.data.toggledHiddenList
import me.jstephan.iptv.data.toggledHomeList
import me.jstephan.iptv.model.MediaKind

/** Languages and qualities to hide, test channels, text removed from list names, and the way to the lists. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FiltersSection(
    organize: Organize,
    index: CatalogIndex,
    onChange: ((Organize) -> Organize) -> Unit,
    onOpenLists: (MediaKind) -> Unit,
    onOpenLanguages: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.widthIn(max = 720.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(stringResource(R.string.filters_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text(stringResource(R.string.filters_help), style = MaterialTheme.typography.bodySmall, color = Palette.TextDim)
        // Often dozens of languages: a screen of their own, as on iptv for Apple, rather than a wall of tags here.
        TagsLink(R.string.filters_languages, index.languages, organize.hiddenLanguages, onOpenLanguages)
        TagChips(
            R.string.filters_qualities,
            index.qualities,
            organize.hiddenQualities,
            onAll = { tags, hide -> onChange { it.copy(hiddenQualities = it.hiddenQualities.all(tags, hide)) } },
        ) { tag ->
            onChange { it.copy(hiddenQualities = it.hiddenQualities.toggled(tag)) }
        }
        ListsLink(R.string.lists_live, MediaKind.LIVE, organize, index) { onOpenLists(MediaKind.LIVE) }
        // Under the live lists, as on iptv for Apple.
        SwitchRow(R.string.hide_test, organize.hidesTestChannels) { hides -> onChange { it.copy(hidesTestChannels = hides) } }
        ListsLink(R.string.lists_movies, MediaKind.MOVIE, organize, index) { onOpenLists(MediaKind.MOVIE) }
        ListsLink(R.string.lists_series, MediaKind.SERIES, organize, index) { onOpenLists(MediaKind.SERIES) }
        SwitchRow(R.string.clean_list_names, organize.cleansListNames) { cleans -> onChange { it.copy(cleansListNames = cleans) } }
        Removals(organize, index, onChange)
    }
}

/** A whole row to tap (or focus on TV), the switch at its end. */
@Composable
private fun SwitchRow(text: Int, checked: Boolean, onChecked: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .toggleable(checked, role = Role.Switch, onValueChange = onChecked)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(text), modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = null)
    }
}

/** "Live TV lists — All" (or "12 of 40"): opens that kind's lists. */
@Composable
private fun ListsLink(title: Int, kind: MediaKind, organize: Organize, index: CatalogIndex, onClick: () -> Unit) {
    val options = index[kind].listOptions
    if (options.isEmpty()) return
    val shown = options.count { it.key !in organize.hiddenLists }
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable(onClick = onClick).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(title), modifier = Modifier.weight(1f))
        Text(
            if (shown == options.size) stringResource(R.string.all) else stringResource(R.string.lists_shown, shown, options.size),
            color = Palette.TextDim,
        )
    }
}

/** "Languages — All" (or "4 of 60"): opens their screen. */
@Composable
private fun TagsLink(title: Int, options: List<ContentTags.Option>, hidden: Set<String>, onClick: () -> Unit) {
    if (options.isEmpty()) return
    val shown = options.count { it.tag !in hidden }
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable(onClick = onClick).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(title), modifier = Modifier.weight(1f))
        Text(
            if (shown == options.size) stringResource(R.string.all) else stringResource(R.string.lists_shown, shown, options.size),
            color = Palette.TextDim,
        )
    }
}

/** Every language of the provider's lists, to show or hide. */
@Composable
fun LanguagesScreen(organize: Organize, index: CatalogIndex, onChange: ((Organize) -> Organize) -> Unit, onBack: () -> Unit) {
    val layout = LocalAppLayout.current
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(layout.gutter), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            ActionsRow {
                IconButton(onClick = onBack) {
                    Icon(painterResource(R.drawable.ic_back), contentDescription = stringResource(R.string.back))
                }
                Text(
                    stringResource(R.string.filters_languages),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
            }
            Text(stringResource(R.string.filters_help), style = MaterialTheme.typography.bodySmall, color = Palette.TextDim)
        }
        item {
            Column(Modifier.widthIn(max = 760.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                TagChips(
                    R.string.filters_languages,
                    index.languages,
                    organize.hiddenLanguages,
                    onAll = { tags, hide -> onChange { it.copy(hiddenLanguages = it.hiddenLanguages.all(tags, hide)) } },
                ) { tag ->
                    onChange { it.copy(hiddenLanguages = it.hiddenLanguages.toggled(tag)) }
                }
            }
        }
    }
}

private fun Set<String>.toggled(value: String) = if (value in this) this - value else this + value

/** Every one of [tags] hidden, or shown again: "Hide all", then the one language to keep. */
private fun Set<String>.all(tags: List<String>, hide: Boolean) = if (hide) this + tags else this - tags.toSet()

/** Selected: shown. A tag hidden takes away what carries it, and the lists named with it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TagChips(
    title: Int,
    options: List<ContentTags.Option>,
    hidden: Set<String>,
    onAll: (List<String>, Boolean) -> Unit,
    onToggle: (String) -> Unit,
) {
    if (options.isEmpty()) return
    val tags = options.map { it.tag }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(title), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        TextButton(onClick = { onAll(tags, false) }, enabled = tags.any { it in hidden }) { Text(stringResource(R.string.show_all)) }
        TextButton(onClick = { onAll(tags, true) }, enabled = tags.any { it !in hidden }) { Text(stringResource(R.string.hide_all)) }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { option ->
            FilterChip(
                selected = option.tag !in hidden,
                onClick = { onToggle(option.tag) },
                label = { Text("${option.tag} · ${option.count}") },
            )
        }
    }
}

/** The texts taken out of list names, one more, and how the first lists it changes read before and after. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Removals(organize: Organize, index: CatalogIndex, onChange: ((Organize) -> Organize) -> Unit) {
    var text by remember { mutableStateOf("") }
    Text(stringResource(R.string.removals_title), style = MaterialTheme.typography.titleSmall)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(value = text, onValueChange = { text = it }, singleLine = true, modifier = Modifier.weight(1f))
        OutlinedButton(
            enabled = text.isNotBlank(),
            onClick = {
                val removal = text.trim()
                onChange { it.copy(listNameRemovals = (it.listNameRemovals + removal).distinct()) }
                text = ""
            },
        ) { Text(stringResource(R.string.removal_add)) }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        organize.listNameRemovals.forEach { removal ->
            FilterChip(
                selected = true,
                onClick = { onChange { it.copy(listNameRemovals = it.listNameRemovals - removal) } },
                label = { Text(removal) },
                trailingIcon = { Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.delete)) },
            )
        }
    }
    val preview = (text.trim().takeIf { it.isNotEmpty() }?.let { organize.listNameRemovals + it } ?: organize.listNameRemovals)
    if (preview.isEmpty()) return
    MediaKind.entries.asSequence()
        .flatMap { index[it].listOptions }
        .map { it.originalName to ContentTags.cleanedName(it.originalName, preview) }
        .filter { (before, after) -> before != after }
        .take(PREVIEW_SIZE)
        .forEach { (before, after) -> Text("$before  →  $after", style = MaterialTheme.typography.bodySmall, color = Palette.TextDim) }
}

/** Every list of a kind: shown or hidden, and for films and series whether it is a row of Home. */
@Composable
fun ListsScreen(
    kind: MediaKind,
    organize: Organize,
    index: CatalogIndex,
    onChange: ((Organize) -> Organize) -> Unit,
    onBack: () -> Unit,
) {
    val layout = LocalAppLayout.current
    var query by rememberSaveable { mutableStateOf("") }
    val options = index[kind].listOptions
    val shown = remember(options, query) {
        if (query.isBlank()) options else options.filter { it.name.contains(query.trim(), ignoreCase = true) }
    }
    val keys = shown.map { it.key }
    val title = when (kind) {
        MediaKind.LIVE -> R.string.lists_live
        MediaKind.MOVIE -> R.string.lists_movies
        MediaKind.SERIES -> R.string.lists_series
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(layout.gutter), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item {
            ActionsRow {
                IconButton(onClick = onBack) {
                    Icon(painterResource(R.drawable.ic_back), contentDescription = stringResource(R.string.back))
                }
                Text(stringResource(title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            }
            Text(stringResource(R.string.lists_help), style = MaterialTheme.typography.bodySmall, color = Palette.TextDim)
            // The actions are on the title's row, above.
            CompositionLocalProvider(LocalTopActions provides null) {
                SearchField(
                    query,
                    { query = it },
                    stringResource(R.string.search_lists),
                    Modifier.padding(top = 8.dp).widthIn(max = 760.dp),
                )
            }
            // "Hide all", then the few lists to keep; with a search, only the lists found.
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 4.dp)) {
                val searching = query.isNotBlank()
                TextButton(
                    onClick = { onChange { it.copy(hiddenLists = it.hiddenLists - keys.toSet()) } },
                    enabled = keys.any { it in organize.hiddenLists },
                ) {
                    Text(stringResource(if (searching) R.string.show_these else R.string.show_all))
                }
                TextButton(
                    onClick = { onChange { it.copy(hiddenLists = it.hiddenLists + keys) } },
                    enabled = keys.any { it !in organize.hiddenLists },
                ) {
                    Text(stringResource(if (searching) R.string.hide_these else R.string.hide_all))
                }
            }
        }
        items(shown, key = { it.key }) { option ->
            ListRow(option, organize, onChange)
        }
    }
}

@Composable
private fun ListRow(option: ListOption, organize: Organize, onChange: ((Organize) -> Organize) -> Unit) {
    Row(
        Modifier.widthIn(max = 760.dp).fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(option.name, maxLines = 1)
            val detail = listOfNotNull(option.originalName.takeIf { it != option.name }, option.count.toString())
            Text(detail.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = Palette.TextDim, maxLines = 1)
        }
        if (option.kind != MediaKind.LIVE) {
            FilterChip(
                selected = option.key in organize.homeLists,
                onClick = { onChange { it.toggledHomeList(option.key) } },
                label = { Text(stringResource(R.string.on_home)) },
            )
        }
        Switch(checked = option.key !in organize.hiddenLists, onCheckedChange = { onChange { it.toggledHiddenList(option.key) } })
    }
}

private const val PREVIEW_SIZE = 3
