package me.jstephan.iptv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import me.jstephan.iptv.AppViewModel
import me.jstephan.iptv.data.EncryptedDns
import me.jstephan.iptv.data.attempt
import me.jstephan.iptv.model.MediaItem
import me.jstephan.iptv.model.PlaybackRequest
import me.jstephan.iptv.player.Media3Engine
import me.jstephan.iptv.player.PlaybackEngine

/**
 * Live TV's channel panel, as on iptv for Apple: the selected channel playing, silent, in place of its logo. Starts once the
 * selection has rested [PREVIEW_DELAY_MILLIS] (not for every channel passed while moving through the list: each start asks
 * the portal for a stream), and never while something plays: providers often allow a single stream at a time. The logo stays
 * until the picture comes.
 */
@Composable
fun ChannelPreview(model: AppViewModel, channel: MediaItem, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var engine by remember(channel.id) { mutableStateOf<PlaybackEngine?>(null) }
    // Off as soon as a stream is asked for the player, not once it plays: portals often allow a single stream.
    val idle = model.playback == null && !model.isPreparingPlayback && !model.cast.isConnected
    LaunchedEffect(channel.id, idle) {
        if (!idle) return@LaunchedEffect
        delay(PREVIEW_DELAY_MILLIS)
        val request = model.previewRequest(channel) ?: return@LaunchedEffect
        val preview = Media3Engine(context, request, controlsMedia = false).also { it.mute() }
        engine = preview
        try {
            // Until another channel is selected, a player opens, or the panel goes.
            awaitCancellation()
        } finally {
            preview.release()
            engine = null
        }
    }
    val playing = engine
    val showsPicture = playing != null && playing.isPlaying && !playing.isBuffering && playing.failure == null
    Box(modifier.background(Palette.Surface)) {
        if (playing != null) key(playing) { playing.Surface(Modifier.fillMaxSize()) }
        // Drawn over the video view until the picture comes, so a black or frozen first frame never shows.
        if (!showsPicture) {
            Box(Modifier.fillMaxSize().background(Palette.Surface)) {
                Artwork(channel.posterUrl, channel.name, Modifier.fillMaxSize().padding(32.dp), ContentScale.Fit)
            }
        }
    }
}

/**
 * The stream of [channel] for the preview, without playing it: null when it can't be had, in the demo, or while something
 * plays (here or on a Chromecast). Portals often allow one stream at a time.
 */
private suspend fun AppViewModel.previewRequest(channel: MediaItem): PlaybackRequest? {
    val client = client ?: return null
    val busy = playback != null || isPreparingPlayback || cast.isConnected
    if (isDemo || busy) return null
    val url = attempt { client.streamUrl(channel) }.getOrNull() ?: return null
    return PlaybackRequest(
        url = url,
        title = channel.name,
        headers = client.streamHeaders,
        channel = channel,
        vlcUrl = EncryptedDns.playableByVlc(url).takeIf { it != url },
    )
}

/** How long the selection rests before its stream is asked for. */
private const val PREVIEW_DELAY_MILLIS = 700L
