package me.jstephan.iptv.data

import com.google.gson.stream.JsonReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import me.jstephan.iptv.model.IptvException
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.util.concurrent.TimeUnit

/** The HTTP client shared by the portals' clients, the images and the player. */
object Http {
    const val USER_AGENT = "IPTV/1.0 (Android)"

    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .followRedirects(true)
        .dns(EncryptedDns.dns)
        .build()

    /**
     * [request] answered and read by [read] on an IO thread; the connection is cut as soon as the calling coroutine is
     * cancelled (another provider chosen, the screen left), not once a list of tens of megabytes has been read to the end.
     */
    suspend fun <T> execute(request: Request, httpClient: OkHttpClient = client, read: (Response) -> T): T = coroutineScope {
        val call = httpClient.newCall(request)
        val canceller = launch {
            try {
                awaitCancellation()
            } finally {
                call.cancel()
            }
        }
        try {
            withContext(Dispatchers.IO) { call.execute().use(read) }
        } finally {
            canceller.cancel()
        }
    }

    /** The body of [request] as a JSON tree: for small answers (account, series detail, guides). */
    suspend fun json(request: Request): JsonElement = execute(request) { response ->
        if (!response.isSuccessful) throw IptvException("HTTP ${response.code}")
        val body = response.body.string()
        try {
            Json.parseToJsonElement(body)
        } catch (error: IllegalArgumentException) {
            throw IptvException("Unexpected server answer: ${error.message.orEmpty().take(80)}")
        }
    }

    /**
     * The objects of the array at [path] in the body of [request], read as they arrive: for the big lists. A connection cut
     * midway throws: a partial list must not stand for (and replace) the whole one.
     */
    suspend fun <T> stream(request: Request, path: List<String> = emptyList(), map: (Fields) -> T?): List<T> =
        execute(request) { response ->
            if (!response.isSuccessful) throw IptvException("HTTP ${response.code}")
            val items = ArrayList<T>()
            try {
                JsonReader(response.body.charStream()).use { reader ->
                    JsonStream.objects(reader, path) { fields -> map(fields)?.let(items::add) }
                }
            } catch (error: IllegalStateException) {
                throw IptvException("Unexpected server answer: ${error.message.orEmpty().take(80)}")
            } catch (error: com.google.gson.JsonParseException) {
                throw IptvException("Unexpected server answer: ${error.message.orEmpty().take(80)}")
            }
            items
        }
}
