package me.jstephan.iptv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import me.jstephan.iptv.R
import me.jstephan.iptv.player.PlaybackEngine
import me.jstephan.iptv.player.TrackOption

private val rowShape = RoundedCornerShape(10.dp)

/** The stream's audio tracks and subtitles (with Off), the current ones ticked; picking one closes the panel. */
@Composable
fun TracksPanel(engine: PlaybackEngine, modifier: Modifier = Modifier, onClose: () -> Unit) {
    val focus = remember { FocusRequester() }
    val subtitlesOff = engine.subtitleTracks.none { it.isSelected }
    LazyColumn(
        modifier.width(380.dp).fillMaxHeight().background(Color.Black.copy(alpha = 0.85f)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        item(key = "audio") { Heading(R.string.audio) }
        items(engine.audioTracks, key = { "a" + it.id }) { track ->
            val first = track == engine.audioTracks.firstOrNull()
            TrackRow(trackName(track), track.isSelected, if (first) Modifier.focusRequester(focus) else Modifier) {
                engine.selectAudio(track.id)
                onClose()
            }
        }
        if (engine.audioTracks.isEmpty()) item(key = "no-audio") { Empty() }
        item(key = "subtitles") { Heading(R.string.subtitles) }
        item(key = "off") {
            TrackRow(
                stringResource(R.string.subtitles_off),
                subtitlesOff,
                if (engine.audioTracks.isEmpty()) Modifier.focusRequester(focus) else Modifier,
            ) {
                engine.selectSubtitle(null)
                onClose()
            }
        }
        items(engine.subtitleTracks, key = { "s" + it.id }) { track ->
            TrackRow(trackName(track), track.isSelected) {
                engine.selectSubtitle(track.id)
                onClose()
            }
        }
    }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}

@Composable
private fun trackName(track: TrackOption) = track.label ?: stringResource(R.string.track_number, track.number)

@Composable
private fun Heading(text: Int) {
    Text(
        stringResource(text).uppercase(),
        style = MaterialTheme.typography.labelMedium,
        color = Palette.TextDim,
        modifier = Modifier.padding(start = 12.dp, top = 12.dp, bottom = 4.dp),
    )
}

@Composable
private fun Empty() {
    Text(stringResource(R.string.no_tracks), color = Palette.TextDim, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
}

@Composable
private fun TrackRow(name: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier.fillMaxWidth().focusLift(rowShape, onClick).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (selected) {
            Icon(
                painterResource(R.drawable.ic_check),
                contentDescription = null,
                tint = Palette.AccentSoft,
                modifier = Modifier.size(20.dp),
            )
        } else {
            Spacer(Modifier.size(20.dp))
        }
        Text(name, fontWeight = if (selected) FontWeight.SemiBold else null)
    }
}
