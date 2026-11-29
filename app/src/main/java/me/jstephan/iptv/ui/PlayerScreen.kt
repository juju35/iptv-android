package me.jstephan.iptv.ui

import android.app.Activity
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay
import me.jstephan.iptv.data.Http
import me.jstephan.iptv.data.IptvClient
import me.jstephan.iptv.model.PlaybackRequest

/**
 * Full-screen playback with Media3 (HLS, MPEG-TS, MP4, MKV). The provider's stream headers go with every request, the screen
 * stays on, and a Stalker portal hears from the box every 30 s so it doesn't cut the stream.
 */
@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(request: PlaybackRequest, client: IptvClient?, onClose: () -> Unit) {
    val context = LocalContext.current
    val player = remember(request) {
        val http = OkHttpDataSource.Factory(Http.client)
            .setUserAgent(request.headers["User-Agent"] ?: Http.USER_AGENT)
            .setDefaultRequestProperties(request.headers - "User-Agent")
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(context).setDataSourceFactory(http))
            .build()
            .apply {
                val metadata = MediaMetadata.Builder().setTitle(request.title).setSubtitle(request.subtitle).build()
                setMediaItem(MediaItem.Builder().setUri(request.url).setMediaMetadata(metadata).build())
                playWhenReady = true
                prepare()
            }
    }
    DisposableEffect(player) {
        val window = (context as? Activity)?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val insets = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        insets?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        insets?.hide(WindowInsetsCompat.Type.systemBars())
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                // A live stream that drifted behind the window: back to the live edge rather than stop.
                if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                    player.seekToDefaultPosition()
                    player.prepare()
                }
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
            insets?.show(WindowInsetsCompat.Type.systemBars())
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }
    LaunchedEffect(player, client) {
        if (client == null) return@LaunchedEffect
        while (true) {
            delay(KEEP_ALIVE_MILLIS)
            client.keepAlive()
        }
    }
    BackHandler(onBack = onClose)
    AndroidView(
        factory = { viewContext ->
            PlayerView(viewContext).apply {
                this.player = player
                keepScreenOn = true
                setShowNextButton(false)
                setShowPreviousButton(false)
                if (request.isLive) setShowFastForwardButton(false)
                if (request.isLive) setShowRewindButton(false)
            }
        },
        modifier = Modifier.fillMaxSize().background(Color.Black),
    )
}

private const val KEEP_ALIVE_MILLIS = 30_000L
