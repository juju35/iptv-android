package me.jstephan.iptv.player

import android.content.Context
import android.net.wifi.WifiManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import me.jstephan.iptv.data.Http
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.DatagramPacket
import java.net.InetAddress
import java.net.MulticastSocket
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit

/** A DLNA TV's AVTransport service: plays an address, pauses, seeks, stops and tells where it is. */
class DlnaRenderer(val device: DlnaDevice) {
    /** Sends [url] to the TV and plays it, from [startMillis] once it plays (a seek before that is often refused). */
    suspend fun open(url: String, title: String, isLive: Boolean, artworkUrl: String?, startMillis: Long) {
        // By the address asked for: the redirected one often has no extension.
        val mimeType = Dlna.mimeType(url, isLive)
        val address = finalAddress(url)
        val metadata = Dlna.metadata(title, address, mimeType, isLive, artworkUrl)
        // A TV busy with something refuses a new address ("Transport is locked"): stopped first, asked again after a pause.
        var attempt = 0
        retryLocked {
            // Stopped first when busy, and always on a second try: a TV left loading a stream stays locked otherwise.
            if (attempt++ > 0 || runCatching { transportState() }.getOrNull() in BUSY_STATES) runCatching { stop() }
            call("SetAVTransportURI", "CurrentURI" to address, "CurrentURIMetaData" to metadata)
        }
        startPlaying()
        if (isLive || startMillis <= 0) return
        repeat(START_TRIES) {
            delay(START_POLL_MILLIS)
            if (runCatching { transportState() }.getOrNull() == "PLAYING") {
                runCatching { seek(startMillis) }
                return
            }
        }
    }

    /**
     * Many TVs start on their own once given an address and refuse Play meanwhile ("Transport is locked" while they load):
     * Play is asked for until the TV plays.
     */
    private suspend fun startPlaying() {
        var failure: IOException? = null
        repeat(PLAY_TRIES) {
            if (runCatching { transportState() }.getOrNull() == "PLAYING") return
            try {
                play()
                return
            } catch (error: IOException) {
                failure = error
                delay(RETRY_MILLIS)
            }
        }
        if (runCatching { transportState() }.getOrNull() == "PLAYING") return
        throw failure ?: IOException("Play")
    }

    private suspend fun retryLocked(action: suspend () -> Unit) {
        repeat(LOCKED_TRIES - 1) {
            try {
                action()
                return
            } catch (error: IOException) {
                delay(RETRY_MILLIS)
            }
        }
        action()
    }

    suspend fun play() {
        call("Play", "Speed" to "1")
    }

    suspend fun pause() {
        call("Pause")
    }

    suspend fun stop() {
        call("Stop")
    }

    suspend fun seek(millis: Long) {
        call("Seek", "Unit" to "REL_TIME", "Target" to Dlna.time(millis))
    }

    suspend fun position(): DlnaPosition {
        val answer = call("GetPositionInfo")
        return DlnaPosition(Dlna.millis(Dlna.value(answer, "RelTime")), Dlna.millis(Dlna.value(answer, "TrackDuration")))
    }

    /** `PLAYING`, `PAUSED_PLAYBACK`, `STOPPED`, `TRANSITIONING`, `NO_MEDIA_PRESENT`. */
    suspend fun transportState(): String? = Dlna.value(call("GetTransportInfo"), "CurrentTransportState")

    private suspend fun call(action: String, vararg arguments: Pair<String, String>): String {
        val body = Dlna.soap(action, listOf("InstanceID" to "0") + arguments)
        val request = Request.Builder()
            .url(device.avTransportUrl)
            .header("SOAPACTION", Dlna.soapAction(action))
            .post(body.toRequestBody(SOAP_TYPE))
            .build()
        return Http.execute(request, client) { response ->
            val text = response.body.string()
            // The action in the message: which step a TV refused.
            if (!response.isSuccessful) throw IOException("$action: ${Dlna.fault(text) ?: "HTTP ${response.code}"}")
            text
        }
    }

    companion object {
        private const val START_TRIES = 20
        private const val PLAY_TRIES = 10
        private const val LOCKED_TRIES = 3
        private const val RETRY_MILLIS = 1_000L
        private val BUSY_STATES = setOf("PLAYING", "PAUSED_PLAYBACK", "TRANSITIONING")
        private const val START_POLL_MILLIS = 500L
        private val SOAP_TYPE = "text/xml; charset=\"utf-8\"".toMediaType()

        /** On the local network, by address: no encrypted DNS, short timeouts (a TV that is off doesn't answer). */
        private val client = OkHttpClient.Builder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .build()

        /** For the stream's first request: the panel's own client, its redirects followed. */
        private val streamClient = Http.client.newBuilder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .build()

        /**
         * Panels answer a stream's address with a redirect to the server that serves it (a token in it), and many TVs don't
         * follow redirects: the TV is given the address at the end of them. The stream itself isn't read.
         */
        private suspend fun finalAddress(url: String): String = runCatching {
            val request = Request.Builder().url(url).header("User-Agent", Http.USER_AGENT).build()
            Http.execute(request, streamClient) { response -> response.request.url.toString() }
        }.getOrDefault(url)

        /** The renderer whose description is at [location]; null when it isn't one or doesn't answer. */
        suspend fun describe(location: String): DlnaDevice? = runCatching {
            val request = Request.Builder().url(location).build()
            Http.execute(request, client) { response -> if (response.isSuccessful) Dlna.device(location, response.body.string()) else null }
        }.getOrNull()
    }
}

/** SSDP: who on the Wi-Fi is a media renderer. */
class DlnaDiscovery(context: Context) {
    private val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager

    /** The descriptions' addresses of the renderers answering within [timeoutMillis]. */
    suspend fun search(timeoutMillis: Long = SEARCH_MILLIS): Set<String> = withContext(Dispatchers.IO) {
        // Some Wi-Fi drivers drop multicast traffic while no app holds this lock.
        val lock = runCatching { wifi?.createMulticastLock(LOCK_TAG)?.apply { setReferenceCounted(false) } }.getOrNull()
        runCatching { lock?.acquire() }
        try {
            MulticastSocket().use { socket ->
                socket.timeToLive = TTL
                socket.soTimeout = RECEIVE_MILLIS
                val message = Dlna.searchMessage().toByteArray()
                val group = InetAddress.getByName(Dlna.SSDP_ADDRESS)
                // UDP is lossy: asked twice.
                repeat(2) { socket.send(DatagramPacket(message, message.size, group, Dlna.SSDP_PORT)) }
                val found = mutableSetOf<String>()
                val buffer = ByteArray(BUFFER_BYTES)
                val end = System.currentTimeMillis() + timeoutMillis
                while (System.currentTimeMillis() < end) {
                    ensureActive()
                    val packet = DatagramPacket(buffer, buffer.size)
                    try {
                        socket.receive(packet)
                    } catch (timeout: SocketTimeoutException) {
                        continue
                    }
                    Dlna.location(String(packet.data, 0, packet.length, Charsets.UTF_8))?.let(found::add)
                }
                found
            }
        } catch (error: IOException) {
            emptySet()
        } finally {
            runCatching { lock?.release() }
        }
    }

    private companion object {
        const val LOCK_TAG = "iptv-dlna"
        const val SEARCH_MILLIS = 3_000L
        const val RECEIVE_MILLIS = 400
        const val TTL = 4
        const val BUFFER_BYTES = 8_192
    }
}
