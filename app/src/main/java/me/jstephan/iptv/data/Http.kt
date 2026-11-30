package me.jstephan.iptv.data

import com.google.gson.stream.JsonReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import me.jstephan.iptv.model.IptvException
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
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

    /** The body of [request] as a JSON tree: for small answers (account, series detail, guides). */
    suspend fun json(request: Request): JsonElement = withContext(Dispatchers.IO) {
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IptvException("HTTP ${response.code}")
            val body = response.body.string()
            try {
                Json.parseToJsonElement(body)
            } catch (error: IllegalArgumentException) {
                throw IptvException("Unexpected server answer: ${error.message.orEmpty().take(80)}")
            }
        }
    }

    /** The objects of the array at [path] in the body of [request], read as they arrive: for the big lists. */
    suspend fun <T> stream(request: Request, path: List<String> = emptyList(), map: (Fields) -> T?): List<T> =
        withContext(Dispatchers.IO) {
            client.newCall(request).execute().use { response ->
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
                } catch (error: IOException) {
                    if (items.isEmpty()) throw error
                    // A connection cut near the end of a huge list: keep what arrived.
                }
                items
            }
        }
}
