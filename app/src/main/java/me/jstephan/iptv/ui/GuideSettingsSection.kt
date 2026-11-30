package me.jstephan.iptv.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import me.jstephan.iptv.R
import me.jstephan.iptv.data.FallbackSource
import me.jstephan.iptv.data.GuidePreferences
import me.jstephan.iptv.data.GuideStore
import java.text.DateFormat
import java.util.Date

/** How long the whole guide is kept, the fallback guide's source, and the guide's state with a refresh button. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GuideSettingsSection(
    preferences: GuidePreferences,
    guide: GuideStore?,
    onChange: (GuidePreferences) -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.widthIn(max = 720.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(stringResource(R.string.guide_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text(stringResource(R.string.guide_lifetime), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GuidePreferences.lifetimes.forEach { hours ->
                FilterChip(
                    selected = preferences.lifetimeHours == hours,
                    onClick = { onChange(preferences.copy(lifetimeHours = hours)) },
                    label = { Text(lifetimeLabel(hours)) },
                )
            }
        }
        Text(stringResource(R.string.fallback_title), style = MaterialTheme.typography.titleSmall)
        Text(stringResource(R.string.fallback_help), style = MaterialTheme.typography.bodySmall, color = Palette.TextDim)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FallbackSource.entries.forEach { source ->
                FilterChip(
                    selected = preferences.fallback == source,
                    onClick = { onChange(preferences.copy(fallback = source)) },
                    label = { Text(sourceLabel(source)) },
                )
            }
        }
        if (preferences.fallback == FallbackSource.CUSTOM) CustomUrlField(preferences, onChange)
        GuideStatus(guide)
        OutlinedButton(onClick = onRefresh, enabled = guide?.isLoading != true) { Text(stringResource(R.string.guide_refresh)) }
    }
}

@Composable
private fun CustomUrlField(preferences: GuidePreferences, onChange: (GuidePreferences) -> Unit) {
    var url by remember(preferences.customUrl) { mutableStateOf(preferences.customUrl) }
    OutlinedTextField(
        value = url,
        onValueChange = { url = it.trim() },
        label = { Text(stringResource(R.string.fallback_custom)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        modifier = Modifier.fillMaxWidth(),
    )
    if (url != preferences.customUrl) {
        OutlinedButton(onClick = { onChange(preferences.copy(customUrl = url)) }) { Text(stringResource(R.string.save)) }
    }
}

@Composable
private fun GuideStatus(guide: GuideStore?) {
    guide ?: return
    val text = when {
        guide.isLoading || guide.isLoadingFallback -> stringResource(R.string.guide_loading)
        guide.lastError != null -> guide.lastError
        else -> guide.updatedAtMillis?.let {
            stringResource(R.string.guide_updated, DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(it)))
        }
    }
    text?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Palette.TextDim, modifier = Modifier.padding(top = 4.dp)) }
}

@Composable
private fun lifetimeLabel(hours: Int): String = when (hours) {
    0 -> stringResource(R.string.guide_off)
    HOURS_PER_DAY -> stringResource(R.string.guide_one_day)
    3 * HOURS_PER_DAY -> stringResource(R.string.guide_three_days)
    else -> stringResource(R.string.guide_hours, hours)
}

@Composable
private fun sourceLabel(source: FallbackSource): String = stringResource(
    when (source) {
        FallbackSource.OFF -> R.string.guide_off
        FallbackSource.COMPLETE -> R.string.fallback_complete
        FallbackSource.FRANCE -> R.string.fallback_france
        FallbackSource.TNT -> R.string.fallback_tnt
        FallbackSource.CUSTOM -> R.string.fallback_custom
    },
)

private const val HOURS_PER_DAY = 24
