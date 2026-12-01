package me.jstephan.iptv.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.SubcomposeAsyncImage
import me.jstephan.iptv.R
import me.jstephan.iptv.model.MediaItem
import me.jstephan.iptv.model.MediaKind
import kotlin.math.absoluteValue

/** Clickable with the remote too: lifts and outlines what has the focus (Android TV, keyboards). */
@Composable
fun Modifier.focusLift(shape: RoundedCornerShape, onClick: () -> Unit, onLongClick: (() -> Unit)? = null): Modifier {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (focused) 1.08f else 1f, label = "focus")
    return this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .border(if (focused) 2.dp else 0.dp, if (focused) Color.White else Color.Transparent, shape)
        .clip(shape)
        .combinedClickable(interactionSource = interaction, indication = null, onLongClick = onLongClick, onClick = onClick)
}

/** The item's artwork, or a gradient with its name when it has none (or it doesn't load). */
@Composable
fun Artwork(url: String?, name: String, modifier: Modifier = Modifier, contentScale: ContentScale = ContentScale.Crop) {
    SubcomposeAsyncImage(
        model = url,
        contentDescription = name,
        contentScale = contentScale,
        modifier = modifier,
        loading = { GeneratedArtwork(name) },
        error = { GeneratedArtwork(name) },
    )
}

@Composable
private fun GeneratedArtwork(name: String) {
    val hue = (name.hashCode().absoluteValue % 360).toFloat()
    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.linearGradient(listOf(Color.hsv(hue, 0.55f, 0.45f), Color.hsv((hue + 40) % 360, 0.6f, 0.2f)))),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            name,
            color = Color.White,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(8.dp),
        )
    }
}

private val posterShape = RoundedCornerShape(8.dp)

/** A poster (films, series) or a logo tile (channels), with the name under channel logos. [width] null: the grid cell's. */
@Composable
fun PosterCard(item: MediaItem, width: Dp?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val isLive = item.kind == MediaKind.LIVE
    Column(if (width != null) modifier.width(width) else modifier.fillMaxWidth()) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(if (isLive) 16f / 9f else 2f / 3f)
                .focusLift(posterShape, onClick)
                .background(Palette.Surface),
        ) {
            Artwork(
                item.posterUrl,
                item.name,
                Modifier.fillMaxSize().padding(if (isLive) 12.dp else 0.dp),
                if (isLive) ContentScale.Fit else ContentScale.Crop,
            )
        }
        if (isLive) {
            Text(
                item.name,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

/** A titled horizontal row of posters; with [onSeeAll], a "See all" at the end of the title opens the whole list. */
@Composable
fun PosterRow(title: String, items: List<MediaItem>, posterWidth: Dp, onSeeAll: (() -> Unit)? = null, onOpen: (MediaItem) -> Unit) {
    if (items.isEmpty()) return
    Column(Modifier.padding(vertical = 8.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = LocalAppLayout.current.gutter, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            onSeeAll?.let { seeAll ->
                Text(
                    stringResource(R.string.see_all),
                    style = MaterialTheme.typography.labelLarge,
                    color = Palette.AccentSoft,
                    modifier = Modifier.focusLift(RoundedCornerShape(8.dp), seeAll).padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
        }
        LazyRow(contentPadding = PaddingValues(horizontal = LocalAppLayout.current.gutter, vertical = 6.dp)) {
            items(items, key = { it.id }, contentType = { "poster" }) { item ->
                PosterCard(item, posterWidth, onClick = { onOpen(item) }, modifier = Modifier.padding(end = 12.dp))
            }
        }
    }
}

/** Posters as many abreast as fit, lazily: the browse tabs and See all. */
@Composable
fun PosterGrid(items: List<MediaItem>, onOpen: (MediaItem) -> Unit, header: (@Composable () -> Unit)? = null) {
    val layout = LocalAppLayout.current
    LazyVerticalGrid(
        columns = GridCells.Adaptive(layout.posterWidth),
        contentPadding = PaddingValues(horizontal = layout.gutter, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        // Across the whole width, above the posters (Continue watching on Films and Series).
        header?.let { content -> item(key = "header", span = { GridItemSpan(maxLineSpan) }, contentType = "header") { content() } }
        items(items, key = { it.id }, contentType = { "poster" }) { item ->
            PosterCard(item, width = null, onClick = { onOpen(item) })
        }
    }
}
