package me.jstephan.iptv.ui

import android.app.Activity
import android.view.View
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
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
import me.jstephan.iptv.R
import me.jstephan.iptv.data.GuideMerge
import me.jstephan.iptv.data.GuideStore
import me.jstephan.iptv.data.Http
import me.jstephan.iptv.data.IptvClient
import me.jstephan.iptv.model.MediaItem as Channel
import me.jstephan.iptv.model.PlaybackRequest

/**
 * Full-screen playback with Media3 (HLS, MPEG-TS, MP4, MKV). The provider's stream headers go with every request, the screen
 * stays on, and a Stalker portal hears from the box every 30 s so it doesn't cut the stream.
 */
@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(request: PlaybackRequest, client: IptvClient?, guide: GuideStore?, onClose: () -> Unit) {
    val context = LocalContext.current
    var controlsShown by remember { mutableStateOf(true) }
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
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { viewContext ->
                PlayerView(viewContext).apply {
                    this.player = player
                    keepScreenOn = true
                    setShowNextButton(false)
                    setShowPreviousButton(false)
                    if (request.isLive) setShowFastForwardButton(false)
                    if (request.isLive) setShowRewindButton(false)
                    setControllerVisibilityListener(PlayerView.ControllerVisibilityListener { controlsShown = it == View.VISIBLE })
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
        val channel = request.channel
        if (channel != null && controlsShown) LiveInfo(channel, guide)
    }
}

/** Over the controls of a channel: what's on, how far it has gone, and what comes next. */
@Composable
private fun LiveInfo(channel: Channel, guide: GuideStore?) {
    val clock = rememberClock()
    val (now, after) = GuideMerge.schedule(rememberGuide(channel, guide, clock), clock)
    Column(
        Modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.75f), Color.Transparent)))
            .padding(horizontal = 24.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(channel.name, style = MaterialTheme.typography.labelLarge, color = Palette.AccentSoft)
        Text(now?.title ?: channel.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = Color.White)
        now?.let { programme ->
            Text("${time(programme.startMillis)} – ${time(programme.endMillis)}", color = Palette.TextDim)
            LinearProgressIndicator(progress = { programme.progress(clock) }, modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth())
        }
        after.firstOrNull()?.let { next ->
            Text(stringResource(R.string.next_programme, time(next.startMillis), next.title), color = Palette.TextDim, maxLines = 1)
        }
    }
}

private const val KEEP_ALIVE_MILLIS = 30_000L
