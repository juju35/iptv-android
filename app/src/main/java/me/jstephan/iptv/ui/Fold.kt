package me.jstephan.iptv.ui

import android.app.Activity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import androidx.window.layout.WindowLayoutInfo
import kotlinx.coroutines.flow.map

/**
 * A foldable's hinge that matters for the layout: one that separates the screen (a hinge, or a fold half open), in window
 * pixels along the axis it crosses. Tabletop: half open, fold horizontal, the bottom half on the table.
 */
@Immutable
data class Fold(val isVertical: Boolean, val isTabletop: Boolean, val startPx: Int, val endPx: Int) {
    companion object {
        fun of(info: WindowLayoutInfo): Fold? {
            val feature = info.displayFeatures.filterIsInstance<FoldingFeature>().firstOrNull() ?: return null
            val halfOpen = feature.state == FoldingFeature.State.HALF_OPENED
            if (!feature.isSeparating && !halfOpen) return null
            val isVertical = feature.orientation == FoldingFeature.Orientation.VERTICAL
            val bounds = feature.bounds
            return Fold(
                isVertical = isVertical,
                isTabletop = halfOpen && !isVertical,
                startPx = if (isVertical) bounds.left else bounds.top,
                endPx = if (isVertical) bounds.right else bounds.bottom,
            )
        }
    }
}

/** The activity's fold, followed as the device opens and closes; null on other devices. */
@Composable
fun rememberFold(): Fold? {
    val activity = LocalContext.current as? Activity ?: return null
    val flow = remember(activity) { WindowInfoTracker.getOrCreate(activity).windowLayoutInfo(activity).map(Fold::of) }
    val fold by flow.collectAsState(initial = null)
    return fold
}
