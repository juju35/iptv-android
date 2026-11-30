package me.jstephan.iptv.player

import android.content.Context
import android.net.Uri
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import me.jstephan.iptv.data.Http
import me.jstephan.iptv.model.PlaybackRequest
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.util.VLCVideoLayout
import androidx.media3.common.MediaItem as Media3Item

/** What the player screen drives, whichever engine plays: Compose state, updated on the main thread. */
abstract class PlaybackEngine {
    var isPlaying by mutableStateOf(false)
        protected set
    var isBuffering by mutableStateOf(true)
        protected set
    var positionMillis by mutableLongStateOf(0L)
        protected set
    var durationMillis by mutableLongStateOf(0L)
        protected set
    var hasEnded by mutableStateOf(false)
        protected set

    /** Set when the stream can't be played: the screen may hand over to another engine. */
    var failure by mutableStateOf<String?>(null)
        protected set

    /** Audio delay in milliseconds (positive: sound later); only VLC offers it. */
    open val supportsAudioDelay: Boolean = false
    var audioDelayMillis by mutableLongStateOf(0L)
        protected set

    abstract fun play()

    abstract fun pause()

    abstract fun seekTo(millis: Long)

    open fun setAudioDelay(millis: Long) = Unit

    /** Reads the position again: called a few times a second while the screen shows. */
    open fun poll() = Unit

    abstract fun release()

    @Composable
    abstract fun Surface(modifier: Modifier)
}

/** Media3 / ExoPlayer: HLS, MPEG-TS, MP4, MKV with the device's decoders. */
@OptIn(UnstableApi::class)
class Media3Engine(context: Context, request: PlaybackRequest) : PlaybackEngine() {
    private val player: ExoPlayer

    init {
        val http = OkHttpDataSource.Factory(Http.client)
            .setUserAgent(request.headers["User-Agent"] ?: Http.USER_AGENT)
            .setDefaultRequestProperties(request.headers - "User-Agent")
        player = ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(context).setDataSourceFactory(http))
            .build()
        val metadata = MediaMetadata.Builder().setTitle(request.title).setSubtitle(request.subtitle).build()
        player.setMediaItem(Media3Item.Builder().setUri(request.url).setMediaMetadata(metadata).build(), request.startPositionMillis)
        player.addListener(
            object : Player.Listener {
                override fun onIsPlayingChanged(playing: Boolean) {
                    isPlaying = playing
                }

                override fun onPlaybackStateChanged(state: Int) {
                    isBuffering = state == Player.STATE_BUFFERING || state == Player.STATE_IDLE
                    hasEnded = state == Player.STATE_ENDED
                    poll()
                }

                override fun onPlayerError(error: PlaybackException) {
                    // A live stream that drifted behind the window: back to the live edge rather than fail.
                    if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                        player.seekToDefaultPosition()
                        player.prepare()
                    } else {
                        failure = error.errorCodeName
                    }
                }
            },
        )
        player.playWhenReady = true
        player.prepare()
    }

    override fun play() = player.play()

    override fun pause() = player.pause()

    override fun seekTo(millis: Long) = player.seekTo(millis)

    override fun poll() {
        positionMillis = player.currentPosition.coerceAtLeast(0)
        durationMillis = player.duration.takeIf { it > 0 } ?: 0
    }

    override fun release() = player.release()

    @Composable
    override fun Surface(modifier: Modifier) {
        AndroidView(
            factory = { context ->
                PlayerView(context).apply {
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    player = this@Media3Engine.player
                }
            },
            modifier = modifier,
        )
    }
}

/** libVLC: plays what Media3 can't, and shifts the sound. */
class VlcEngine(context: Context, request: PlaybackRequest) : PlaybackEngine() {
    private val vlc = LibVLC(context, arrayListOf("--http-reconnect", "--network-caching=1500", "--no-stats"))
    private val player = MediaPlayer(vlc)

    override val supportsAudioDelay: Boolean = true

    init {
        val media = Media(vlc, Uri.parse(request.vlcUrl ?: request.url))
        request.headers["User-Agent"]?.let { media.addOption(":http-user-agent=$it") }
        if (request.startPositionMillis > 0) media.addOption(":start-time=${request.startPositionMillis / 1000.0}")
        player.media = media
        media.release()
        player.setEventListener { event ->
            when (event.type) {
                MediaPlayer.Event.Playing -> {
                    isPlaying = true
                    isBuffering = false
                }
                MediaPlayer.Event.Paused, MediaPlayer.Event.Stopped -> isPlaying = false
                MediaPlayer.Event.Buffering -> isBuffering = event.buffering < FULL_BUFFER
                MediaPlayer.Event.TimeChanged -> positionMillis = event.timeChanged
                MediaPlayer.Event.LengthChanged -> durationMillis = event.lengthChanged
                MediaPlayer.Event.EndReached -> hasEnded = true
                MediaPlayer.Event.EncounteredError -> failure = "VLC"
                else -> Unit
            }
        }
        player.play()
    }

    override fun play() = player.play()

    override fun pause() = player.pause()

    override fun seekTo(millis: Long) {
        player.time = millis
        positionMillis = millis
    }

    override fun setAudioDelay(millis: Long) {
        if (player.setAudioDelay(millis * 1000)) audioDelayMillis = millis
    }

    override fun release() {
        player.stop()
        player.detachViews()
        player.release()
        vlc.release()
    }

    @Composable
    override fun Surface(modifier: Modifier) {
        AndroidView(
            factory = { context ->
                VLCVideoLayout(context).apply {
                    layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    player.attachViews(this, null, false, false)
                }
            },
            modifier = modifier,
        )
    }

    private companion object {
        const val FULL_BUFFER = 100f
    }
}
