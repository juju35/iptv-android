package me.jstephan.iptv.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import me.jstephan.iptv.model.MediaItem
import me.jstephan.iptv.model.MediaKind
import java.io.File
import java.io.IOException

/** How far a film or an episode was watched. */
data class PlaybackProgress(
    /** `MediaItem.id` for a film, `<series item id>#<episode id>` for an episode. */
    val key: String,
    /** The film or series listed under Continue Watching. */
    val itemId: String,
    val episodeId: String? = null,
    val season: Int? = null,
    val episode: Int? = null,
    val positionMillis: Long,
    val durationMillis: Long,
    val updatedAtMillis: Long,
    /** Watched to the end (the last 30 s count): never resumed, a checkmark on the episode. */
    val isFinished: Boolean = false,
    /** Removed from Continue Watching by the user: kept so it isn't listed again, never resumed. */
    val isDismissed: Boolean = false,
    /** The film or series as it was played: listed under Continue Watching even when the loaded lists don't hold it. */
    val item: MediaItem? = null,
) {
    val isResumable: Boolean get() = !isFinished && !isDismissed

    val fraction: Float get() = if (durationMillis > 0) (positionMillis.toFloat() / durationMillis).coerceIn(0f, 1f) else 0f

    companion object {
        fun movieKey(item: MediaItem) = item.id

        fun episodeKey(series: MediaItem, episodeId: String) = "${series.id}#$episodeId"
    }
}

/**
 * Playback progress on the device, synced through the Google account: Compose state, saved to a small JSON file. Finished entries
 * are kept 180 days (the watched checkmarks), and the 300 most recent per provider.
 */
class ProgressStore(filesDir: File, private val now: () -> Long = System::currentTimeMillis) {
    private val file = File(filesDir, "progress.json")

    private val saving = Mutex()

    var entries by mutableStateOf<Map<String, PlaybackProgress>>(emptyMap())
        private set

    suspend fun load() {
        entries = withContext(Dispatchers.IO) {
            try {
                if (file.exists()) decode(file.readText()) else emptyMap()
            } catch (error: IOException) {
                emptyMap()
            }
        }
    }

    operator fun get(key: String): PlaybackProgress? = entries[key]

    /** Films and series being watched, most recent first: an episode stands for its series. */
    /** [providerId]'s films and episodes only (item ids start with their provider's): each provider has its own row. */
    fun continueWatching(providerId: String?): List<PlaybackProgress> = entries.values
        .filter { providerId != null && it.itemId.startsWith("$providerId-") }
        .filter { it.isResumable && it.positionMillis > MIN_RESUME_MILLIS }
        .sortedByDescending { it.updatedAtMillis }
        .distinctBy { it.itemId }

    suspend fun record(progress: PlaybackProgress) {
        val finished = progress.durationMillis > 0 && progress.durationMillis - progress.positionMillis <= FINISHED_MARGIN_MILLIS
        val entry = progress.copy(isFinished = progress.isFinished || finished, updatedAtMillis = now())
        entries = prune(entries + (entry.key to entry))
        save()
    }

    /** Off Continue Watching: the film, or every episode of the series. */
    suspend fun dismiss(itemId: String) {
        entries = entries.mapValues { (_, entry) ->
            if (entry.itemId == itemId) entry.copy(isDismissed = true, updatedAtMillis = now()) else entry
        }
        save()
    }

    /** Sync: the entries merged with another device's, pruned and saved. */
    suspend fun replace(merged: Map<String, PlaybackProgress>) {
        entries = prune(merged)
        save()
    }

    /** Encoded and written off the main thread (every 10 s while playing), one save at a time so the file stays whole. */
    private suspend fun save() {
        val snapshot = entries.values.toList()
        saving.withLock {
            withContext(Dispatchers.IO) {
                val text = encode(snapshot)
                try {
                    val temporary = File(file.parentFile, "${file.name}.tmp")
                    temporary.writeText(text)
                    temporary.renameTo(file)
                } catch (error: IOException) {
                    // Best effort: progress is a convenience.
                }
            }
        }
    }

    private fun prune(all: Map<String, PlaybackProgress>): Map<String, PlaybackProgress> {
        val cutoff = now() - KEEP_FINISHED_MILLIS
        return all.values
            .groupBy { it.itemId.take(PROVIDER_ID_LENGTH) }
            .values
            .flatMap { group ->
                group.filter { !it.isFinished || it.updatedAtMillis > cutoff }
                    .sortedByDescending { it.updatedAtMillis }
                    .take(MAX_PER_PROVIDER)
            }
            .associateBy { it.key }
    }

    companion object {
        /** Watched to the end once this close to it. */
        const val FINISHED_MARGIN_MILLIS = 30_000L

        /** Offered to resume past this point. */
        const val MIN_RESUME_MILLIS = 30_000L
        private const val KEEP_FINISHED_MILLIS = 180L * 24 * 3_600_000
        private const val MAX_PER_PROVIDER = 300

        /** Item ids start with their provider's id, a UUID. */
        private const val PROVIDER_ID_LENGTH = 36

        fun encode(entries: Collection<PlaybackProgress>): String = JsonArray(
            entries.map { entry ->
                JsonObject(
                    buildMap {
                        put("key", JsonPrimitive(entry.key))
                        put("itemId", JsonPrimitive(entry.itemId))
                        entry.episodeId?.let { put("episodeId", JsonPrimitive(it)) }
                        entry.season?.let { put("season", JsonPrimitive(it)) }
                        entry.episode?.let { put("episode", JsonPrimitive(it)) }
                        put("position", JsonPrimitive(entry.positionMillis))
                        put("duration", JsonPrimitive(entry.durationMillis))
                        put("updatedAt", JsonPrimitive(entry.updatedAtMillis))
                        put("finished", JsonPrimitive(entry.isFinished))
                        put("dismissed", JsonPrimitive(entry.isDismissed))
                        entry.item?.let { put("item", encodeItem(it)) }
                    },
                )
            },
        ).toString()

        fun decode(text: String): Map<String, PlaybackProgress> {
            val array = runCatching { Json.parseToJsonElement(text) }.getOrNull()
            return array.objects().mapNotNull { entry ->
                runCatching {
                    PlaybackProgress(
                        key = entry["key"].text() ?: return@mapNotNull null,
                        itemId = entry["itemId"].text() ?: return@mapNotNull null,
                        episodeId = entry["episodeId"].text(),
                        season = entry["season"].int(),
                        episode = entry["episode"].int(),
                        positionMillis = entry.getValue("position").jsonPrimitive.long,
                        durationMillis = entry.getValue("duration").jsonPrimitive.long,
                        updatedAtMillis = entry.getValue("updatedAt").jsonPrimitive.long,
                        isFinished = entry["finished"]?.jsonPrimitive?.boolean ?: false,
                        isDismissed = entry["dismissed"]?.jsonPrimitive?.boolean ?: false,
                        item = entry["item"].obj()?.let(::decodeItem),
                    )
                }.getOrNull()
            }.associateBy { it.key }
        }

        /** What Continue Watching and playback need; the summary comes with the details. */
        private fun encodeItem(item: MediaItem): JsonElement = JsonObject(
            mapOf(
                "id" to JsonPrimitive(item.id),
                "kind" to JsonPrimitive(item.kind.name),
                "name" to JsonPrimitive(item.name),
                "poster" to (item.posterUrl?.let(::JsonPrimitive) ?: JsonNull),
                "ref" to JsonPrimitive(item.playbackRef),
                "ext" to (item.containerExtension?.let(::JsonPrimitive) ?: JsonNull),
            ),
        )

        /** As saved: the item with only what's kept of it, so a synced copy compares equal to the one in memory. */
        fun saved(entry: PlaybackProgress): PlaybackProgress = entry.copy(
            item = entry.item?.let {
                MediaItem(
                    id = it.id,
                    kind = it.kind,
                    name = it.name,
                    posterUrl = it.posterUrl,
                    playbackRef = it.playbackRef,
                    containerExtension = it.containerExtension,
                )
            },
        )

        private fun decodeItem(json: JsonObject): MediaItem? {
            val kind = MediaKind.entries.firstOrNull { it.name == json["kind"].text() } ?: return null
            return MediaItem(
                id = json["id"].text() ?: return null,
                kind = kind,
                name = json["name"].text().orEmpty(),
                posterUrl = json["poster"].text(),
                playbackRef = json["ref"].text().orEmpty(),
                containerExtension = json["ext"].text(),
            )
        }
    }
}
