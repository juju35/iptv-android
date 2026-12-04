package me.jstephan.iptv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.mediarouter.app.MediaRouteButton
import kotlinx.coroutines.delay
import me.jstephan.iptv.AppViewModel
import me.jstephan.iptv.R
import me.jstephan.iptv.player.CastController

private const val SKIP_MILLIS = 10_000L
private const val POLL_MILLIS = 1_000L
private const val SAVE_EVERY_POLLS = 10

/**
 * The Cast button wherever casting works (never on TV: it is the screen). Always shown: the search only runs in earnest from
 * the button. Tapped, it searches and lists the Chromecasts and the DLNA TVs (TVs without Chromecast) in one picker.
 */
@Composable
fun CastButton(cast: CastController, modifier: Modifier = Modifier) {
    if (!cast.isSupported || LocalAppLayout.current.isTv) return
    AndroidView(
        // The button stays visible with or without a device found (mediarouter 1.8: setAlwaysVisible is gone). Its selector
        // is set here rather than by CastButtonFactory, which would list Chromecasts only.
        factory = { context -> MediaRouteButton(context).also { it.routeSelector = cast.routeSelector } },
        modifier = modifier.size(48.dp),
    )
}

/** What plays on the Chromecast or the TV: artwork, title, position, back 10 s, play / pause, forward 10 s and stop. */
@Composable
fun CastBar(model: AppViewModel, modifier: Modifier = Modifier) {
    val cast = model.cast
    val request = cast.current ?: return
    LaunchedEffect(request) {
        var polls = 0
        while (true) {
            cast.poll()
            if (++polls % SAVE_EVERY_POLLS == 0) model.saveProgress(request, cast.positionMillis, cast.durationMillis)
            delay(POLL_MILLIS)
        }
    }
    Column(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Palette.SurfaceHigh),
    ) {
        if (!request.isLive && cast.durationMillis > 0) {
            LinearProgressIndicator(
                progress = { (cast.positionMillis.toFloat() / cast.durationMillis).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().size(height = 3.dp, width = 0.dp),
            )
        }
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)).background(Palette.Surface)) {
                Artwork(request.artworkUrl, request.title, Modifier.fillMaxSize())
            }
            Column(Modifier.weight(1f)) {
                Text(request.title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    stringResource(R.string.cast_playing_on, cast.deviceName.orEmpty()),
                    style = MaterialTheme.typography.bodySmall,
                    color = Palette.TextDim,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (request.isLive) {
                BarButton(R.drawable.ic_up, R.string.previous_channel) { model.zap(-1) }
                BarButton(R.drawable.ic_down, R.string.next_channel) { model.zap(1) }
            } else {
                BarButton(R.drawable.ic_rewind, R.string.rewind) { cast.seekTo(cast.positionMillis - SKIP_MILLIS) }
            }
            if (cast.isPlaying) {
                BarButton(R.drawable.ic_pause, R.string.pause, cast::togglePause)
            } else {
                BarButton(R.drawable.ic_play, R.string.play, cast::togglePause)
            }
            if (!request.isLive) BarButton(R.drawable.ic_forward, R.string.forward) { cast.seekTo(cast.positionMillis + SKIP_MILLIS) }
            BarButton(R.drawable.ic_close, R.string.cast_stop) {
                model.saveProgress(request, cast.positionMillis, cast.durationMillis)
                cast.stop()
            }
        }
    }
}

@Composable
private fun BarButton(icon: Int, label: Int, onClick: () -> Unit) {
    IconButton(onClick = onClick) { Icon(painterResource(icon), contentDescription = stringResource(label)) }
}
