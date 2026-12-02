package me.jstephan.iptv.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Snackbar
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.jstephan.iptv.AppViewModel
import me.jstephan.iptv.CatalogState
import me.jstephan.iptv.R
import me.jstephan.iptv.Tab
import me.jstephan.iptv.data.PlaybackProgress
import me.jstephan.iptv.model.MediaKind
import me.jstephan.iptv.player.CastController

private data class TabItem(val tab: Tab, @StringRes val label: Int, @DrawableRes val icon: Int)

private val tabs = listOf(
    TabItem(Tab.HOME, R.string.tab_home, R.drawable.ic_home),
    TabItem(Tab.MOVIES, R.string.tab_movies, R.drawable.ic_movies),
    TabItem(Tab.SERIES, R.string.tab_series, R.drawable.ic_series),
    TabItem(Tab.LIVE, R.string.tab_live, R.drawable.ic_live),
    TabItem(Tab.SEARCH, R.string.search, R.drawable.ic_search),
    TabItem(Tab.SETTINGS, R.string.tab_settings, R.drawable.ic_settings),
)

/** The screens' background in the icon's colours: the dark indigo with two faint violet glows. */
private val backdrop = Modifier
    .background(Palette.Background)
    .background(Brush.radialGradient(listOf(Color(0x4D5C2CD9), Color.Transparent), center = Offset.Zero, radius = 1400f))

@Composable
fun IptvApp(model: AppViewModel, isTv: Boolean) {
    IptvTheme {
        val fold = rememberFold()
        BoxWithConstraints(Modifier.fillMaxSize().then(backdrop)) {
            val layout = AppLayout.of(maxWidth.value, isTv, fold)
            CompositionLocalProvider(LocalAppLayout provides layout) {
                val playback = model.playback
                when {
                    playback != null -> PlayerScreen(model, playback)
                    // The first load: the icon across the whole screen, as on iptv for Apple (Settings stay reachable).
                    model.catalog is CatalogState.Loading && model.tab != Tab.SETTINGS -> SplashScreen(model) { model.tab = Tab.SETTINGS }
                    else -> Screens(model, layout)
                }
            }
        }
    }
}

@Composable
private fun Screens(model: AppViewModel, layout: AppLayout) {
    BackHandler(enabled = model.details.isNotEmpty()) { model.back() }
    BackHandler(enabled = model.details.isEmpty() && model.tab != Tab.HOME) { model.tab = Tab.HOME }
    if (layout.usesRail) {
        Row(Modifier.fillMaxSize().safeDrawingPadding()) {
            Rail(model.tab, layout.isTv) { model.tab = it }
            Column(Modifier.weight(1f)) {
                Content(model, Modifier.weight(1f))
                CastBar(model)
            }
        }
    } else {
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            Content(model, Modifier.weight(1f))
            CastBar(model)
            BottomBar(model.tab) { model.tab = it }
        }
    }
    MessageSnackbar(model)
}

/**
 * Phones and tablets: "Updating lists…" (a spinner) and the Cast button, at the end of the screen's search field, so they take
 * no row of their own. Null on TV (no Cast, and the focus would stop on them) and when there is nothing to show.
 */
@Composable
private fun rememberTopActions(model: AppViewModel, layout: AppLayout): (@Composable () -> Unit)? {
    val refreshing = (model.catalog as? CatalogState.Ready)?.refreshing == true
    if (layout.isTv || !refreshing && !model.cast.isSupported) return null
    val cast = model.cast
    return remember<@Composable () -> Unit>(refreshing, cast) { { TopActions(refreshing, cast) } }
}

@Composable
private fun TopActions(refreshing: Boolean, cast: CastController) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (refreshing) {
            val label = stringResource(R.string.refreshing)
            Box(Modifier.size(40.dp).semantics { contentDescription = label }, Alignment.Center) {
                CircularProgressIndicator(strokeWidth = 2.dp, color = Palette.TextDim, modifier = Modifier.size(18.dp))
            }
        }
        CastButton(cast)
    }
}

/** A phone's Home: Search isn't in its bottom bar, so a field that opens it, with the actions at its end. */
@Composable
private fun HomeSearch(onOpen: () -> Unit) {
    val layout = LocalAppLayout.current
    Row(
        Modifier.fillMaxWidth().padding(start = layout.gutter, end = layout.gutter, top = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier
                .weight(1f)
                .height(56.dp)
                .clip(RoundedCornerShape(28.dp))
                .background(Palette.Surface)
                .clickable(onClick = onOpen)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(painterResource(R.drawable.ic_search), contentDescription = null, tint = Palette.TextDim)
            Text(stringResource(R.string.search_everything), color = Palette.TextDim, maxLines = 1)
        }
        LocalTopActions.current?.invoke()
    }
}

@Composable
private fun Rail(selected: Tab, isTv: Boolean, onSelect: (Tab) -> Unit) {
    // A phone held sideways is too short for six tabs with their labels: icons only (the chosen tab keeps its label),
    // packed from the top, and the rail scrolls if even that doesn't fit.
    val short = !isTv && isShortWindow()
    NavigationRail(
        containerColor = Color.Transparent,
        modifier = Modifier
            .padding(vertical = if (isTv) 24.dp else if (short) 0.dp else 8.dp)
            .then(if (short) Modifier.verticalScroll(rememberScrollState()) else Modifier),
    ) {
        if (!short) Spacer(Modifier.weight(1f))
        tabs.forEach { item ->
            NavigationRailItem(
                selected = item.tab == selected,
                onClick = { onSelect(item.tab) },
                icon = { Icon(painterResource(item.icon), contentDescription = stringResource(item.label)) },
                label = { Text(stringResource(item.label)) },
                alwaysShowLabel = !isTv && !short,
            )
        }
        if (!short) Spacer(Modifier.weight(1f))
    }
}

@Composable
private fun BottomBar(selected: Tab, onSelect: (Tab) -> Unit) {
    NavigationBar(containerColor = Palette.Surface) {
        // Five at most on a phone: Search opens from Home.
        tabs.filter { it.tab != Tab.SEARCH }.forEach { item ->
            NavigationBarItem(
                selected = item.tab == selected,
                onClick = { onSelect(item.tab) },
                icon = { Icon(painterResource(item.icon), contentDescription = null) },
                label = { Text(stringResource(item.label)) },
            )
        }
    }
}

@Composable
private fun Content(model: AppViewModel, modifier: Modifier) {
    val scope = rememberCoroutineScope()
    val layout = LocalAppLayout.current
    val actions = rememberTopActions(model, layout)
    val ready = model.catalog is CatalogState.Ready && model.details.isEmpty()
    // The screens with a search field at the top (and a phone's Home) put the actions at its end; the others, in the corner.
    val inline = ready && when (model.tab) {
        Tab.HOME -> !layout.usesRail
        Tab.SETTINGS -> false
        else -> true
    }
    Box(modifier.fillMaxSize()) {
        CompositionLocalProvider(LocalTopActions provides actions.takeIf { inline }) { Screen(model, scope) }
        if (!inline && actions != null) Box(Modifier.align(Alignment.TopEnd).padding(top = 4.dp, end = 4.dp)) { actions() }
        // TV: no Cast, and "Updating lists…" at the bottom, where no search field is.
        if ((model.catalog as? CatalogState.Ready)?.refreshing == true && layout.isTv) {
            Refreshing(Modifier.align(Alignment.BottomEnd).padding(24.dp))
        }
    }
}

@Composable
private fun Screen(model: AppViewModel, scope: CoroutineScope) {
    when (val state = model.catalog) {
        // Loading shows here only in Settings: elsewhere IptvApp shows the splash, full screen.
        CatalogState.Loading -> SettingsScreen(model)
        CatalogState.NoProvider -> if (model.tab == Tab.SETTINGS) SettingsScreen(model) else Welcome { model.tab = Tab.SETTINGS }
        is CatalogState.Failed -> if (model.tab == Tab.SETTINGS) {
            SettingsScreen(model)
        } else {
            Centered {
                Text(stringResource(R.string.load_failed), style = MaterialTheme.typography.titleMedium)
                Text(state.message, color = Palette.TextDim, textAlign = TextAlign.Center)
                Button(onClick = model::reload) { Text(stringResource(R.string.retry)) }
            }
        }
        is CatalogState.Ready -> {
            val detail = model.details.lastOrNull()
            // Off Continue watching: the film, or the series with all its episodes.
            val dismiss: (PlaybackProgress) -> Unit = { scope.launch { model.progressStore.dismiss(it.itemId) } }
            val resume = model.progressStore.continueWatching(model.providerId)
            when {
                detail != null -> DetailScreen(model, detail)
                model.tab == Tab.HOME -> Column {
                    if (!LocalAppLayout.current.usesRail) HomeSearch { model.tab = Tab.SEARCH }
                    HomeScreen(state.index, resume, onOpen = model::open, onDismiss = dismiss)
                }
                model.tab == Tab.MOVIES || model.tab == Tab.SERIES -> BrowseScreen(
                    state.index[if (model.tab == Tab.MOVIES) MediaKind.MOVIE else MediaKind.SERIES],
                    resume,
                    state.index.myList,
                    onOpen = model::open,
                    onDismiss = dismiss,
                )
                model.tab == Tab.SEARCH -> SearchScreen(
                    state.index,
                    model.demoQuery,
                    onOpen = model::open,
                    onPlay = { channel, channels -> model.play(channel, channels) },
                )
                model.tab == Tab.LIVE -> {
                    val myChannels = state.index.myList.filter { it.kind == MediaKind.LIVE }
                    LiveScreen(model, state.index[MediaKind.LIVE], myChannels)
                }
                else -> SettingsScreen(model)
            }
        }
    }
}

/** "Updating lists…": the lists on screen are the copy on the device while they download again from the provider. */
@Composable
private fun Refreshing(modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        CircularProgressIndicator(strokeWidth = 2.dp, color = Palette.TextDim, modifier = Modifier.size(14.dp))
        Text(stringResource(R.string.refreshing), style = MaterialTheme.typography.labelMedium, color = Palette.TextDim, maxLines = 1)
    }
}

@Composable
private fun Welcome(onAdd: () -> Unit) {
    Centered {
        Text(stringResource(R.string.welcome_title), style = MaterialTheme.typography.headlineSmall)
        Text(stringResource(R.string.welcome_body), color = Palette.TextDim, textAlign = TextAlign.Center)
        Button(onClick = onAdd) { Text(stringResource(R.string.add_provider)) }
    }
}

@Composable
fun Centered(content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) { content() }
}

@Composable
private fun MessageSnackbar(model: AppViewModel) {
    val message = model.message ?: return
    LaunchedEffect(message) {
        delay(4000)
        model.message = null
    }
    Box(Modifier.fillMaxSize().padding(bottom = 96.dp), contentAlignment = Alignment.BottomCenter) {
        Snackbar(modifier = Modifier.padding(16.dp)) { Text(stringResource(R.string.playback_error, message)) }
    }
}
