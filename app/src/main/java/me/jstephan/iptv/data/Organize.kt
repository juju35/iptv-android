package me.jstephan.iptv.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import me.jstephan.iptv.model.MediaKind

/** What the user chose to see: hidden languages, qualities and lists, list name clean-up, Home's rows and My list. */
data class Organize(
    val hiddenLanguages: Set<String> = emptySet(),
    /** Live TV only: films and series rarely carry a quality in their name. */
    val hiddenQualities: Set<String> = emptySet(),
    /** Lists as [listKey]. */
    val hiddenLists: Set<String> = emptySet(),
    /** Live channels and lists named "test", and separator lines ("★★★ SPORT ★★★"): hidden unless asked. */
    val hidesTestChannels: Boolean = true,
    /** List names without their special characters (★, emojis, |) nor stray spaces, as on iptv for Apple: on unless asked. */
    val cleansListNames: Boolean = true,
    /** Texts taken out of list names ("FR |", "★"). */
    val listNameRemovals: List<String> = emptyList(),
    /** Film and series lists shown as rows on Home, as [listKey]; none chosen for a provider: the default rows. */
    val homeLists: List<String> = emptyList(),
    /** Films, series and channels in My list, as `MediaItem.id`, most recently added first. */
    val myList: List<String> = emptyList(),
) {
    companion object {
        /** `<provider id>|<kind>|<list id>`: list ids are only unique within a provider and a kind. */
        fun listKey(providerId: String, kind: MediaKind, categoryId: String) = "$providerId|${kind.key}|$categoryId"
    }
}

class OrganizeSettings(context: Context) {
    private val store = context.applicationContext.settings

    val values: Flow<Organize> = store.data.map(::read)

    suspend fun update(transform: (Organize) -> Organize) {
        store.edit { preferences ->
            val next = transform(read(preferences))
            preferences[LANGUAGES] = text(next.hiddenLanguages.sorted())
            preferences[QUALITIES] = text(next.hiddenQualities.sorted())
            preferences[LISTS] = text(next.hiddenLists.sorted())
            preferences[TEST] = next.hidesTestChannels
            preferences[CLEAN] = next.cleansListNames
            preferences[REMOVALS] = text(next.listNameRemovals)
            preferences[HOME] = text(next.homeLists)
            preferences[MY_LIST] = text(next.myList)
        }
    }

    private fun read(preferences: Preferences) = Organize(
        hiddenLanguages = list(preferences[LANGUAGES]).toSet(),
        hiddenQualities = list(preferences[QUALITIES]).toSet(),
        hiddenLists = list(preferences[LISTS]).toSet(),
        hidesTestChannels = preferences[TEST] ?: true,
        cleansListNames = preferences[CLEAN] ?: true,
        listNameRemovals = list(preferences[REMOVALS]),
        homeLists = list(preferences[HOME]),
        myList = list(preferences[MY_LIST]),
    )

    private companion object {
        val LANGUAGES = stringPreferencesKey("hidden_languages")
        val QUALITIES = stringPreferencesKey("hidden_qualities")
        val LISTS = stringPreferencesKey("hidden_lists")
        val TEST = booleanPreferencesKey("hides_test_channels")
        val CLEAN = booleanPreferencesKey("cleans_list_names")
        val REMOVALS = stringPreferencesKey("list_name_removals")
        val HOME = stringPreferencesKey("home_lists")
        val MY_LIST = stringPreferencesKey("my_list")

        fun text(values: List<String>): String = JsonArray(values.map(::JsonPrimitive)).toString()

        fun list(text: String?): List<String> =
            text?.let { runCatching { Json.parseToJsonElement(it) }.getOrNull() }.array()?.mapNotNull { it.text() }.orEmpty()
    }
}

/** [itemId] added to the top of My list, or taken out of it. */
fun Organize.toggledInMyList(itemId: String): Organize =
    copy(myList = if (itemId in myList) myList - itemId else listOf(itemId) + myList)

/** [key] (a list) shown or hidden. */
fun Organize.toggledHiddenList(key: String): Organize =
    copy(hiddenLists = if (key in hiddenLists) hiddenLists - key else hiddenLists + key)

/** [key] (a film or series list) on Home or not. */
fun Organize.toggledHomeList(key: String): Organize =
    copy(homeLists = if (key in homeLists) homeLists - key else homeLists + key)
