package me.jstephan.iptv.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import me.jstephan.iptv.R
import me.jstephan.iptv.data.AccountInfo
import me.jstephan.iptv.data.AccountSource
import me.jstephan.iptv.data.IptvClient
import me.jstephan.iptv.data.attempt
import me.jstephan.iptv.data.redacted
import me.jstephan.iptv.model.Provider
import java.text.DateFormat
import java.util.Date

private val Warning = Color(0xFFFFA94D)
private const val SOON_MILLIS = 14 * 24 * 3_600_000L

/** "Expires 31 Dec 2026 · Connections: 1/2": orange within 14 days and once expired. */
@Composable
fun AccountLine(info: AccountInfo, now: Long = System.currentTimeMillis()) {
    val expiresAt = info.expiresAtMillis
    val parts = listOfNotNull(
        when {
            info.isUnlimited -> stringResource(R.string.account_no_expiry)
            expiresAt == null -> null
            expiresAt < now -> stringResource(R.string.account_expired, day(expiresAt))
            else -> stringResource(R.string.account_expires, day(expiresAt))
        },
        info.maxConnections?.let { max ->
            info.activeConnections?.let { stringResource(R.string.account_connections_used, it, max) }
                ?: stringResource(R.string.account_connections, max)
        },
    )
    if (parts.isEmpty()) return
    val soon = expiresAt != null && expiresAt - now < SOON_MILLIS
    Text(parts.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = if (soon) Warning else Palette.TextDim)
}

private fun day(millis: Long): String = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(millis))

/** A connection test's outcome: signed in (with the subscription's end when known), or the provider's answer. */
private data class TestResult(val error: String? = null, val expiresAtMillis: Long? = null)

/** Signs in with what the form holds, without saving: OK with the subscription's end, or the provider's answer. */
@Composable
fun ConnectionTest(enabled: Boolean, provider: () -> Provider, clientFor: (Provider) -> IptvClient? = { null }) {
    val scope = rememberCoroutineScope()
    var testing by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<TestResult?>(null) }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton(
            enabled = enabled && !testing,
            onClick = {
                testing = true
                result = null
                scope.launch {
                    result = attempt {
                        val tested = provider()
                        val client = clientFor(tested) ?: IptvClient.forProvider(tested)
                        client.authenticate()
                        TestResult(expiresAtMillis = attempt { (client as? AccountSource)?.accountInfo() }.getOrNull()?.expiresAtMillis)
                    }.getOrElse { TestResult(error = (it.message ?: it.javaClass.simpleName).redacted(provider())) }
                    testing = false
                }
            },
        ) { Text(stringResource(if (testing) R.string.testing else R.string.test_connection)) }
        result?.let { outcome ->
            val message = outcome.error ?: listOfNotNull(
                stringResource(R.string.test_ok),
                outcome.expiresAtMillis?.let { stringResource(R.string.account_expires, day(it)) },
            ).joinToString(" · ")
            Text(message, style = MaterialTheme.typography.bodySmall, color = if (outcome.error == null) Palette.AccentSoft else Warning)
        }
    }
}
