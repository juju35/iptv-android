package me.jstephan.iptv.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import me.jstephan.iptv.model.Provider
import me.jstephan.iptv.model.ProviderKind

/** The providers and the selected one, kept on the device and synced through the Google account (the selection stays on each device). */
class ProviderStore(context: Context) {
    private val store = context.applicationContext.settings

    /** Opened off the main thread: the Keystore can take tens of milliseconds, at every write to the settings file. */
    val providers: Flow<List<Provider>> = store.data.map { decode(Secrets.open(it[PROVIDERS])) }.flowOn(Dispatchers.IO)

    val selectedId: Flow<String?> = store.data.map { it[SELECTED] }

    suspend fun save(provider: Provider) {
        store.edit { preferences ->
            val current = decode(Secrets.open(preferences[PROVIDERS]))
            val updated = if (current.any { it.id == provider.id }) {
                current.map { if (it.id == provider.id) provider else it }
            } else {
                current + provider
            }
            preferences[PROVIDERS] = sealed(updated)
            if (preferences[SELECTED] == null) preferences[SELECTED] = provider.id
        }
    }

    suspend fun delete(id: String) {
        store.edit { preferences ->
            val remaining = decode(Secrets.open(preferences[PROVIDERS])).filterNot { it.id == id }
            preferences[PROVIDERS] = sealed(remaining)
            if (preferences[SELECTED] == id) {
                val next = remaining.firstOrNull()
                if (next != null) preferences[SELECTED] = next.id else preferences.remove(SELECTED)
            }
        }
    }

    /** Sync: the providers merged with another device's; the selected one stays, or the first one is selected. */
    suspend fun replaceAll(providers: List<Provider>) {
        store.edit { preferences ->
            preferences[PROVIDERS] = sealed(providers)
            if (providers.none { it.id == preferences[SELECTED] }) {
                val first = providers.firstOrNull()
                if (first != null) preferences[SELECTED] = first.id else preferences.remove(SELECTED)
            }
        }
    }

    suspend fun select(id: String) {
        store.edit { it[SELECTED] = id }
    }

    /** The list as stored: sealed, passwords included. */
    private fun sealed(providers: List<Provider>) = Secrets.seal(encode(providers))

    internal companion object {
        private val PROVIDERS = stringPreferencesKey("providers")
        private val SELECTED = stringPreferencesKey("selected_provider")

        fun encode(providers: List<Provider>): String = JsonArray(
            providers.map { provider ->
                JsonObject(
                    mapOf(
                        "id" to JsonPrimitive(provider.id),
                        "name" to JsonPrimitive(provider.name),
                        "kind" to JsonPrimitive(provider.kind.name),
                        "serverUrl" to JsonPrimitive(provider.serverUrl),
                        "username" to JsonPrimitive(provider.username),
                        "password" to JsonPrimitive(provider.password),
                        "macAddress" to JsonPrimitive(provider.macAddress),
                    ),
                )
            },
        ).toString()

        /** Entries this version can't read (a kind from a newer version) are skipped, not the whole list. */
        fun decode(text: String?): List<Provider> {
            text ?: return emptyList()
            val array = runCatching { Json.parseToJsonElement(text) }.getOrNull()
            return array.objects().mapNotNull { entry ->
                val kind = ProviderKind.entries.firstOrNull { it.name == entry["kind"].text() } ?: return@mapNotNull null
                Provider(
                    id = entry["id"].text() ?: return@mapNotNull null,
                    name = entry["name"].text().orEmpty(),
                    kind = kind,
                    serverUrl = entry["serverUrl"].text().orEmpty(),
                    username = entry["username"].text().orEmpty(),
                    password = entry["password"].text().orEmpty(),
                    macAddress = entry["macAddress"].text().orEmpty(),
                )
            }
        }
    }
}
