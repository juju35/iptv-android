package me.jstephan.iptv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import me.jstephan.iptv.AppViewModel
import me.jstephan.iptv.CatalogState
import me.jstephan.iptv.R
import me.jstephan.iptv.data.AccountInfo
import me.jstephan.iptv.data.AccountStore
import me.jstephan.iptv.data.IptvClient
import me.jstephan.iptv.data.PlayerEngine
import me.jstephan.iptv.model.MediaKind
import me.jstephan.iptv.model.Provider
import me.jstephan.iptv.model.ProviderKind

/** The providers: pick the active one, edit, delete or add one. */
@Composable
fun SettingsScreen(model: AppViewModel) {
    val layout = LocalAppLayout.current
    val providers by model.providers.collectAsState()
    val selected by model.selected.collectAsState()
    val guidePreferences by model.settings.guide.collectAsState()
    var editing by remember { mutableStateOf<Provider?>(null) }
    var adding by remember { mutableStateOf(providers.isEmpty()) }
    val organize by model.settings.organize.collectAsState()
    val index = (model.catalog as? CatalogState.Ready)?.index
    // The lists of one kind being shown or hidden (live, films or series), as iptv for Apple does.
    var showingLists by rememberSaveable { mutableStateOf<MediaKind?>(null) }
    var showingLanguages by rememberSaveable { mutableStateOf(false) }
    val listsKind = showingLists
    if (listsKind != null && index != null) {
        BackHandler { showingLists = null }
        ListsScreen(listsKind, organize, index, onChange = model.settings::updateOrganize, onBack = { showingLists = null })
        return
    }
    if (showingLanguages && index != null) {
        BackHandler { showingLanguages = false }
        LanguagesScreen(organize, index, onChange = model.settings::updateOrganize, onBack = { showingLanguages = false })
        return
    }
    val form = editing
    if (form != null || adding) {
        ProviderForm(
            initial = form,
            // The playing client for the selected provider, unchanged: a second sign-in can end its session.
            clientFor = { provider -> model.client.takeIf { provider == selected } },
            onSave = {
                model.saveProvider(it)
                editing = null
                adding = false
            },
            onCancel = {
                editing = null
                adding = false
            },
            onDelete = form?.let { provider ->
                {
                    model.deleteProvider(provider.id)
                    editing = null
                }
            },
        )
        return
    }
    LaunchedEffect(providers) {
        AccountStore.refresh(providers.filter { it.kind != ProviderKind.DEMO }) { provider -> model.client.takeIf { provider == selected } }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(layout.gutter), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { SectionHeader(R.drawable.logo_settings, stringResource(R.string.tab_settings)) }
        item {
            Text(
                stringResource(R.string.providers),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        items(providers, key = { it.id }) { provider ->
            ProviderRow(
                provider,
                provider.id == selected?.id,
                AccountStore.infos[provider.id],
                onSelect = { model.selectProvider(provider.id) },
                onEdit = { editing = provider },
            )
        }
        item {
            OutlinedButton(onClick = { adding = true }, modifier = Modifier.padding(top = 8.dp)) {
                Icon(painterResource(R.drawable.ic_add), contentDescription = null, modifier = Modifier.size(18.dp))
                Text(stringResource(R.string.add_provider), modifier = Modifier.padding(start = 8.dp))
            }
        }
        item { SyncSettingsSection(model.sync, modifier = Modifier.padding(top = 24.dp)) }
        if (index != null) {
            item {
                FiltersSection(
                    organize,
                    index,
                    onChange = model.settings::updateOrganize,
                    onOpenLists = { showingLists = it },
                    onOpenLanguages = { showingLanguages = true },
                    modifier = Modifier.padding(top = 24.dp),
                )
            }
        }
        item {
            GuideSettingsSection(
                preferences = guidePreferences,
                guide = model.guide,
                onChange = model.settings::updateGuide,
                onRefresh = { model.refreshGuide() },
                modifier = Modifier.padding(top = 24.dp),
            )
        }
        item {
            val metadata by model.settings.metadata.collectAsState()
            MetadataSettingsSection(metadata, onChange = model.settings::updateMetadata, modifier = Modifier.padding(top = 24.dp))
        }
        item {
            Column(Modifier.padding(top = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.player_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PlayerEngine.entries.forEach { engine ->
                        FilterChip(
                            selected = model.settings.playerEngine == engine,
                            onClick = { model.settings.choosePlayerEngine(engine) },
                            label = { Text(stringResource(if (engine == PlayerEngine.VLC) R.string.engine_vlc else R.string.engine_auto)) },
                        )
                    }
                }
            }
        }
        item { AboutSettingsSection(Modifier.padding(top = 24.dp)) }
    }
}

@Composable
private fun ProviderRow(provider: Provider, isSelected: Boolean, account: AccountInfo?, onSelect: () -> Unit, onEdit: () -> Unit) {
    Row(
        Modifier
            .widthIn(max = 720.dp)
            .fillMaxWidth()
            .focusLift(RoundedCornerShape(16.dp), onSelect)
            .background(Palette.Surface)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(40.dp).background(Palette.Accent, RoundedCornerShape(20.dp)), contentAlignment = Alignment.Center) {
            Text(providerInitials(provider.name), fontWeight = FontWeight.Bold)
        }
        Column(Modifier.weight(1f)) {
            Text(provider.name, style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(if (provider.kind == ProviderKind.STALKER) R.string.kind_stalker else R.string.kind_xtream),
                style = MaterialTheme.typography.bodySmall,
                color = Palette.TextDim,
            )
            account?.let { AccountLine(it) }
        }
        if (isSelected) {
            Icon(
                painterResource(R.drawable.ic_check),
                contentDescription = stringResource(R.string.provider_selected),
                tint = Palette.AccentSoft,
            )
        }
        TextButton(onClick = onEdit) { Text(stringResource(R.string.edit)) }
    }
}

@Composable
private fun ProviderForm(
    initial: Provider?,
    clientFor: (Provider) -> IptvClient?,
    onSave: (Provider) -> Unit,
    onCancel: () -> Unit,
    onDelete: (() -> Unit)?,
) {
    val layout = LocalAppLayout.current
    var kind by remember { mutableStateOf(initial?.kind?.takeIf { it != ProviderKind.DEMO } ?: ProviderKind.XTREAM) }
    var name by remember { mutableStateOf(initial?.name.orEmpty()) }
    var url by remember { mutableStateOf(initial?.serverUrl.orEmpty()) }
    var username by remember { mutableStateOf(initial?.username.orEmpty()) }
    var password by remember { mutableStateOf(initial?.password.orEmpty()) }
    // Only the hex digits are typed: the colons are drawn (MacTransformation), so the cursor never lands between them.
    var macDigits by remember { mutableStateOf(MacAddress.digits(initial?.macAddress.orEmpty())) }
    val mac = MacAddress.format(macDigits)
    val macValid = MacAddress.isValid(mac)
    val canSave = name.isNotBlank() && url.isNotBlank() &&
        if (kind == ProviderKind.XTREAM) username.isNotBlank() && password.isNotBlank() else macValid
    val edited = {
        (initial ?: Provider(name = name, kind = kind, serverUrl = url)).copy(
            name = name.trim(),
            kind = kind,
            serverUrl = url,
            username = username,
            password = password,
            macAddress = mac,
        )
    }
    // A plain scrolling column, not a lazy list: the fields stay put while the keyboard opens, so their text menu (paste) holds.
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().padding(layout.gutter),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ActionsRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = kind == ProviderKind.XTREAM,
                onClick = { kind = ProviderKind.XTREAM },
                label = { Text(stringResource(R.string.kind_xtream)) },
            )
            FilterChip(
                selected = kind == ProviderKind.STALKER,
                onClick = { kind = ProviderKind.STALKER },
                label = { Text(stringResource(R.string.kind_stalker)) },
            )
        }
        Field(name, { name = it }, R.string.provider_name, capitalization = KeyboardCapitalization.Words)
        Field(url, { url = it.trim() }, R.string.server_url, KeyboardType.Uri, paste = true)
        if (kind == ProviderKind.XTREAM) {
            Field(username, { username = it.trim() }, R.string.username, paste = true)
            Field(password, { password = it }, R.string.password, KeyboardType.Password, secret = true, paste = true)
        } else {
            OutlinedTextField(
                value = macDigits,
                onValueChange = { macDigits = MacAddress.digits(it) },
                label = { Text(stringResource(R.string.mac_address)) },
                isError = mac.isNotEmpty() && !macValid,
                supportingText = { if (mac.isNotEmpty() && !macValid) Text(stringResource(R.string.mac_invalid)) },
                singleLine = true,
                visualTransformation = MacTransformation,
                trailingIcon = { PasteButton { macDigits = MacAddress.digits(it) } },
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Characters,
                    autoCorrectEnabled = false,
                    keyboardType = KeyboardType.Ascii,
                    imeAction = ImeAction.Done,
                ),
                modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth(),
            )
        }
        ConnectionTest(enabled = canSave, provider = edited, clientFor = clientFor)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(
                enabled = canSave,
                onClick = { onSave(edited()) },
            ) { Text(stringResource(R.string.save)) }
            TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) }
            onDelete?.let { TextButton(onClick = it) { Text(stringResource(R.string.delete), color = Palette.AccentSoft) } }
        }
    }
}

@Composable
private fun Field(
    value: String,
    onChange: (String) -> Unit,
    label: Int,
    type: KeyboardType = KeyboardType.Text,
    secret: Boolean = false,
    paste: Boolean = false,
    capitalization: KeyboardCapitalization = KeyboardCapitalization.None,
) {
    val trailing: (@Composable () -> Unit)? = if (paste) {
        { PasteButton(onChange) }
    } else {
        null
    }
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(stringResource(label)) },
        singleLine = true,
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
        trailingIcon = trailing,
        // No corrections or suggestions in addresses, names and passwords: the keyboard would change what is pasted or typed.
        keyboardOptions = KeyboardOptions(
            capitalization = capitalization,
            autoCorrectEnabled = type == KeyboardType.Text && capitalization != KeyboardCapitalization.None,
            keyboardType = type,
            imeAction = ImeAction.Next,
        ),
        modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth(),
    )
}

/** Pastes the clipboard's text in one tap: long-pressing a field for its menu is fiddly on a phone, and absent on some keyboards. */
@Composable
private fun PasteButton(onPaste: (String) -> Unit) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    IconButton(
        onClick = {
            scope.launch {
                val text = clipboard.getClipEntry()?.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()
                if (!text.isNullOrBlank()) onPaste(text.trim())
            }
        },
    ) { Icon(painterResource(R.drawable.ic_paste), contentDescription = stringResource(R.string.paste)) }
}

/** Draws the colons between the MAC address's typed digits, the cursor following the digits. */
object MacTransformation : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val digits = text.text
        val shown = MacAddress.format(digits)
        val mapping = object : OffsetMapping {
            override fun originalToTransformed(offset: Int) = MacAddress.shownOffset(offset).coerceAtMost(shown.length)

            override fun transformedToOriginal(offset: Int) = MacAddress.digitOffset(offset).coerceAtMost(digits.length)
        }
        return TransformedText(AnnotatedString(shown), mapping)
    }
}

/** MAC addresses as portals expect them: `00:1A:79:AB:CD:EF`, formatted while typed. */
object MacAddress {
    private val valid = Regex("^([0-9A-F]{2}:){5}[0-9A-F]{2}$")

    fun format(input: String): String = digits(input).chunked(2).joinToString(":")

    /** The address's hex digits alone, in capitals: what is typed or pasted, colons, dashes and spaces left out. */
    fun digits(input: String): String = input.uppercase().filter { it in '0'..'9' || it in 'A'..'F' }.take(12)

    /** Where the cursor after [digit] digits shows, past the colons before it. */
    fun shownOffset(digit: Int): Int = digit + (digit - 1).coerceAtLeast(0) / 2

    /** How many digits come before [shown] characters of the formatted address. */
    fun digitOffset(shown: Int): Int = shown - shown / 3

    fun isValid(mac: String) = valid.matches(mac)
}
