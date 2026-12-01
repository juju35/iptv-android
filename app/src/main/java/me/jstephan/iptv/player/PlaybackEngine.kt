package me.jstephan.iptv.player

import android.content.Context
import android.net.Uri
import android.view.LayoutInflater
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
import androidx.media3.common.C
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import me.jstephan.iptv.R
import me.jstephan.iptv.data.Http
import me.jstephan.iptv.model.PlaybackRequest
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.util.VLCVideoLayout
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import androidx.media3.common.MediaItem as Media3Item

/** An audio or subtitle track: [label] from the stream (language, name), or null when it has none ("Track [number]"). */
data class TrackOption(val id: String, val label: String?, val number: Int, val isSelected: Boolean)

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

    var audioTracks by mutableStateOf<List<TrackOption>>(emptyList())
        protected set
    var subtitleTracks by mutableStateOf<List<TrackOption>>(emptyList())
        protected set

    abstract fun play()

    open fun selectAudio(id: String) = Unit

    /** Null: subtitles off. */
    open fun selectSubtitle(id: String?) = Unit

    abstract fun pause()

    abstract fun seekTo(millis: Long)

    open fun setAudioDelay(millis: Long) = Unit

    /** No sound (Live TV's preview). */
    open fun mute() = Unit

    /** Reads the position again: called a few times a second while the screen shows. */
    open fun poll() = Unit

    abstract fun release()

    @Composable
    abstract fun Surface(modifier: Modifier)

    companion object {
        /** [failure] when Media3 can't decode any of the stream's sound (AC3, DTS…): the screen hands over to VLC. */
        const val AUDIO_UNSUPPORTED = "AUDIO_UNSUPPORTED"
    }
}

/** Media3 / ExoPlayer: HLS, MPEG-TS, MP4, MKV with the device's decoders. */
@OptIn(UnstableApi::class)
class Media3Engine(context: Context, request: PlaybackRequest, private val controlsMedia: Boolean = true) : PlaybackEngine() {
    private val player: ExoPlayer
    private val session: MediaSession?

    init {
        val http = OkHttpDataSource.Factory(Http.client)
            .setUserAgent(request.headers["User-Agent"] ?: Http.USER_AGENT)
            .setDefaultRequestProperties(request.headers - "User-Agent")
        player = ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(context).setDataSourceFactory(http))
            .build()
        // The system's media controls, headset buttons and the TV remote's media keys, and Google Assistant on TV.
        // Not for a preview: the system's controls and the remote's media keys stay with what really plays.
        session = if (controlsMedia) MediaSession.Builder(context, player).setId("iptv-${sessions.incrementAndGet()}").build() else null
        val metadata = MediaMetadata.Builder()
            .setTitle(request.title)
            .setSubtitle(request.subtitle)
            .setArtworkUri(request.artworkUrl?.let(Uri::parse))
            .build()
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

                override fun onTracksChanged(tracks: Tracks) {
                    audioTracks = options(tracks, C.TRACK_TYPE_AUDIO)
                    subtitleTracks = options(tracks, C.TRACK_TYPE_TEXT)
                    // Sound the device can't decode (AC3, DTS…): Media3 would play the picture alone, silently. Failing
                    // hands over to VLC, where it stopped. Not for a preview, which plays without sound anyway.
                    val audio = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO && it.length > 0 }
                    if (controlsMedia && audio.isNotEmpty() && audio.none { it.isSupported }) failure = AUDIO_UNSUPPORTED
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

    override fun selectAudio(id: String) = select(C.TRACK_TYPE_AUDIO, id)

    override fun selectSubtitle(id: String?) {
        if (id == null) {
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                .build()
        } else {
            select(C.TRACK_TYPE_TEXT, id)
        }
    }

    /** [id]: "group:track" in the current tracks. */
    private fun select(type: Int, id: String) {
        val (groupIndex, trackIndex) = id.split(':').map(String::toInt)
        val group = player.currentTracks.groups.getOrNull(groupIndex) ?: return
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(type, false)
            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, trackIndex))
            .build()
    }

    private fun options(tracks: Tracks, type: Int): List<TrackOption> {
        var number = 0
        return tracks.groups.withIndex().filter { it.value.type == type }.flatMap { (groupIndex, group) ->
            (0 until group.length).filter(group::isTrackSupported).map { trackIndex ->
                val format = group.getTrackFormat(trackIndex)
                TrackOption("$groupIndex:$trackIndex", label(format.label, format.language), ++number, group.isTrackSelected(trackIndex))
            }
        }
    }

    override fun mute() {
        player.volume = 0f
    }

    override fun release() {
        session?.release()
        player.release()
    }

    @Composable
    override fun Surface(modifier: Modifier) {
        AndroidView(
            factory = { context ->
                // A preview (no media controls) draws into a TextureView, which follows the panel's rounded corners.
                val view = if (controlsMedia) {
                    PlayerView(context).apply {
                        useController = false
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    }
                } else {
                    LayoutInflater.from(context).inflate(R.layout.preview_player_view, FrameLayout(context), false) as PlayerView
                }
                view.apply { player = this@Media3Engine.player }
            },
            modifier = modifier,
            // The view goes (picture-in-picture, tabletop): it lets go of the player for the next one.
            onRelease = { it.player = null },
        )
    }
}

/** The stream's name for a track, else its language in the user's language ("fr" → "French"). */
private fun label(name: String?, language: String?): String? = name?.takeIf { it.isNotBlank() }
    ?: language?.takeIf { it.isNotBlank() && it != "und" }?.let { code ->
        Locale.forLanguageTag(code).getDisplayLanguage(Locale.getDefault()).replaceFirstChar { it.titlecase(Locale.getDefault()) }
    }

private val sessions = AtomicInteger()

/** One libVLC for the app: creating it takes a few hundred milliseconds, too long for each channel zapped to. */
private object VlcLibrary {
    @Volatile
    private var instance: LibVLC? = null

    fun get(context: Context): LibVLC = instance ?: synchronized(this) {
        instance ?: LibVLC(context.applicationContext, arrayListOf("--http-reconnect", "--network-caching=1500", "--no-stats"))
            .also { instance = it }
    }
}

/** libVLC: plays what Media3 can't, and shifts the sound. */
class VlcEngine(context: Context, request: PlaybackRequest) : PlaybackEngine() {
    private val vlc = VlcLibrary.get(context)
    private var attached: VLCVideoLayout? = null
    private var released = false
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
                    refreshTracks()
                }
                MediaPlayer.Event.ESAdded, MediaPlayer.Event.ESDeleted, MediaPlayer.Event.ESSelected -> refreshTracks()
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

    override fun selectAudio(id: String) {
        player.setAudioTrack(id.toInt())
        refreshTracks()
    }

    override fun selectSubtitle(id: String?) {
        player.spuTrack = id?.toInt() ?: DISABLED
        refreshTracks()
    }

    /** VLC's lists, without its "Disable" entry (id -1). */
    private fun refreshTracks() {
        audioTracks = vlcOptions(player.audioTracks, player.audioTrack)
        subtitleTracks = vlcOptions(player.spuTracks, player.spuTrack)
    }

    private fun vlcOptions(tracks: Array<MediaPlayer.TrackDescription>?, selected: Int) =
        tracks.orEmpty().filter { it.id != DISABLED }.mapIndexed { index, track ->
            TrackOption(track.id.toString(), label(track.name, null), index + 1, track.id == selected)
        }

    override fun setAudioDelay(millis: Long) {
        if (player.setAudioDelay(millis * 1000)) audioDelayMillis = millis
    }

    override fun release() {
        player.stop()
        player.detachViews()
        attached = null
        released = true
        player.release()
    }

    @Composable
    override fun Surface(modifier: Modifier) {
        AndroidView(
            factory = { context ->
                VLCVideoLayout(context).apply {
                    layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    // A layout replaced (picture-in-picture, tabletop, a fold): the picture moves to this one.
                    if (attached != null) player.detachViews()
                    player.attachViews(this, null, false, false)
                    attached = this
                }
            },
            modifier = modifier,
            onRelease = { layout ->
                // Only the layout showing the picture, not one already replaced, and not once the player is released.
                if (attached === layout && !released) {
                    player.detachViews()
                    attached = null
                }
            },
        )
    }

    private companion object {
        const val FULL_BUFFER = 100f
        const val DISABLED = -1
    }
}
