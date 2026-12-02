package me.jstephan.iptv.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import me.jstephan.iptv.model.Provider

/**
 * What follows the user from one device to the next: providers, the settings that don't depend on the device, the filters,
 * lists and My list, and playback progress. The selected provider, the player engine, the guide's lifetime and the metadata
 * cache's cap stay on each device.
 */
data class SyncSnapshot(
    val providers: List<Provider> = emptyList(),
    /** Settings left at their default are absent, so a device that never changed one doesn't override another's. */
    val settings: Map<String, String> = emptyMap(),
    /** Organize's lists, merged item by item. */
    val lists: Map<String, List<String>> = emptyMap(),
    val progress: Map<String, PlaybackProgress> = emptyMap(),
) {
    fun encode(): String = JsonObject(
        mapOf(
            "version" to JsonPrimitive(VERSION),
            "providers" to Json.parseToJsonElement(ProviderStore.encode(providers)),
            "settings" to JsonObject(settings.mapValues { JsonPrimitive(it.value) }),
            "lists" to JsonObject(lists.mapValues { (_, list) -> JsonArray(list.map(::JsonPrimitive)) }),
            "progress" to Json.parseToJsonElement(ProgressStore.encode(progress.values)),
        ),
    ).toString()

    companion object {
        private const val VERSION = 1

        const val TMDB_KEY = "tmdbKey"
        const val DNS = "dns"
        const val DNS_CUSTOM_URL = "dnsCustomUrl"
        const val GUIDE_FALLBACK = "guideFallback"
        const val GUIDE_CUSTOM_URL = "guideCustomUrl"
        const val HIDES_TEST_CHANNELS = "hidesTestChannels"
        const val CLEANS_LIST_NAMES = "cleansListNames"

        const val HIDDEN_LANGUAGES = "hiddenLanguages"
        const val HIDDEN_QUALITIES = "hiddenQualities"
        const val HIDDEN_LISTS = "hiddenLists"
        const val LIST_NAME_REMOVALS = "listNameRemovals"
        const val HOME_LISTS = "homeLists"
        const val MY_LIST = "myList"

        /** The file as stored in the account: [encode]'s JSON, sealed in an envelope when a passphrase is set. */
        fun stored(snapshot: SyncSnapshot, passphrase: String?): String {
            val text = snapshot.encode()
            if (passphrase.isNullOrEmpty()) return text
            return JsonObject(
                mapOf("version" to JsonPrimitive(VERSION), SEALED to JsonPrimitive(SyncCipher.seal(text, passphrase))),
            ).toString()
        }

        /**
         * The account's file: [Read.Open] (a plain file whatever the passphrase, or a sealed one it opens), [Read.Locked] when
         * it's sealed and the passphrase is missing or wrong, [Read.Unreadable] when it isn't a snapshot at all (cut short, damaged).
         */
        fun read(text: String, passphrase: String?): Read {
            val sealed = runCatching { Json.parseToJsonElement(text) }.getOrNull().obj()?.get(SEALED).text()
                ?: return decode(text)?.let(Read::Open) ?: Read.Unreadable
            val opened = passphrase?.takeIf { it.isNotEmpty() }?.let { SyncCipher.open(sealed, it) } ?: return Read.Locked
            return decode(opened)?.let(Read::Open) ?: Read.Unreadable
        }

        private const val SEALED = "sealed"

        fun decode(text: String): SyncSnapshot? {
            val json = runCatching { Json.parseToJsonElement(text) }.getOrNull().obj() ?: return null
            return SyncSnapshot(
                providers = ProviderStore.decode(json["providers"]?.toString()),
                settings = json["settings"].obj().orEmpty().mapNotNull { (key, value) -> value.text()?.let { key to it } }.toMap(),
                lists = json["lists"].obj().orEmpty().mapValues { (_, list) -> list.array().orEmpty().mapNotNull { it.text() } },
                progress = json["progress"]?.let { ProgressStore.decode(it.toString()) }.orEmpty(),
            )
        }

        /** The snapshot of these preferences, defaults left out. */
        fun of(
            providers: List<Provider>,
            guide: GuidePreferences,
            metadata: MetadataPreferences,
            organize: Organize,
            progress: Map<String, PlaybackProgress>,
        ) = SyncSnapshot(
            providers = providers,
            settings = buildMap {
                metadata.tmdbKey.takeIf { it.isNotEmpty() }?.let { put(TMDB_KEY, it) }
                metadata.dns.takeIf { it != EncryptedDns.SYSTEM }?.let { put(DNS, it.key) }
                metadata.customDnsUrl.takeIf { it.isNotEmpty() }?.let { put(DNS_CUSTOM_URL, it) }
                guide.fallback.takeIf { it != GuidePreferences().fallback }?.let { put(GUIDE_FALLBACK, it.key) }
                guide.customUrl.takeIf { it.isNotEmpty() }?.let { put(GUIDE_CUSTOM_URL, it) }
                // Hidden by default: only showing them is written (an older "true" reads the same).
                if (!organize.hidesTestChannels) put(HIDES_TEST_CHANNELS, "false")
                if (!organize.cleansListNames) put(CLEANS_LIST_NAMES, "false")
            },
            lists = mapOf(
                HIDDEN_LANGUAGES to organize.hiddenLanguages.sorted(),
                HIDDEN_QUALITIES to organize.hiddenQualities.sorted(),
                HIDDEN_LISTS to organize.hiddenLists.sorted(),
                LIST_NAME_REMOVALS to organize.listNameRemovals,
                HOME_LISTS to organize.homeLists,
                MY_LIST to organize.myList,
            ).filterValues { it.isNotEmpty() },
            // As saved: the same entries compare equal however they were loaded (no upload for nothing).
            progress = progress.mapValues { ProgressStore.saved(it.value) },
        )
    }

    fun guide(local: GuidePreferences) = local.copy(
        fallback = settings[GUIDE_FALLBACK]?.let(FallbackSource::of) ?: GuidePreferences().fallback,
        customUrl = settings[GUIDE_CUSTOM_URL].orEmpty(),
    )

    fun metadata(local: MetadataPreferences) = local.copy(
        tmdbKey = settings[TMDB_KEY].orEmpty(),
        dns = EncryptedDns.of(settings[DNS]),
        customDnsUrl = settings[DNS_CUSTOM_URL].orEmpty(),
    )

    fun organize() = Organize(
        hiddenLanguages = lists[HIDDEN_LANGUAGES].orEmpty().toSet(),
        hiddenQualities = lists[HIDDEN_QUALITIES].orEmpty().toSet(),
        hiddenLists = lists[HIDDEN_LISTS].orEmpty().toSet(),
        hidesTestChannels = settings[HIDES_TEST_CHANNELS] != "false",
        cleansListNames = settings[CLEANS_LIST_NAMES] != "false",
        listNameRemovals = lists[LIST_NAME_REMOVALS].orEmpty(),
        homeLists = lists[HOME_LISTS].orEmpty(),
        myList = lists[MY_LIST].orEmpty(),
    )
}

/** What the account's file holds once read. */
sealed interface Read {
    data class Open(val snapshot: SyncSnapshot) : Read

    data object Locked : Read

    /** Not a snapshot: never taken for an empty one (the merge would delete everything the other side has). */
    data object Unreadable : Read
}

/**
 * Three-way merge against the snapshot both devices last agreed on ([base]): what changed here and what changed there are both
 * kept; when both changed the same setting or provider, this device's change wins. Lists merge item by item (an item added on
 * one device and another removed on the other both stay so). Progress keeps each entry's most recent state.
 */
object SyncMerge {
    fun merge(base: SyncSnapshot, local: SyncSnapshot, remote: SyncSnapshot) = SyncSnapshot(
        providers = providers(base.providers, local.providers, remote.providers),
        settings = settings(base.settings, local.settings, remote.settings),
        lists = (local.lists.keys + remote.lists.keys + base.lists.keys)
            .associateWith { key -> list(base.lists[key].orEmpty(), local.lists[key].orEmpty(), remote.lists[key].orEmpty()) }
            .filterValues { it.isNotEmpty() },
        progress = progress(local.progress, remote.progress),
    )

    private fun providers(base: List<Provider>, local: List<Provider>, remote: List<Provider>): List<Provider> {
        val baseById = base.associateBy { it.id }
        val localById = local.associateBy { it.id }
        val remoteById = remote.associateBy { it.id }
        val ids = list(base.map { it.id }, local.map { it.id }, remote.map { it.id })
        return ids.mapNotNull { id ->
            val mine = localById[id]
            if (mine != null && mine != baseById[id]) mine else remoteById[id] ?: mine
        }
    }

    private fun settings(base: Map<String, String>, local: Map<String, String>, remote: Map<String, String>): Map<String, String> =
        (base.keys + local.keys + remote.keys).mapNotNull { key ->
            val value = if (local[key] != base[key]) local[key] else remote[key]
            value?.let { key to it }
        }.toMap()

    /** This device's order, then what the other one added. */
    fun list(base: List<String>, local: List<String>, remote: List<String>): List<String> {
        val baseSet = base.toSet()
        val localSet = local.toSet()
        val remoteSet = remote.toSet()
        val removed = (baseSet - localSet) + (baseSet - remoteSet)
        val kept = local.filter { it !in removed }
        val keptSet = kept.toSet()
        return kept + remote.filter { it !in removed && it !in keptSet }.distinct()
    }

    private fun progress(local: Map<String, PlaybackProgress>, remote: Map<String, PlaybackProgress>): Map<String, PlaybackProgress> {
        val result = HashMap(local)
        for ((key, entry) in remote) {
            if ((result[key]?.updatedAtMillis ?: Long.MIN_VALUE) < entry.updatedAtMillis) result[key] = entry
        }
        return result
    }
}
