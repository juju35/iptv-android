package me.jstephan.iptv.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.jstephan.iptv.R
import me.jstephan.iptv.model.Provider

/** The providers to switch between from the headers and the rail, and where to manage them (Settings). */
@Immutable
class ProviderMenu(
    val providers: List<Provider>,
    val selected: Provider?,
    val onSelect: (String) -> Unit,
    val onManage: () -> Unit,
)

val LocalProviderMenu = staticCompositionLocalOf<ProviderMenu?> { null }

/** A provider's initials, for its avatar: "My IPTV" -> "MI". */
fun providerInitials(name: String): String =
    name.split(' ').filter { it.isNotBlank() }.take(2).joinToString("") { it.first().uppercase() }.ifEmpty { "?" }

/** The app's icon (background and foreground of the adaptive icon) as a rounded tile: Home's search bar, the rail, TV's bar. */
@Composable
fun AppLogo(size: Dp, modifier: Modifier = Modifier) {
    Box(modifier.size(size).clip(RoundedCornerShape(size * 0.24f)), contentAlignment = Alignment.Center) {
        // The adaptive icon's layers are 108 dp with the drawing in the middle 72: scaled so those 72 fill the tile.
        val layer = size * 1.5f
        Image(painterResource(R.drawable.ic_launcher_background), contentDescription = null, modifier = Modifier.requiredSize(layer))
        Image(painterResource(R.drawable.ic_launcher_foreground), contentDescription = null, modifier = Modifier.requiredSize(layer))
    }
}

/** A section's icon on the violet tile of the app's icon, beside its title. */
@Composable
fun SectionIcon(@DrawableRes icon: Int, size: Dp = 36.dp) {
    Box(
        Modifier
            .size(size)
            .clip(RoundedCornerShape(size * 0.25f))
            .background(Brush.linearGradient(listOf(Color(0xFF7A4FE8), Color(0xFF3A1F96)))),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = Color.White, modifier = Modifier.size(size * 0.58f))
    }
}

/** The selected provider's initials in a violet circle; tapped, the list of providers to switch to and Manage providers. */
@Composable
fun ProviderAvatar(modifier: Modifier = Modifier, size: Dp = 32.dp) {
    val menu = LocalProviderMenu.current ?: return
    val name = menu.selected?.name.orEmpty()
    val label = stringResource(R.string.change_provider)
    ProviderMenuAnchor(menu) { open ->
        Box(
            modifier
                .size(48.dp)
                .clip(CircleShape)
                .clickable(role = Role.Button, onClick = open)
                .semantics { contentDescription = label },
            contentAlignment = Alignment.Center,
        ) { Initials(name, size) }
    }
}

@Composable
fun Initials(name: String, size: Dp) {
    Box(Modifier.size(size).background(Palette.Accent, CircleShape), contentAlignment = Alignment.Center) {
        Text(
            providerInitials(name),
            color = Palette.Background,
            fontWeight = FontWeight.Bold,
            style = if (size >= 40.dp) MaterialTheme.typography.titleMedium else MaterialTheme.typography.labelLarge,
        )
    }
}

/** [anchor] opens a menu of the providers (the selected one checked), then Manage providers. */
@Composable
fun ProviderMenuAnchor(menu: ProviderMenu, anchor: @Composable (open: () -> Unit) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        anchor { expanded = true }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }, containerColor = Palette.SurfaceHigh) {
            menu.providers.forEach { provider ->
                DropdownMenuItem(
                    text = { Text(provider.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    leadingIcon = { Initials(provider.name, 28.dp) },
                    trailingIcon = {
                        if (provider.id == menu.selected?.id) {
                            Icon(painterResource(R.drawable.ic_check), contentDescription = null, tint = Palette.AccentSoft)
                        }
                    },
                    onClick = {
                        expanded = false
                        menu.onSelect(provider.id)
                    },
                )
            }
            if (menu.providers.isNotEmpty()) HorizontalDivider(color = Palette.Surface)
            DropdownMenuItem(
                text = { Text(stringResource(R.string.manage_providers)) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_settings), contentDescription = null) },
                onClick = {
                    expanded = false
                    menu.onManage()
                },
            )
        }
    }
}

/**
 * A section's header (Films, Series, Live TV, Settings), Material 3's large top app bar: its icon and title, [badge] after it,
 * then on the right the [LocalTopActions] (Cast, "Updating lists…"), the search when [onSearch] is set and, on phones (the
 * rail carries it elsewhere), the provider's avatar.
 */
@Composable
fun SectionHeader(
    @DrawableRes icon: Int,
    title: String,
    modifier: Modifier = Modifier,
    searching: Boolean = false,
    onSearch: (() -> Unit)? = null,
    badge: (@Composable () -> Unit)? = null,
) {
    val layout = LocalAppLayout.current
    Row(modifier.fillMaxWidth().height(if (layout.isTv) 72.dp else 64.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            SectionIcon(icon, if (layout.isTv) 48.dp else 36.dp)
            Text(
                title,
                style = if (layout.isTv) MaterialTheme.typography.headlineLarge else MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            badge?.invoke()
        }
        LocalTopActions.current?.invoke()
        onSearch?.let { toggle ->
            IconButton(onClick = toggle) {
                Icon(
                    painterResource(if (searching) R.drawable.ic_close else R.drawable.ic_search),
                    contentDescription = stringResource(if (searching) R.string.close_search else R.string.search),
                )
            }
        }
        if (!layout.usesRail) ProviderAvatar()
    }
}

/** Live TV's clock: a red dot and the time, beside the title. */
@Composable
fun LiveClock(clock: Long) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(8.dp).background(Palette.Live, CircleShape))
        Text(time(clock), color = Palette.Live, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
    }
}

/** A TV bar's entry: a white pill while it has the focus, the chosen one in bold with a line under it. */
@Composable
fun TvBarItem(selected: Boolean, onClick: () -> Unit, label: String, content: @Composable (Color) -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val color = when {
        focused -> Palette.Background
        selected -> Palette.Text
        else -> Palette.TextDim
    }
    Box(
        Modifier
            .height(56.dp)
            .clip(RoundedCornerShape(28.dp))
            .background(if (focused) Color.White else Color.Transparent)
            .clickable(interactionSource = interaction, indication = null, role = Role.Tab, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        content(color)
        if (selected && !focused) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 4.dp)
                    .width(24.dp)
                    .height(3.dp)
                    .background(Palette.Text, RoundedCornerShape(2.dp)),
            )
        }
    }
}
