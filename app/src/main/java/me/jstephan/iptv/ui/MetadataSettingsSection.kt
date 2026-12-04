package me.jstephan.iptv.ui

import android.text.format.Formatter
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import me.jstephan.iptv.R
import me.jstephan.iptv.data.EncryptedDns
import me.jstephan.iptv.data.MetadataCache
import me.jstephan.iptv.data.MetadataPreferences
import me.jstephan.iptv.data.Tmdb

private enum class KeyCheck { NONE, CHECKING, VALID, INVALID }

/** The TMDB key (checked), the metadata cache's cap, size and Clear, and the encrypted resolver. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MetadataSettingsSection(preferences: MetadataPreferences, onChange: (MetadataPreferences) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.widthIn(max = 720.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(stringResource(R.string.metadata_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text(stringResource(R.string.metadata_help), style = MaterialTheme.typography.bodySmall, color = Palette.TextDim)
        TmdbKeyField(preferences, onChange)
        // TMDB asks for its logo and this notice wherever its data is used.
        Image(painterResource(R.drawable.tmdb_logo), contentDescription = "TMDB", modifier = Modifier.height(12.dp))
        Text(stringResource(R.string.tmdb_notice), style = MaterialTheme.typography.bodySmall, color = Palette.TextDim)
        Image(painterResource(R.drawable.tvmaze_logo), contentDescription = "TVmaze", modifier = Modifier.height(16.dp))
        Text(stringResource(R.string.tvmaze_credit), style = MaterialTheme.typography.bodySmall, color = Palette.TextDim)
        Image(painterResource(R.drawable.vlc_cone), contentDescription = "VLC", modifier = Modifier.height(20.dp))
        Text(stringResource(R.string.vlc_credit), style = MaterialTheme.typography.bodySmall, color = Palette.TextDim)
        Text(stringResource(R.string.metadata_cache), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetadataCache.limitChoicesMb.forEach { limit ->
                FilterChip(
                    selected = preferences.cacheLimitMb == limit,
                    onClick = { onChange(preferences.copy(cacheLimitMb = limit)) },
                    label = { Text(stringResource(R.string.megabytes, limit)) },
                )
            }
        }
        CacheSize()
        Text(stringResource(R.string.dns_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text(stringResource(R.string.dns_help), style = MaterialTheme.typography.bodySmall, color = Palette.TextDim)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            EncryptedDns.entries.forEach { choice ->
                FilterChip(
                    selected = preferences.dns == choice,
                    onClick = { onChange(preferences.copy(dns = choice)) },
                    label = { Text(dnsLabel(choice)) },
                )
            }
        }
        if (preferences.dns == EncryptedDns.CUSTOM) CustomDnsField(preferences, onChange)
    }
}

@Composable
private fun TmdbKeyField(preferences: MetadataPreferences, onChange: (MetadataPreferences) -> Unit) {
    var key by remember(preferences.tmdbKey) { mutableStateOf(preferences.tmdbKey) }
    var check by remember(preferences.tmdbKey) { mutableStateOf(KeyCheck.NONE) }
    val scope = rememberCoroutineScope()
    OutlinedTextField(
        value = key,
        onValueChange = {
            key = it.trim()
            check = KeyCheck.NONE
        },
        label = { Text(stringResource(R.string.tmdb_key)) },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        modifier = Modifier.fillMaxWidth(),
    )
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        if (key != preferences.tmdbKey) {
            OutlinedButton(onClick = { onChange(preferences.copy(tmdbKey = key)) }) { Text(stringResource(R.string.save)) }
        }
        if (key.isNotEmpty()) {
            OutlinedButton(
                onClick = {
                    check = KeyCheck.CHECKING
                    scope.launch { check = if (Tmdb.check(key)) KeyCheck.VALID else KeyCheck.INVALID }
                },
                enabled = check != KeyCheck.CHECKING,
            ) { Text(stringResource(R.string.tmdb_check)) }
        }
        when (check) {
            KeyCheck.NONE -> Unit
            KeyCheck.CHECKING -> Text(stringResource(R.string.tmdb_checking), color = Palette.TextDim)
            KeyCheck.VALID -> Text(stringResource(R.string.tmdb_valid), color = Palette.AccentSoft)
            KeyCheck.INVALID -> Text(stringResource(R.string.tmdb_invalid), color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun CacheSize() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var size by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(Unit) { size = MetadataCache.sizeBytes() }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        size?.let {
            Text(
                stringResource(R.string.metadata_cache_size, Formatter.formatShortFileSize(context, it)),
                style = MaterialTheme.typography.bodySmall,
                color = Palette.TextDim,
            )
        }
        OutlinedButton(
            onClick = {
                scope.launch {
                    MetadataCache.clear()
                    size = MetadataCache.sizeBytes()
                }
            },
            enabled = (size ?: 0L) > 0L,
        ) { Text(stringResource(R.string.metadata_clear)) }
    }
}

@Composable
private fun CustomDnsField(preferences: MetadataPreferences, onChange: (MetadataPreferences) -> Unit) {
    var url by remember(preferences.customDnsUrl) { mutableStateOf(preferences.customDnsUrl) }
    OutlinedTextField(
        value = url,
        onValueChange = { url = it.trim() },
        label = { Text(stringResource(R.string.dns_custom_url)) },
        placeholder = { Text("https://dns.example/dns-query") },
        singleLine = true,
        isError = url.isNotEmpty() && !url.startsWith("https://"),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        modifier = Modifier.fillMaxWidth(),
    )
    if (url != preferences.customDnsUrl && url.startsWith("https://")) {
        OutlinedButton(onClick = { onChange(preferences.copy(customDnsUrl = url)) }) { Text(stringResource(R.string.save)) }
    }
}

@Composable
private fun dnsLabel(choice: EncryptedDns): String = when (choice) {
    EncryptedDns.SYSTEM -> stringResource(R.string.dns_system)
    EncryptedDns.CLOUDFLARE -> "Cloudflare"
    EncryptedDns.QUAD9 -> "Quad9"
    EncryptedDns.GOOGLE -> "Google"
    EncryptedDns.CUSTOM -> stringResource(R.string.dns_custom)
}
