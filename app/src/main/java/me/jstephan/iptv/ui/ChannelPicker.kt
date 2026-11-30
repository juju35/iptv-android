package me.jstephan.iptv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import me.jstephan.iptv.AppViewModel
import me.jstephan.iptv.model.MediaItem

/** The list the channel playing was picked from, over the video, scrolled to it: pick one to switch. */
@Composable
fun ChannelPicker(model: AppViewModel, current: MediaItem, modifier: Modifier = Modifier, onPick: (MediaItem) -> Unit) {
    val queue = model.liveQueue.ifEmpty { listOf(current) }
    val start = queue.indexOfFirst { it.id == current.id }.coerceAtLeast(0)
    val state = rememberLazyListState(initialFirstVisibleItemIndex = start)
    val clock = rememberClock()
    LazyColumn(
        modifier.width(420.dp).fillMaxHeight().background(Color.Black.copy(alpha = 0.82f)),
        state = state,
        contentPadding = PaddingValues(12.dp),
    ) {
        items(queue, key = { it.id }, contentType = { "channel" }) { channel ->
            ChannelRow(channel, model.guide, clock, channel.id == current.id, onClick = { onPick(channel) })
        }
    }
}
