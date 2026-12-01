package me.jstephan.iptv.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * The answers of TMDB, TVmaze and the iTunes Store kept on the device for a week, so episode titles, trailers and cast aren't
 * asked again each time a page opens. Its size is capped (Settings › Metadata): past the cap, the oldest answers go first.
 */
object MetadataCache {
    const val DEFAULT_LIMIT_MB = 100
    val limitChoicesMb = listOf(25, 50, 100, 250, 500)
    private const val LIFETIME_MILLIS = 7 * 24 * 3_600_000L

    @Volatile
    private var directory: File? = null

    @Volatile
    var limitMb: Int = DEFAULT_LIMIT_MB

    /** The cache's size as last counted plus what was written since: the folder is listed only when it may be over the cap. */
    @Volatile
    private var knownBytes: Long? = null

    private val client by lazy { Http.client.newBuilder().callTimeout(10, TimeUnit.SECONDS).build() }

    fun init(cacheDir: File) {
        directory = File(cacheDir, "metadata")
    }

    /** The JSON answer for [url], from the device when asked lately; null when the service doesn't answer. */
    suspend fun json(url: String, bearer: String? = null): JsonElement? = withContext(Dispatchers.IO) {
        val file = file(url)
        val cached = file?.takeIf { it.exists() && System.currentTimeMillis() - it.lastModified() < LIFETIME_MILLIS }
        val text = cached?.readText() ?: download(url, bearer)?.also { body -> file?.let { store(it, body) } }
        text?.let { runCatching { Json.parseToJsonElement(it) }.getOrNull() }
    }

    private fun download(url: String, bearer: String?): String? {
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("User-Agent", Http.USER_AGENT)
            .apply { bearer?.let { header("Authorization", "Bearer $it") } }
            .build()
        return try {
            client.newCall(request).execute().use { response -> if (response.code == HTTP_OK) response.body.string() else null }
        } catch (error: IOException) {
            null
        }
    }

    private fun store(file: File, body: String) {
        try {
            file.parentFile?.mkdirs()
            file.writeText(body)
            val size = (knownBytes ?: count()) + body.length
            knownBytes = size
            if (size > limitMb * 1_000_000L) trim()
        } catch (error: IOException) {
            // A cache: what isn't kept is asked again.
        }
    }

    private fun count(): Long = directory?.walkTopDown()?.filter { it.isFile }?.sumOf { it.length() } ?: 0L

    /** Oldest first until under the cap (to [TRIM_TO] % of it, so it isn't trimmed again at the next answer). */
    private fun trim() {
        val files = directory?.walkTopDown()?.filter { it.isFile }?.toList() ?: return
        var size = files.sumOf { it.length() }
        val limit = limitMb * 1_000_000L
        if (size > limit) {
            for (file in files.sortedBy { it.lastModified() }) {
                size -= file.length()
                file.delete()
                if (size <= limit * TRIM_TO / 100) break
            }
        }
        knownBytes = size
    }

    suspend fun sizeBytes(): Long = withContext(Dispatchers.IO) { count().also { knownBytes = it } }

    suspend fun clear() = withContext(Dispatchers.IO) {
        directory?.deleteRecursively()
        knownBytes = 0L
    }

    /** A file of the cache for derived data (the episode catalogues), counted and emptied with it. */
    fun derivedFile(name: String): File? = directory?.let { File(it, "episodes/${sha256(name)}.json") }

    private fun file(url: String): File? = directory?.let { File(it, "answers/${sha256(url)}.json") }

    private fun sha256(text: String) =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

    private const val HTTP_OK = 200
    private const val TRIM_TO = 90
}
