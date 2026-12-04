package me.jstephan.iptv.ui

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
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
