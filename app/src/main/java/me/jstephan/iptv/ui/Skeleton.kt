package me.jstephan.iptv.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.unit.dp

private const val ROWS = 4
private const val POSTERS = 8
private const val PULSE_MILLIS = 900

/** Home's shape while the lists load: row titles and posters, pulsing, where the real ones will appear. */
@Composable
fun HomeSkeleton(modifier: Modifier = Modifier) {
    val layout = LocalAppLayout.current
    val pulse by rememberInfiniteTransition(label = "skeleton").animateFloat(
        initialValue = 0.35f,
        targetValue = 0.8f,
        animationSpec = infiniteRepeatable(tween(PULSE_MILLIS), RepeatMode.Reverse),
        label = "pulse",
    )
    val shape = RoundedCornerShape(10.dp)
    Column(
        modifier.fillMaxSize().clipToBounds().alpha(pulse).padding(vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(28.dp),
    ) {
        repeat(ROWS) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.padding(horizontal = layout.gutter)) {
                    Column(Modifier.width(140.dp).height(16.dp).background(Palette.SurfaceHigh, shape)) {}
                }
                Row(Modifier.padding(horizontal = layout.gutter), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    repeat(POSTERS) {
                        Column(Modifier.width(layout.posterWidth).aspectRatio(2f / 3f).background(Palette.Surface, shape)) {}
                    }
                }
            }
        }
    }
}
