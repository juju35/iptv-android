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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Snackbar
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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

/** Phones and tablets: five sections, Search opening from Home's search bar and each section's header. */
private val touchTabs = tabs.filter { it.tab != Tab.SEARCH }

/** TV's bar: the sections between Search (on their left) and Settings (on the right). */
private val tvTabs = tabs.filter { it.tab != Tab.SEARCH && it.tab != Tab.SETTINGS }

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
    val providers by model.providers.collectAsState()
    val selected by model.selected.collectAsState()
    val menu = remember(providers, selected, model) {
        ProviderMenu(providers, selected, onSelect = model::selectProvider, onManage = { model.tab = Tab.SETTINGS })
    }
    // The night sky behind the headers (and TV's bar, the rails); a film's or series' page has its own art.
    if (model.details.isEmpty()) HeaderBackdrop()
    CompositionLocalProvider(LocalProviderMenu provides menu) {
        when {
            // Google TV's bar along the top: the sections, then Settings and the provider on the right.
            layout.isTv -> Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                TvTopBar(model.tab) { model.tab = it }
                Content(model, Modifier.weight(1f))
            }
            layout.usesRail -> Row(Modifier.fillMaxSize().safeDrawingPadding()) {
                if (layout.width == WidthClass.EXPANDED) ExpandedRail(model.tab) { model.tab = it } else Rail(model.tab) { model.tab = it }
                Column(Modifier.weight(1f)) {
                    Content(model, Modifier.weight(1f))
                    CastBar(model)
                }
            }
            else -> Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                Content(model, Modifier.weight(1f))
                CastBar(model)
                BottomBar(model.tab) { model.tab = it }
            }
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

/**
 * Open foldables, tablets in portrait and phones held sideways: Material 3's rail, the provider as its floating button on top
 * (as on iPhone Duo, above the tabs), then the sections. Search opens from Home and from each section's header.
 */
@Composable
private fun Rail(selected: Tab, onSelect: (Tab) -> Unit) {
    // A phone held sideways is too short for the tabs with their labels: icons only (the chosen tab keeps its label), a smaller
    // button, and the rail scrolls if even that doesn't fit.
    val short = isShortWindow()
    NavigationRail(
        containerColor = Color.Transparent,
        header = { ProviderFab(small = short) },
        modifier = Modifier
            .padding(vertical = if (short) 0.dp else 16.dp)
            .then(if (short) Modifier.verticalScroll(rememberScrollState()) else Modifier),
    ) {
        touchTabs.forEach { item ->
            NavigationRailItem(
                selected = item.tab == selected,
                onClick = { onSelect(item.tab) },
                icon = { Icon(painterResource(item.icon), contentDescription = stringResource(item.label)) },
                label = { Text(stringResource(item.label)) },
                alwaysShowLabel = !short,
            )
        }
    }
}

@Composable
private fun ProviderFab(small: Boolean) {
    val menu = LocalProviderMenu.current ?: return
    val provider = menu.selected ?: return
    val label = stringResource(R.string.change_provider)
    ProviderMenuAnchor(menu) { open ->
        FloatingActionButton(
            onClick = open,
            containerColor = Palette.Accent,
            contentColor = Palette.Background,
            modifier = Modifier
                .padding(bottom = if (small) 4.dp else 16.dp)
                .size(if (small) 40.dp else 56.dp)
                .semantics { contentDescription = label },
        ) {
            Text(providerInitials(provider.name), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }
    }
}

/**
 * Tablets in landscape: Material 3's expanded rail, the app's logo and name, the provider as an extended button above the
 * sections, then the sections with their labels beside their icons.
 */
@Composable
private fun ExpandedRail(selected: Tab, onSelect: (Tab) -> Unit) {
    Column(
        Modifier
            .width(240.dp)
            .fillMaxHeight()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp).height(48.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            AppLogo(28.dp)
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold)
        }
        ProviderButton()
        touchTabs.forEach { item ->
            NavigationDrawerItem(
                label = { Text(stringResource(item.label)) },
                icon = { Icon(painterResource(item.icon), contentDescription = null) },
                selected = item.tab == selected,
                onClick = { onSelect(item.tab) },
                colors = NavigationDrawerItemDefaults.colors(
                    selectedContainerColor = Palette.SurfaceHigh,
                    unselectedContainerColor = Color.Transparent,
                    selectedIconColor = Palette.Text,
                    unselectedIconColor = Palette.TextDim,
                    selectedTextColor = Palette.Text,
                    unselectedTextColor = Palette.TextDim,
                ),
            )
        }
    }
}

/** The expanded rail's provider: its avatar and name, and the menu to switch. */
@Composable
private fun ProviderButton() {
    val menu = LocalProviderMenu.current ?: return
    val provider = menu.selected ?: return
    val label = stringResource(R.string.change_provider)
    ProviderMenuAnchor(menu) { open ->
        Row(
            Modifier
                .padding(vertical = 8.dp)
                .fillMaxWidth()
                .height(56.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(Palette.SurfaceHigh)
                .clickable(role = Role.Button, onClickLabel = label, onClick = open)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Initials(provider.name, 32.dp)
            Text(
                provider.name,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Icon(painterResource(R.drawable.ic_down), contentDescription = null, tint = Palette.TextDim)
        }
    }
}

/**
 * Android TV: Google TV's bar. The logo, Search and the sections from the left; Settings and the provider on the right. The
 * focus is a white pill, the section on screen is in bold with a line under it.
 */
@Composable
private fun TvTopBar(selected: Tab, onSelect: (Tab) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 48.dp, end = 48.dp, top = 24.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        AppLogo(40.dp)
        Text(
            stringResource(R.string.app_name),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.ExtraBold,
            modifier = Modifier.padding(start = 4.dp, end = 32.dp),
        )
        TvIcon(Tab.SEARCH, selected, onSelect)
        tvTabs.forEach { item ->
            val label = stringResource(item.label)
            TvBarItem(item.tab == selected, { onSelect(item.tab) }, label) { color ->
                Text(
                    label,
                    color = color,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = if (item.tab == selected) FontWeight.Bold else FontWeight.Medium,
                    modifier = Modifier.padding(horizontal = 20.dp),
                )
            }
        }
        Spacer(Modifier.weight(1f))
        TvIcon(Tab.SETTINGS, selected, onSelect)
        LocalProviderMenu.current?.let { menu ->
            val provider = menu.selected ?: return@let
            ProviderMenuAnchor(menu) { open ->
                TvBarItem(selected = false, onClick = open, label = stringResource(R.string.change_provider)) {
                    Box(Modifier.padding(8.dp)) { Initials(provider.name, 40.dp) }
                }
            }
        }
    }
}

@Composable
private fun TvIcon(tab: Tab, selected: Tab, onSelect: (Tab) -> Unit) {
    val item = tabs.first { it.tab == tab }
    TvBarItem(tab == selected, { onSelect(tab) }, stringResource(item.label)) { color ->
        Icon(painterResource(item.icon), contentDescription = null, tint = color, modifier = Modifier.padding(horizontal = 16.dp))
    }
}

@Composable
private fun BottomBar(selected: Tab, onSelect: (Tab) -> Unit) {
    NavigationBar(containerColor = Palette.Surface) {
        touchTabs.forEach { item ->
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
    // The actions at the end of the screens' top row (search field, title); on a film's or series' page, and the Welcome and
    // load failed messages, in the corner.
    val inline = model.tab == Tab.SETTINGS || model.catalog is CatalogState.Ready && model.details.isEmpty()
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
    // Settings in one place whatever the lists' state (Loading, the only state shown elsewhere by the splash, included):
    // moving between the branches below, as the lists finished loading, reset it and closed the provider being added.
    if (model.tab == Tab.SETTINGS || model.catalog is CatalogState.Loading) {
        SettingsScreen(model)
        return
    }
    when (val state = model.catalog) {
        CatalogState.Loading -> Unit
        CatalogState.NoProvider -> Welcome { model.tab = Tab.SETTINGS }
        is CatalogState.Failed -> {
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
                model.tab == Tab.HOME -> HomeScreen(
                    state.index,
                    resume,
                    onOpen = model::open,
                    onDismiss = dismiss,
                    onSearch = { model.tab = Tab.SEARCH },
                    onTab = { model.tab = it },
                )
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
