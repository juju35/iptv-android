package me.jstephan.iptv

import android.app.Application
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import kotlinx.coroutines.withTimeoutOrNull
import me.jstephan.iptv.data.AppClock
import me.jstephan.iptv.data.CatalogCache
import me.jstephan.iptv.data.CatalogIndex
import me.jstephan.iptv.data.EncryptedDns
import me.jstephan.iptv.data.GoogleSync
import me.jstephan.iptv.data.GuideStore
import me.jstephan.iptv.data.IptvClient
import me.jstephan.iptv.data.Organize
import me.jstephan.iptv.data.PlaybackProgress
import me.jstephan.iptv.data.ProgressStore
import me.jstephan.iptv.data.ProviderStore
import me.jstephan.iptv.data.attempt
import me.jstephan.iptv.data.redacted
import me.jstephan.iptv.model.Catalog
import me.jstephan.iptv.model.Episode
import me.jstephan.iptv.model.MediaItem
import me.jstephan.iptv.model.MediaKind
import me.jstephan.iptv.model.PlaybackRequest
import me.jstephan.iptv.model.ProgressContext
import me.jstephan.iptv.model.Provider
import me.jstephan.iptv.model.ProviderKind
import me.jstephan.iptv.player.CastController
import me.jstephan.iptv.tv.TvHome

/** SEARCH: in the rail (tablets, TV); on phones, a button over Home opens it. */
enum class Tab { HOME, MOVIES, SERIES, LIVE, SEARCH, SETTINGS }

sealed interface CatalogState {
    data object NoProvider : CatalogState
    data object Loading : CatalogState

    /** [refreshing]: shown from the on-disk copy while the provider's lists download again. */
    data class Ready(val index: CatalogIndex, val refreshing: Boolean = false) : CatalogState
    data class Failed(val message: String) : CatalogState
}

/** The app's state: providers, the selected provider's catalog, navigation and what plays. */
class AppViewModel(application: Application) : AndroidViewModel(application) {
    private val store = ProviderStore(application)
    private val cache = CatalogCache(application.cacheDir)
    val settings = AppSettings(application, viewModelScope)

    /** Watched positions of films and episodes. */
    val progressStore = ProgressStore(application.filesDir)
    val progress: Map<String, PlaybackProgress> get() = progressStore.entries

    private var demo: Provider? = null

    /** The demo mode: made-up titles, so no metadata is looked up for them (and the screenshots stay the same). */
    val isDemo: Boolean get() = demo != null

    /** Providers, settings, lists and progress through the Google account; off in the demo. */
    val sync = GoogleSync(application, viewModelScope, progressStore, isPaused = { demo != null })

    /** An item to open once its provider's catalogue is ready (`iptv://item/<id>`, from Android TV's home screen). */
    var pendingLink by mutableStateOf<Pair<String, Boolean>?>(null)

    /** The demo's search, typed already for its screenshot (`--es query …`). */
    var demoQuery = ""

    /** The player shrunk to picture-in-picture: only the picture shows. */
    var isInPictureInPicture by mutableStateOf(false)

    /** A connected Chromecast plays what's chosen instead of this device. */
    val cast = CastController()

    val providers: StateFlow<List<Provider>> = store.providers.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val selectedFlow = combine(store.providers, store.selectedId) { list, id ->
        demo ?: list.firstOrNull { it.id == id } ?: list.firstOrNull()
    }.distinctUntilChanged()

    val selected: StateFlow<Provider?> = selectedFlow.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    var catalog by mutableStateOf<CatalogState>(CatalogState.Loading)
        private set

    private var shownTab by mutableStateOf(Tab.HOME)

    /** Detail screens opened over the tabs, the last one on top. */
    val details = mutableStateListOf<MediaItem>()

    /** The tab on screen. Choosing one (the one on screen too) closes the detail pages opened over it, as on iptv for Apple. */
    var tab: Tab
        get() = shownTab
        set(value) {
            details.clear()
            shownTab = value
        }

    var playback by mutableStateOf<PlaybackRequest?>(null)
        private set

    /**
     * A stream being asked for, before [playback] is set: Live TV's preview lets go of its own stream at once, since portals
     * often allow a single one (as iptv for Apple pauses its preview while resolving).
     */
    var isPreparingPlayback by mutableStateOf(false)
        private set

    /** The provider whose lists are on screen (the demo's included, which isn't among the stored ones). */
    val providerId: String? get() = demo?.id ?: selected.value?.id

    private var shownMessage by mutableStateOf<String?>(null)

    /** A message for a snackbar (a stream that wouldn't start…), without the account in it; cleared once shown. */
    var message: String?
        get() = shownMessage
        set(value) {
            shownMessage = value?.redacted(selected.value)
        }

    var client: IptvClient? = null
        private set

    var guide: GuideStore? = null
        private set

    private var loading: Job? = null

    /** The guide's downloads for the provider on screen: cancelled when another is chosen (a full XMLTV runs for minutes). */
    private var guideJob: Job? = null

    /** The catalog on screen, as the provider sent it: indexed again when the filters change. */
    private var shown: Catalog? = null

    private suspend fun index(catalog: Catalog, provider: Provider, previous: CatalogIndex? = null, organize: Organize? = null) =
        CatalogIndex.build(catalog, organize ?: settings.savedOrganize(), provider.id, previous)

    init {
        cast.start(application)
        cast.onError = { message = it }
        viewModelScope.launch {
            progressStore.load()
            sync.start()
        }
        viewModelScope.launch {
            // A changed guide setting applies at once (a guide turned off is dropped, a new source loaded).
            settings.guide.collect { refreshGuide(force = false) }
        }
        viewModelScope.launch {
            // A filter changed: the lists on screen again, without downloading them.
            settings.organize.drop(1).collectLatest { organize ->
                val ready = catalog as? CatalogState.Ready ?: return@collectLatest
                val catalogShown = shown ?: return@collectLatest
                val provider = selected.value ?: return@collectLatest
                // A list a filter can't index stays as it was rather than taking the app down.
                attempt { index(catalogShown, provider, previous = ready.index, organize = organize) }
                    .onSuccess { built ->
                        // Applied to the state as it is now, and only to the lists it was built from: the download may
                        // have finished meanwhile (copying the old state put back "Updating lists…" for good).
                        val current = catalog as? CatalogState.Ready
                        if (current != null && shown === catalogShown) catalog = current.copy(index = built)
                    }
            }
        }
        viewModelScope.launch {
            // A home screen card: its item's page, or the channel playing, once the lists are loaded.
            snapshotFlow { pendingLink to (catalog as? CatalogState.Ready)?.index }.collect { (link, index) ->
                val (id, shouldPlay) = link ?: return@collect
                // Item ids start with their provider's: that provider's lists first.
                val provider = demo?.takeIf { id.startsWith(it.id) } ?: store.providers.first().firstOrNull { id.startsWith(it.id) }
                if (provider == null) {
                    pendingLink = null
                    return@collect
                }
                if (selected.value?.id != provider.id) {
                    store.select(provider.id)
                    return@collect
                }
                index ?: return@collect
                pendingLink = null
                val item = MediaKind.entries.firstNotNullOfOrNull { kind -> index[kind].items.firstOrNull { it.id == id } }
                    ?: progressStore.entries.values.firstOrNull { it.itemId == id }?.item
                    ?: return@collect
                details.clear()
                if (shouldPlay && item.kind != MediaKind.SERIES) play(item) else open(item)
            }
        }
        viewModelScope.launch {
            // Android TV's home screen: Continue watching and My list, a moment after they change.
            if (!TvHome.isSupported(application)) return@launch
            // Not while playing: progress moves every 10 s, the row gets the position once playback ends.
            snapshotFlow {
                val idle = playback == null && cast.current == null
                Triple(idle, progressStore.continueWatching(providerId), (catalog as? CatalogState.Ready)?.index?.myList)
            }
                .distinctUntilChanged()
                .collectLatest { (idle, continueWatching, myList) ->
                    if (!idle) return@collectLatest
                    delay(TV_HOME_DELAY_MILLIS)
                    attempt { TvHome.publishWatchNext(application, continueWatching) }
                    myList?.let { attempt { TvHome.publishMyList(application, it) } }
                }
        }
        viewModelScope.launch {
            // The stored providers, not `selected`'s initial null: no "add a provider" flash before they're read.
            selectedFlow.collect { provider -> load(provider) }
        }
    }

    /** The demo mode (screenshots): a made-up provider, nothing saved. */
    fun startDemo() {
        AppClock.freezeForDemo()
        if (demo != null) return
        val provider = Provider(id = "demo", name = "Demo", kind = ProviderKind.DEMO, serverUrl = "")
        demo = provider
        load(provider)
    }

    fun reload() = load(selected.value)

    private fun load(provider: Provider?) {
        loading?.cancel()
        guideJob?.cancel()
        details.clear()
        shown = null
        if (provider == null) {
            client = null
            guide = null
            catalog = CatalogState.NoProvider
            return
        }
        val client = IptvClient.forProvider(provider).also { client = it }
        val guideScope = viewModelScope + SupervisorJob(viewModelScope.coroutineContext.job).also { guideJob = it }
        val guide = GuideStore(guideScope, provider, client, getApplication<Application>().cacheDir).also { guide = it }
        catalog = CatalogState.Loading
        loading = viewModelScope.launch {
            // Whatever a provider's lists hold, a failure shows as one (Retry) instead of closing the app.
            attempt {
                // The copy on disk first: the lists show at once, then update when the provider has answered.
                val cached = if (provider.kind == ProviderKind.DEMO) null else cache.load(provider.id)
                if (cached != null && !cached.catalog.isEmpty) {
                    shown = cached.catalog
                    catalog = CatalogState.Ready(index(cached.catalog, provider), refreshing = true)
                    guide.refresh(cached.catalog.items(MediaKind.LIVE), settings.guide.value)
                }
                val fresh = attempt {
                    client.authenticate()
                    fetchCatalog(client)
                }
                val freshCatalog = fresh.getOrNull()?.completedWith(cached?.catalog)
                catalog = when {
                    freshCatalog != null && !freshCatalog.isEmpty -> {
                        if (provider.kind != ProviderKind.DEMO) launch { cache.save(provider.id, freshCatalog) }
                        if (cached == null) guide.refresh(freshCatalog.items(MediaKind.LIVE), settings.guide.value)
                        shown = freshCatalog
                        CatalogState.Ready(index(freshCatalog, provider))
                    }
                    cached != null && !cached.catalog.isEmpty -> CatalogState.Ready(index(cached.catalog, provider))
                    else -> CatalogState.Failed(
                        fresh.exceptionOrNull()?.let { it.message ?: it.javaClass.simpleName }?.redacted(provider) ?: "Empty catalog",
                    )
                }
            }.onFailure { catalog = CatalogState.Failed((it.message ?: it.javaClass.simpleName).redacted(provider)) }
        }
    }

    /** The three lists together; one that fails (no series on this panel) leaves the others. */
    private suspend fun fetchCatalog(client: IptvClient): Catalog = coroutineScope {
        val kinds = MediaKind.entries
        // A list that never finishes (a portal trickling its answer) is given up: the copy on disk stands in for it
        // ([Catalog.completedWith]) rather than "Updating lists…" staying on screen.
        val categories = kinds.map { kind ->
            async { kind to (withTimeoutOrNull(LIST_TIMEOUT_MILLIS) { attempt { client.categories(kind) }.getOrNull() }.orEmpty()) }
        }
        val items = kinds.map { kind ->
            async { kind to (withTimeoutOrNull(LIST_TIMEOUT_MILLIS) { attempt { client.items(kind) }.getOrNull() }.orEmpty()) }
        }
        Catalog(categories.awaitAll().toMap(), items.awaitAll().toMap())
    }

    /** The guide again, from the cache while it's fresh unless [force]. */
    fun refreshGuide(force: Boolean = true) {
        val ready = catalog as? CatalogState.Ready ?: return
        guide?.refresh(ready.index[MediaKind.LIVE].items, settings.guide.value, force)
    }

    fun saveProvider(provider: Provider) {
        // A new provider: straight to its loading screen, then its lists (an edited one stays in Settings).
        if (provider.id != selected.value?.id) tab = Tab.HOME
        viewModelScope.launch {
            store.save(provider)
            store.select(provider.id)
        }
    }

    fun deleteProvider(id: String) {
        viewModelScope.launch {
            store.delete(id)
            cache.remove(id)
        }
    }

    /** Another provider: straight to its loading screen (the splash), then its Home, as on iptv for Apple. */
    fun selectProvider(id: String) {
        if (id != selected.value?.id) tab = Tab.HOME
        viewModelScope.launch { store.select(id) }
    }

    fun open(item: MediaItem) {
        details += item
    }

    fun back(): Boolean {
        if (details.isEmpty()) return false
        details.removeAt(details.lastIndex)
        return true
    }

    /** The channels around the one playing (its list), zapped through in the player. */
    var liveQueue by mutableStateOf<List<MediaItem>>(emptyList())
        private set

    /** The stream being asked for: cancelled by the next one. */
    private var starting: Job? = null

    /** The series playing and its episodes in order, for the next one. */
    private var episodeQueue: Pair<MediaItem, List<Episode>>? = null

    /** A channel (with the list it was picked from), or a film from where it was left unless [fromStart]. */
    fun play(item: MediaItem, queue: List<MediaItem>? = null, fromStart: Boolean = false) {
        if (item.kind == MediaKind.LIVE) {
            if (queue != null) liveQueue = queue
            start(item.name, null, channel = item) { it.streamUrl(item) }
            return
        }
        val key = PlaybackProgress.movieKey(item)
        val resumeAt = progress[key]?.takeIf { it.isResumable && !fromStart }?.positionMillis ?: 0
        start(item.name, item.year, startAt = resumeAt, context = ProgressContext(key, item)) { it.streamUrl(item) }
    }

    /** An episode, from where it was left unless [fromStart]; [episodes] are the series' in order. */
    fun play(series: MediaItem, episode: Episode, episodes: List<Episode>, fromStart: Boolean = false) {
        episodeQueue = series to episodes
        val key = PlaybackProgress.episodeKey(series, episode.id)
        val resumeAt = progress[key]?.takeIf { it.isResumable && !fromStart }?.positionMillis ?: 0
        val next = episodes.getOrNull(episodes.indexOfFirst { it.id == episode.id } + 1)
        val app = getApplication<Application>()
        start(
            title = series.name,
            subtitle = listOf(app.episodeLabel(episode), episode.title).filter { it.isNotEmpty() }.joinToString(" · "),
            startAt = resumeAt,
            context = ProgressContext(key, series, episode.id, episode.season, episode.number),
            nextLabel = next?.let { app.episodeLabel(it) },
        ) { it.episodeUrl(episode) }
    }

    fun playNextEpisode() {
        val (series, episodes) = episodeQueue ?: return stopPlayback()
        val current = (playback ?: cast.current)?.progress?.episodeId
        val next = episodes.getOrNull(episodes.indexOfFirst { it.id == current } + 1) ?: return stopPlayback()
        play(series, next, episodes, fromStart = true)
    }

    /** The channel [step] places away in the list it was picked from (wrapping around). */
    fun zap(step: Int) {
        val current = (playback ?: cast.current)?.channel ?: return
        val queue = liveQueue.ifEmpty { return }
        val index = queue.indexOfFirst { it.id == current.id }
        play(queue[Math.floorMod(index + step, queue.size)])
    }

    private fun start(
        title: String,
        subtitle: String?,
        channel: MediaItem? = null,
        startAt: Long = 0,
        context: ProgressContext? = null,
        nextLabel: String? = null,
        url: suspend (IptvClient) -> String,
    ) {
        val client = client ?: return
        // One stream asked for at a time: zapping twice quickly, the first answer arriving last no longer wins.
        starting?.cancel()
        isPreparingPlayback = true
        starting = viewModelScope.launch {
            attempt { url(client) }
                .also { isPreparingPlayback = false }
                .onSuccess {
                    val vlcUrl = EncryptedDns.playableByVlc(it).takeIf { address -> address != it }
                    val request = PlaybackRequest(
                        url = it,
                        title = title,
                        headers = client.streamHeaders,
                        channel = channel,
                        subtitle = subtitle,
                        startPositionMillis = startAt,
                        progress = context,
                        nextLabel = nextLabel,
                        vlcUrl = vlcUrl,
                    )
                    if (!cast.load(request)) playback = request
                }
                .onFailure { message = it.message ?: it.javaClass.simpleName }
        }
    }

    fun saveProgress(request: PlaybackRequest, positionMillis: Long, durationMillis: Long) {
        val context = request.progress ?: return
        if (durationMillis <= 0 || positionMillis <= 0) return
        viewModelScope.launch {
            progressStore.record(
                PlaybackProgress(
                    key = context.key,
                    itemId = context.item.id,
                    episodeId = context.episodeId,
                    season = context.season,
                    episode = context.episode,
                    positionMillis = positionMillis,
                    durationMillis = durationMillis,
                    updatedAtMillis = System.currentTimeMillis(),
                    item = context.item,
                ),
            )
        }
    }

    /** A Chromecast connected while playing here: it goes on there, where it was. */
    fun castFromPlayer(request: PlaybackRequest, positionMillis: Long) {
        if (cast.load(request.copy(startPositionMillis = if (request.isLive) 0 else positionMillis))) stopPlayback()
    }

    fun stopPlayback() {
        playback = null
        sync.requestSync(onlyIfChanged = true)
    }
}

private const val TV_HOME_DELAY_MILLIS = 2_000L

/** How long one list (a kind's categories or items) may take to download before the copy on disk is kept. */
private const val LIST_TIMEOUT_MILLIS = 300_000L

/** "S1 · E4", localised. */
fun Context.episodeLabel(episode: Episode): String = getString(R.string.episode_line, episode.season, episode.number)
