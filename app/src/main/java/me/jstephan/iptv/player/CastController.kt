package me.jstephan.iptv.player

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.net.toUri
import com.google.android.gms.cast.CastMediaControlIntent
import com.google.android.gms.cast.MediaInfo
import com.google.android.gms.cast.MediaLoadRequestData
import com.google.android.gms.cast.MediaMetadata
import com.google.android.gms.cast.MediaSeekOptions
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastOptions
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.CastState
import com.google.android.gms.cast.framework.CastStateListener
import com.google.android.gms.cast.framework.OptionsProvider
import com.google.android.gms.cast.framework.SessionManagerListener
import com.google.android.gms.cast.framework.SessionProvider
import com.google.android.gms.common.images.WebImage
import me.jstephan.iptv.model.PlaybackRequest
import me.jstephan.iptv.model.streamContainers

/** Chromecast with Google's default media receiver: HLS, MP4 and WebM; most MKV with H.264 play too. */
class CastOptionsProvider : OptionsProvider {
    override fun getCastOptions(context: Context): CastOptions = CastOptions.Builder()
        .setReceiverApplicationId(CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID)
        .setStopReceiverApplicationWhenEndingSession(true)
        .build()

    override fun getAdditionalSessionProviders(context: Context): List<SessionProvider>? = null
}

/**
 * The Cast session as Compose state: when a Chromecast is connected, what would play here plays there, its controls in a bar.
 * Absent (null context) without Google Play services.
 */
class CastController {
    private var castContext: CastContext? = null

    /** A Chromecast was found on the network. */
    var isAvailable by mutableStateOf(false)
        private set

    /** Cast works on this device (Google Play services): the Cast button shows. */
    var isSupported by mutableStateOf(false)
        private set

    var deviceName by mutableStateOf<String?>(null)
        private set

    val isConnected: Boolean get() = deviceName != null

    /** What plays on the Chromecast. */
    var current by mutableStateOf<PlaybackRequest?>(null)
        private set

    var isPlaying by mutableStateOf(false)
        private set
    var positionMillis by mutableLongStateOf(0L)
        private set
    var durationMillis by mutableLongStateOf(0L)
        private set

    private val stateListener = CastStateListener { state ->
        isAvailable = state != CastState.NO_DEVICES_AVAILABLE
        if (state != CastState.CONNECTED) {
            deviceName = null
            current = null
        }
    }

    private val sessionListener = object : SessionManagerListener<CastSession> {
        override fun onSessionStarted(session: CastSession, sessionId: String) = connected(session)

        override fun onSessionResumed(session: CastSession, wasSuspended: Boolean) = connected(session)

        override fun onSessionEnded(session: CastSession, error: Int) = disconnected()

        override fun onSessionStarting(session: CastSession) = Unit

        override fun onSessionStartFailed(session: CastSession, error: Int) = Unit

        override fun onSessionEnding(session: CastSession) = Unit

        override fun onSessionResuming(session: CastSession, sessionId: String) = Unit

        override fun onSessionResumeFailed(session: CastSession, error: Int) = Unit

        override fun onSessionSuspended(session: CastSession, reason: Int) = Unit
    }

    /** On the main thread, once. */
    @Suppress("DEPRECATION")
    fun start(context: Context) {
        if (castContext != null) return
        val shared = runCatching { CastContext.getSharedInstance(context.applicationContext) }.getOrNull() ?: return
        castContext = shared
        isSupported = true
        shared.addCastStateListener(stateListener)
        shared.sessionManager.addSessionManagerListener(sessionListener, CastSession::class.java)
        isAvailable = shared.castState != CastState.NO_DEVICES_AVAILABLE
        shared.sessionManager.currentCastSession?.takeIf { it.isConnected }?.let(::connected)
    }

    private val session: CastSession? get() = castContext?.sessionManager?.currentCastSession

    private fun connected(session: CastSession) {
        deviceName = session.castDevice?.friendlyName ?: ""
    }

    private fun disconnected() {
        deviceName = null
        current = null
        isPlaying = false
    }

    /** Plays [request] on the Chromecast; false when none is connected. */
    fun load(request: PlaybackRequest): Boolean {
        val client = session?.remoteMediaClient ?: return false
        val metadata = MediaMetadata(if (request.isLive) MediaMetadata.MEDIA_TYPE_GENERIC else MediaMetadata.MEDIA_TYPE_MOVIE).apply {
            putString(MediaMetadata.KEY_TITLE, request.title)
            (request.channel?.name ?: request.subtitle)?.let { putString(MediaMetadata.KEY_SUBTITLE, it) }
            request.artworkUrl?.let { addImage(WebImage(it.toUri())) }
        }
        val info = MediaInfo.Builder(request.url)
            .setStreamType(if (request.isLive) MediaInfo.STREAM_TYPE_LIVE else MediaInfo.STREAM_TYPE_BUFFERED)
            .setContentType(contentType(request.url, request.isLive))
            .setMetadata(metadata)
            .build()
        val load = MediaLoadRequestData.Builder()
            .setMediaInfo(info)
            .setAutoplay(true)
            .setCurrentTime(if (request.isLive) 0 else request.startPositionMillis)
            .build()
        client.load(load)
        current = request
        positionMillis = request.startPositionMillis
        durationMillis = 0
        return true
    }

    /** Reads the Chromecast's position and state; the bar calls it every second. */
    fun poll() {
        val client = session?.remoteMediaClient ?: return
        isPlaying = client.isPlaying || client.isBuffering
        positionMillis = client.approximateStreamPosition
        durationMillis = client.streamDuration.coerceAtLeast(0)
    }

    fun togglePause() {
        val client = session?.remoteMediaClient ?: return
        if (client.isPlaying) client.pause() else client.play()
    }

    fun seekTo(millis: Long) {
        session?.remoteMediaClient?.seek(MediaSeekOptions.Builder().setPosition(millis.coerceAtLeast(0)).build())
    }

    /** Stops what plays; the Chromecast stays connected for the next one. */
    fun stop() {
        session?.remoteMediaClient?.stop()
        current = null
        isPlaying = false
    }

    companion object {
        private val CONTENT_TYPES = mapOf(
            "m3u8" to "application/x-mpegURL",
            "ts" to "video/mp2t",
            "mkv" to "video/x-matroska",
            "webm" to "video/webm",
            "avi" to "video/x-msvideo",
            "mp4" to "video/mp4",
        )

        /**
         * By the address's extension, the path's or one in its query (Stalker's `stream=123.mkv`), as the player's engine is
         * chosen: the receiver needs it for HLS and MPEG-TS. Live without one: MPEG-TS (Stalker).
         */
        fun contentType(url: String, isLive: Boolean): String =
            streamContainers(url).firstNotNullOfOrNull { CONTENT_TYPES[it] } ?: if (isLive) "video/mp2t" else "video/mp4"
    }
}
