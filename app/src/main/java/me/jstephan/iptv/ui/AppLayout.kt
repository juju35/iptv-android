package me.jstephan.iptv.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Material window size classes: phone, tablet in portrait or an open foldable, tablet in landscape. */
enum class WidthClass { COMPACT, MEDIUM, EXPANDED }

/** How the screens lay out: from the window's width, whether this is Android TV (remote, no touch), and a foldable's hinge. */
@Immutable
data class AppLayout(val width: WidthClass, val isTv: Boolean, val fold: Fold? = null) {
    /** Bottom bar on phones, a rail on the left everywhere else. */
    val usesRail: Boolean get() = isTv || width != WidthClass.COMPACT

    /** Live TV in three panes (lists, channels, selected channel) and details beside lists. */
    val isWide: Boolean get() = isTv || width == WidthClass.EXPANDED

    /** An open foldable in book posture (vertical hinge): two panes, one on each side of it. */
    val bookFold: Fold? get() = fold?.takeIf { it.isVertical && !isWide }

    val tabletopFold: Fold? get() = fold?.takeIf { it.isTabletop }

    val posterWidth: Dp
        get() = when {
            isTv -> 150.dp
            width == WidthClass.COMPACT -> 112.dp
            else -> 140.dp
        }

    val gutter: Dp get() = if (isTv) 48.dp else if (width == WidthClass.COMPACT) 16.dp else 24.dp

    companion object {
        fun of(widthDp: Float, isTv: Boolean, fold: Fold? = null) = AppLayout(
            width = when {
                widthDp < 600 -> WidthClass.COMPACT
                widthDp < 840 -> WidthClass.MEDIUM
                else -> WidthClass.EXPANDED
            },
            isTv = isTv,
            fold = fold,
        )
    }
}

val LocalAppLayout = staticCompositionLocalOf { AppLayout(WidthClass.COMPACT, isTv = false) }

/** The window is short (a phone held sideways): below [heightDp] tall. */
@Composable
fun isShortWindow(heightDp: Int = SHORT_WINDOW_DP): Boolean {
    val height = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }
    return height < heightDp.dp
}

private const val SHORT_WINDOW_DP = 480
