package me.jstephan.iptv.player

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.net.toUri
import androidx.mediarouter.media.MediaRouteSelector
import androidx.mediarouter.media.MediaRouter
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import me.jstephan.iptv.R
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
 * The Cast session as Compose state: when a Chromecast or a DLNA TV is connected, what would play here plays there, its
 * controls in a bar. Chromecasts need Google Play services; DLNA TVs (no Chromecast inside) don't.
 */
class CastController {
    private var castContext: CastContext? = null
    private var appContext: Context? = null
    private val scope = MainScope()
    private var dlna: DlnaRouteProvider? = null

    /** The DLNA TV picked in the Cast button's list; null with a Chromecast or nothing. */
    private var renderer: DlnaRenderer? = null
    private var dlnaLoad: Job? = null

    /** A message for the snackbar (a TV refusing the stream). */
    var onError: ((String) -> Unit)? = null

    /** A Chromecast was found on the network. */
    var isAvailable by mutableStateOf(false)
        private set

    /** Casting works on this device (DLNA always, Chromecast with Google Play services): the Cast button shows. */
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
        if (state != CastState.CONNECTED && renderer == null) {
            deviceName = null
            current = null
        }
    }

    private val sessionListener = object : SessionManagerListener<CastSession> {
        override fun onSessionStarted(session: CastSession, sessionId: String) = connected(session)

        override fun onSessionResumed(session: CastSession, wasSuspended: Boolean) = connected(session)

        override fun onSessionEnded(session: CastSession, error: Int) {
            if (renderer == null) disconnected()
        }

        override fun onSessionStarting(session: CastSession) = Unit

        override fun onSessionStartFailed(session: CastSession, error: Int) = Unit

        override fun onSessionEnding(session: CastSession) = Unit

        override fun onSessionResuming(session: CastSession, sessionId: String) = Unit

        override fun onSessionResumeFailed(session: CastSession, error: Int) = Unit

        override fun onSessionSuspended(session: CastSession, reason: Int) = Unit
    }

    /** A DLNA route picked or left in the Cast button's list (Chromecasts are the Cast SDK's). */
    private val routerCallback = object : MediaRouter.Callback() {
        override fun onRouteSelected(router: MediaRouter, route: MediaRouter.RouteInfo, reason: Int) {
            val device = route.extras?.getString(DlnaRouteProvider.EXTRA_UDN)?.let { dlna?.device(it) } ?: return
            // From a Chromecast: what played there stays there.
            disconnected()
            renderer = DlnaRenderer(device)
            deviceName = route.name
        }

        override fun onRouteUnselected(router: MediaRouter, route: MediaRouter.RouteInfo, reason: Int) {
            val leaving = renderer ?: return
            if (route.extras?.getString(DlnaRouteProvider.EXTRA_UDN) != leaving.device.udn) return
            if (current != null) scope.launch { runCatching { leaving.stop() } }
            renderer = null
            disconnected()
        }
    }

    /** What the Cast button lists: Chromecasts (with Google Play services) and DLNA TVs. */
    val routeSelector: MediaRouteSelector
        get() = MediaRouteSelector.Builder()
            .apply { castContext?.mergedSelector?.let(::addSelector) }
            .addControlCategory(DlnaRouteProvider.CATEGORY)
            .build()

    /** On the main thread, once. */
    @Suppress("DEPRECATION")
    fun start(context: Context) {
        if (appContext != null) return
        appContext = context.applicationContext
        startDlna(context.applicationContext)
        isSupported = true
        val shared = runCatching { CastContext.getSharedInstance(context.applicationContext) }.getOrNull() ?: return
        castContext = shared
        shared.addCastStateListener(stateListener)
        shared.sessionManager.addSessionManagerListener(sessionListener, CastSession::class.java)
        isAvailable = shared.castState != CastState.NO_DEVICES_AVAILABLE
        shared.sessionManager.currentCastSession?.takeIf { it.isConnected }?.let(::connected)
    }

    private fun startDlna(context: Context) {
        val router = runCatching { MediaRouter.getInstance(context) }.getOrNull() ?: return
        val provider = DlnaRouteProvider(context)
        dlna = provider
        router.addProvider(provider)
        // No discovery asked here: only a Cast button on screen searches.
        router.addCallback(MediaRouteSelector.Builder().addControlCategory(DlnaRouteProvider.CATEGORY).build(), routerCallback)
    }

    private val session: CastSession? get() = castContext?.sessionManager?.currentCastSession

    private fun connected(session: CastSession) {
        deviceName = session.castDevice?.friendlyName ?: ""
    }

    private fun disconnected() {
        dlnaLoad?.cancel()
        deviceName = null
        current = null
        isPlaying = false
    }

    /** Plays [request] on the Chromecast or the DLNA TV; false when none is connected. */
    fun load(request: PlaybackRequest): Boolean {
        renderer?.let { target ->
            loadOnTv(target, request)
            return true
        }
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

    /**
     * A DLNA TV resolves names with the network's DNS: the address by IP when that DNS blocks the provider (as for VLC),
     * and a channel in MPEG-TS rather than HLS, which TVs rarely play.
     */
    private fun loadOnTv(target: DlnaRenderer, request: PlaybackRequest) {
        val start = if (request.isLive) 0 else request.startPositionMillis
        val address = (request.vlcUrl ?: request.url).let { if (request.isLive) Dlna.preferTransportStream(it) else it }
        current = request
        positionMillis = start
        durationMillis = 0
        isPlaying = true
        dlnaLoad?.cancel()
        dlnaLoad = scope.launch {
            try {
                target.open(address, request.title, request.isLive, request.artworkUrl, start)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (renderer !== target || current !== request) return@launch
                current = null
                isPlaying = false
                val reason = error.message ?: error.javaClass.simpleName
                appContext?.let { onError?.invoke(it.getString(R.string.dlna_failed, target.device.name, reason)) }
            }
        }
    }

    /** Reads the Chromecast's or the TV's position and state; the bar calls it every second. */
    suspend fun poll() {
        renderer?.let { target ->
            // Not while the TV is still being given the stream: it answers STOPPED meanwhile.
            if (dlnaLoad?.isActive == true) return
            runCatching { target.position() }.onSuccess {
                positionMillis = it.positionMillis
                durationMillis = it.durationMillis
            }
            runCatching { target.transportState() }.onSuccess { isPlaying = it == "PLAYING" || it == "TRANSITIONING" }
            return
        }
        val client = session?.remoteMediaClient ?: return
        isPlaying = client.isPlaying || client.isBuffering
        positionMillis = client.approximateStreamPosition
        durationMillis = client.streamDuration.coerceAtLeast(0)
    }

    fun togglePause() {
        renderer?.let { target ->
            val pausing = isPlaying
            isPlaying = !pausing
            scope.launch { runCatching { if (pausing) target.pause() else target.play() } }
            return
        }
        val client = session?.remoteMediaClient ?: return
        if (client.isPlaying) client.pause() else client.play()
    }

    fun seekTo(millis: Long) {
        renderer?.let { target ->
            positionMillis = millis.coerceAtLeast(0)
            scope.launch { runCatching { target.seek(millis.coerceAtLeast(0)) } }
            return
        }
        session?.remoteMediaClient?.seek(MediaSeekOptions.Builder().setPosition(millis.coerceAtLeast(0)).build())
    }

    /** Stops what plays; the Chromecast or the TV stays connected for the next one. */
    fun stop() {
        renderer?.let { target ->
            dlnaLoad?.cancel()
            scope.launch { runCatching { target.stop() } }
        }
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
