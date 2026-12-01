package me.jstephan.iptv

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import me.jstephan.iptv.data.EncryptedDns
import me.jstephan.iptv.data.GuidePreferences
import me.jstephan.iptv.data.GuideSettings
import me.jstephan.iptv.data.MetadataCache
import me.jstephan.iptv.data.MetadataPreferences
import me.jstephan.iptv.data.MetadataSettings
import me.jstephan.iptv.data.Organize
import me.jstephan.iptv.data.OrganizeSettings
import me.jstephan.iptv.data.PlayerEngine
import me.jstephan.iptv.data.PlayerSettings
import me.jstephan.iptv.data.TitleExtrasLoader
import me.jstephan.iptv.data.Tmdb

/** The app's settings as state, and their changes saved. */
class AppSettings(application: Application, private val scope: CoroutineScope) {
    private val guideSettings = GuideSettings(application)
    private val playerSettings = PlayerSettings(application)
    private val organizeSettings = OrganizeSettings(application)
    private val metadataSettings = MetadataSettings(application)

    val guide: StateFlow<GuidePreferences> = guideSettings.preferences.stateIn(scope, SharingStarted.Eagerly, GuidePreferences())

    val organize: StateFlow<Organize> = organizeSettings.values.stateIn(scope, SharingStarted.Eagerly, Organize())

    /** The filters as saved: [organize] holds the defaults until the file is read, and lists indexed then lost them. */
    suspend fun savedOrganize(): Organize = organizeSettings.values.first()

    /** Applied to TMDB, the metadata cache and the resolver as soon as read, before the catalogue loads. */
    val metadata: StateFlow<MetadataPreferences> = metadataSettings.preferences
        .onEach { preferences ->
            Tmdb.apiKey = preferences.tmdbKey.ifBlank { null }
            MetadataCache.limitMb = preferences.cacheLimitMb
            EncryptedDns.apply(preferences.dns, preferences.customDnsUrl)
        }
        .stateIn(scope, SharingStarted.Eagerly, MetadataPreferences())

    var playerEngine by mutableStateOf(PlayerEngine.AUTO)
        private set

    init {
        scope.launch { playerSettings.engine.collect { playerEngine = it } }
    }

    fun updateGuide(preferences: GuidePreferences) {
        scope.launch { guideSettings.update(preferences) }
    }

    fun choosePlayerEngine(engine: PlayerEngine) {
        scope.launch { playerSettings.setEngine(engine) }
    }

    fun updateMetadata(preferences: MetadataPreferences) {
        val keyChanged = preferences.tmdbKey.trim() != metadata.value.tmdbKey
        scope.launch {
            metadataSettings.update(preferences)
            if (keyChanged) TitleExtrasLoader.reset()
        }
    }

    fun updateOrganize(transform: (Organize) -> Organize) {
        scope.launch { organizeSettings.update(transform) }
    }
}
