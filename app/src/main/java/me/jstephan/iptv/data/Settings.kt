package me.jstephan.iptv.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

/** The app's settings file, on the device. */
/** A file damaged (the device switched off mid-write) starts over empty instead of failing every launch. */
internal val Context.settings: DataStore<Preferences> by preferencesDataStore(
    name = "settings",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

/** How the programme guide is fetched. */
data class GuidePreferences(
    /** How long the provider's whole guide is used before downloading it again; 0 turns it off (short guides only). */
    val lifetimeHours: Int = 12,
    val fallback: FallbackSource = FallbackSource.COMPLETE,
    val customUrl: String = "",
) {
    companion object {
        val lifetimes = listOf(0, 3, 6, 12, 24, 72)
    }
}

class GuideSettings(context: Context) {
    private val store = context.applicationContext.settings

    val preferences: Flow<GuidePreferences> = store.data.map { values ->
        GuidePreferences(
            lifetimeHours = values[LIFETIME] ?: GuidePreferences().lifetimeHours,
            fallback = FallbackSource.of(values[FALLBACK]),
            customUrl = values[CUSTOM_URL].orEmpty(),
        )
    }

    suspend fun update(preferences: GuidePreferences) {
        store.edit {
            it[LIFETIME] = preferences.lifetimeHours
            it[FALLBACK] = preferences.fallback.key
            it[CUSTOM_URL] = preferences.customUrl
        }
    }

    private companion object {
        val LIFETIME = intPreferencesKey("guide_lifetime_hours")
        val FALLBACK = stringPreferencesKey("guide_fallback_source")
        val CUSTOM_URL = stringPreferencesKey("guide_fallback_custom_url")
    }
}

/** Which engine plays: Media3, VLC when it can't (Auto), or VLC always (audio delay, picky streams). */
enum class PlayerEngine(val key: String) {
    AUTO("auto"),
    VLC("vlc"),
    ;

    companion object {
        fun of(key: String?) = entries.firstOrNull { it.key == key } ?: AUTO
    }
}

class PlayerSettings(context: Context) {
    private val store = context.applicationContext.settings

    val engine: Flow<PlayerEngine> = store.data.map { PlayerEngine.of(it[ENGINE]) }

    suspend fun setEngine(engine: PlayerEngine) {
        store.edit { it[ENGINE] = engine.key }
    }

    private companion object {
        val ENGINE = stringPreferencesKey("player_engine")
    }
}

/** Titles, trailers and cast from TMDB / TVmaze / iTunes, and how names are resolved. */
data class MetadataPreferences(
    val tmdbKey: String = "",
    val cacheLimitMb: Int = MetadataCache.DEFAULT_LIMIT_MB,
    val dns: EncryptedDns = EncryptedDns.SYSTEM,
    val customDnsUrl: String = "",
)

class MetadataSettings(context: Context) {
    private val store = context.applicationContext.settings

    /** Opened off the main thread (the TMDB key is sealed). */
    val preferences: Flow<MetadataPreferences> = store.data.map { values ->
        MetadataPreferences(
            tmdbKey = Secrets.open(values[TMDB_KEY]).orEmpty(),
            cacheLimitMb = values[CACHE_LIMIT] ?: MetadataCache.DEFAULT_LIMIT_MB,
            dns = EncryptedDns.of(values[DNS]),
            customDnsUrl = values[CUSTOM_DNS].orEmpty(),
        )
    }.flowOn(Dispatchers.IO)

    suspend fun update(preferences: MetadataPreferences) {
        store.edit {
            it[TMDB_KEY] = preferences.tmdbKey.trim().let { key -> if (key.isEmpty()) key else Secrets.seal(key) }
            it[CACHE_LIMIT] = preferences.cacheLimitMb
            it[DNS] = preferences.dns.key
            it[CUSTOM_DNS] = preferences.customDnsUrl.trim()
        }
    }

    private companion object {
        val TMDB_KEY = stringPreferencesKey("tmdb_key")
        val CACHE_LIMIT = intPreferencesKey("metadata_cache_limit_mb")
        val DNS = stringPreferencesKey("dns_resolver")
        val CUSTOM_DNS = stringPreferencesKey("dns_custom_url")
    }
}
