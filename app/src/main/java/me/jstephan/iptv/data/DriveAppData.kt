package me.jstephan.iptv.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

/**
 * The sync file in the app's own hidden folder of the user's Google Drive (`appDataFolder`): only this app sees it, it doesn't
 * show among the user's files, and it counts for a few kilobytes of their storage.
 */
class DriveAppData(private val accessToken: String) {
    class AuthorizationExpired : IOException("Google authorization expired")

    /** The file's id, or null when no device has synced yet. */
    suspend fun fileId(): String? {
        val url = "$API/files".toHttpUrl().newBuilder()
            .addQueryParameter("spaces", "appDataFolder")
            .addQueryParameter("q", "name = '$FILE_NAME'")
            .addQueryParameter("fields", "files(id)")
            .addQueryParameter("orderBy", "modifiedTime desc")
            .build()
        val json = Json.parseToJsonElement(call(Request.Builder().url(url).get()))
        return json.obj()?.get("files").objects().firstOrNull()?.get("id").text()
    }

    suspend fun download(id: String): String = call(Request.Builder().url("$API/files/$id?alt=media").get())

    /** Creates the file when [id] is null; its id. */
    suspend fun upload(id: String?, content: String): String {
        val media = content.toRequestBody(JSON)
        val request = if (id == null) {
            val metadata = JsonObject(
                mapOf("name" to JsonPrimitive(FILE_NAME), "parents" to JsonArray(listOf(JsonPrimitive("appDataFolder")))),
            ).toString()
            val body: RequestBody = MultipartBody.Builder()
                .setType("multipart/related".toMediaType())
                .addPart(metadata.toRequestBody(JSON))
                .addPart(media)
                .build()
            Request.Builder().url("$UPLOAD/files?uploadType=multipart&fields=id").post(body)
        } else {
            Request.Builder().url("$UPLOAD/files/$id?uploadType=media&fields=id").patch(media)
        }
        return Json.parseToJsonElement(call(request)).obj()?.get("id").text() ?: throw IOException("No file id")
    }

    /** The account's address, shown in Settings. */
    suspend fun email(): String? {
        val json = Json.parseToJsonElement(call(Request.Builder().url("$API/about?fields=user(emailAddress)").get()))
        return json.obj()?.get("user").obj()?.get("emailAddress").text()
    }

    private suspend fun call(builder: Request.Builder): String = withContext(Dispatchers.IO) {
        val request = builder.header("Authorization", "Bearer $accessToken").build()
        Http.client.newCall(request).execute().use { response ->
            val body = response.body.string()
            when {
                response.code == HTTP_UNAUTHORIZED -> throw AuthorizationExpired()
                !response.isSuccessful -> throw IOException("Google Drive: HTTP ${response.code}")
                else -> body
            }
        }
    }

    private companion object {
        const val API = "https://www.googleapis.com/drive/v3"
        const val UPLOAD = "https://www.googleapis.com/upload/drive/v3"
        const val FILE_NAME = "iptv-sync.json"
        const val HTTP_UNAUTHORIZED = 401
        val JSON = "application/json; charset=utf-8".toMediaType()
    }
}
