package me.jstephan.iptv

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import me.jstephan.iptv.data.CatalogCache
import me.jstephan.iptv.data.CatalogIndex
import me.jstephan.iptv.data.GuidePreferences
import me.jstephan.iptv.data.GuideSettings
import me.jstephan.iptv.data.GuideStore
import me.jstephan.iptv.data.IptvClient
import me.jstephan.iptv.data.ProviderStore
import me.jstephan.iptv.data.attempt
import me.jstephan.iptv.model.Catalog
import me.jstephan.iptv.model.Episode
import me.jstephan.iptv.model.MediaItem
import me.jstephan.iptv.model.MediaKind
import me.jstephan.iptv.model.PlaybackRequest
import me.jstephan.iptv.model.Provider
import me.jstephan.iptv.model.ProviderKind

enum class Tab { HOME, MOVIES, SERIES, LIVE, SETTINGS }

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
    private val guideSettings = GuideSettings(application)

    val guidePreferences: StateFlow<GuidePreferences> =
        guideSettings.preferences.stateIn(viewModelScope, SharingStarted.Eagerly, GuidePreferences())
    private var demo: Provider? = null

    val providers: StateFlow<List<Provider>> = store.providers.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val selectedFlow = combine(store.providers, store.selectedId) { list, id ->
        demo ?: list.firstOrNull { it.id == id } ?: list.firstOrNull()
    }.distinctUntilChanged()

    val selected: StateFlow<Provider?> = selectedFlow.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    var catalog by mutableStateOf<CatalogState>(CatalogState.Loading)
        private set

    var tab by mutableStateOf(Tab.HOME)

    /** Detail screens opened over the tabs, the last one on top. */
    val details = mutableStateListOf<MediaItem>()

    var playback by mutableStateOf<PlaybackRequest?>(null)
        private set

    /** A message for a snackbar (a stream that wouldn't start…); cleared once shown. */
    var message by mutableStateOf<String?>(null)

    var client: IptvClient? = null
        private set

    var guide: GuideStore? = null
        private set

    private var loading: Job? = null

    init {
        viewModelScope.launch {
            // A changed guide setting applies at once (a guide turned off is dropped, a new source loaded).
            guidePreferences.collect { refreshGuide(force = false) }
        }
        viewModelScope.launch {
            // The stored providers, not `selected`'s initial null: no "add a provider" flash before they're read.
            selectedFlow.collect { provider -> load(provider) }
        }
    }

    /** The demo mode (screenshots): a made-up provider, nothing saved. */
    fun startDemo() {
        if (demo != null) return
        val provider = Provider(id = "demo", name = "Demo", kind = ProviderKind.DEMO, serverUrl = "")
        demo = provider
        load(provider)
    }

    fun reload() = load(selected.value)

    private fun load(provider: Provider?) {
        loading?.cancel()
        details.clear()
        if (provider == null) {
            client = null
            guide = null
            catalog = CatalogState.NoProvider
            return
        }
        val client = IptvClient.forProvider(provider).also { client = it }
        val guide = GuideStore(viewModelScope, provider, client, getApplication<Application>().cacheDir).also { guide = it }
        catalog = CatalogState.Loading
        loading = viewModelScope.launch {
            // The copy on disk first: the lists show at once, then update when the provider has answered.
            val cached = if (provider.kind == ProviderKind.DEMO) null else cache.load(provider.id)
            if (cached != null && !cached.catalog.isEmpty) {
                catalog = CatalogState.Ready(CatalogIndex.build(cached.catalog), refreshing = true)
                guide.refresh(cached.catalog.items(MediaKind.LIVE), guidePreferences.value)
            }
            val fresh = attempt {
                client.authenticate()
                fetchCatalog(client)
            }
            val freshCatalog = fresh.getOrNull()
            catalog = when {
                freshCatalog != null && !freshCatalog.isEmpty -> {
                    if (provider.kind != ProviderKind.DEMO) launch { cache.save(provider.id, freshCatalog) }
                    if (cached == null) guide.refresh(freshCatalog.items(MediaKind.LIVE), guidePreferences.value)
                    CatalogState.Ready(CatalogIndex.build(freshCatalog))
                }
                cached != null && !cached.catalog.isEmpty -> CatalogState.Ready(CatalogIndex.build(cached.catalog))
                else -> CatalogState.Failed(fresh.exceptionOrNull()?.let { it.message ?: it.javaClass.simpleName } ?: "Empty catalog")
            }
        }
    }

    /** The three lists together; one that fails (no series on this panel) leaves the others. */
    private suspend fun fetchCatalog(client: IptvClient): Catalog = coroutineScope {
        val kinds = MediaKind.entries
        val categories = kinds.map { kind -> async { kind to attempt { client.categories(kind) }.getOrDefault(emptyList()) } }
        val items = kinds.map { kind -> async { kind to attempt { client.items(kind) }.getOrDefault(emptyList()) } }
        Catalog(categories.awaitAll().toMap(), items.awaitAll().toMap())
    }

    /** The guide again, from the cache while it's fresh unless [force]. */
    fun refreshGuide(force: Boolean = true) {
        val ready = catalog as? CatalogState.Ready ?: return
        guide?.refresh(ready.index[MediaKind.LIVE].items, guidePreferences.value, force)
    }

    fun updateGuidePreferences(preferences: GuidePreferences) {
        viewModelScope.launch { guideSettings.update(preferences) }
    }

    fun saveProvider(provider: Provider) {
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

    fun selectProvider(id: String) {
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

    fun play(item: MediaItem, subtitle: String? = null) =
        start(item.name, subtitle, item.takeIf { it.kind == MediaKind.LIVE }) { it.streamUrl(item) }

    fun play(series: MediaItem, episode: Episode, subtitle: String) = start(series.name, subtitle, null) { it.episodeUrl(episode) }

    private fun start(title: String, subtitle: String?, channel: MediaItem?, url: suspend (IptvClient) -> String) {
        val client = client ?: return
        viewModelScope.launch {
            attempt { url(client) }
                .onSuccess { playback = PlaybackRequest(it, title, client.streamHeaders, channel, subtitle) }
                .onFailure { message = it.message ?: it.javaClass.simpleName }
        }
    }

    fun stopPlayback() {
        playback = null
    }
}
