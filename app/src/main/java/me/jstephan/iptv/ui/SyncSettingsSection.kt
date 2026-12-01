package me.jstephan.iptv.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import kotlinx.coroutines.launch
import me.jstephan.iptv.R
import me.jstephan.iptv.data.GoogleAuthorization
import me.jstephan.iptv.data.GoogleSync
import java.text.DateFormat
import java.util.Date

/** Sign in with Google to sync; then the account, the last sync, Sync now and Stop syncing. */
@Composable
fun SyncSettingsSection(sync: GoogleSync, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var signInError by remember { mutableStateOf<String?>(null) }
    val notRegistered = stringResource(R.string.sync_not_registered)
    val cancelled = stringResource(R.string.sync_cancelled)
    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        // An account picked but no access: said on screen rather than nothing, with Google's reason when it gives one.
        val data = result.data
        signInError = when {
            data != null -> when (val refusal = consentRefusal(context, data, result.resultCode, sync)) {
                null -> null
                ConsentRefusal.NotRegistered -> notRegistered
                ConsentRefusal.Cancelled -> cancelled
                is ConsentRefusal.Other -> refusal.message
            }
            result.resultCode != Activity.RESULT_OK -> cancelled
            else -> null
        }
    }
    val signIn: () -> Unit = {
        signInError = null
        scope.launch {
            try {
                val result = GoogleAuthorization.authorize(context)
                val pending = result.pendingIntent
                if (result.hasResolution() && pending != null) {
                    consent.launch(IntentSenderRequest.Builder(pending.intentSender).build())
                } else {
                    result.accessToken?.let(sync::enable)
                }
            } catch (failure: ApiException) {
                signInError = if (failure.statusCode == CommonStatusCodes.DEVELOPER_ERROR) notRegistered else failure.message
            }
        }
    }
    Column(modifier.widthIn(max = 720.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(stringResource(R.string.sync_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text(stringResource(R.string.sync_help), style = MaterialTheme.typography.bodySmall, color = Palette.TextDim)
        if (!sync.isEnabled) {
            Button(onClick = signIn) { Text(stringResource(R.string.sync_sign_in)) }
        } else {
            SyncStatus(sync)
            PassphraseField(sync)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                if (sync.needsSignIn) {
                    Button(onClick = signIn) { Text(stringResource(R.string.sync_sign_in_again)) }
                } else {
                    OutlinedButton(onClick = { scope.launch { sync.sync() } }, enabled = !sync.isSyncing) {
                        Text(stringResource(R.string.sync_now))
                    }
                }
                OutlinedButton(onClick = sync::disable) { Text(stringResource(R.string.sync_stop)) }
            }
        }
        (signInError ?: sync.error)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
    }
}

/** Why Google gave no access to Drive. */
private sealed interface ConsentRefusal {
    /** DEVELOPER_ERROR: no Android OAuth client for this package and this signing certificate's SHA-1. */
    data object NotRegistered : ConsentRefusal

    data object Cancelled : ConsentRefusal

    data class Other(val message: String) : ConsentRefusal
}

/** The consent screen's answer: access granted and sync turned on (null), or why not. */
private fun consentRefusal(context: Context, data: Intent, resultCode: Int, sync: GoogleSync): ConsentRefusal? = try {
    val token = Identity.getAuthorizationClient(context).getAuthorizationResultFromIntent(data).accessToken
    token?.let(sync::enable)
    ConsentRefusal.Cancelled.takeIf { token == null && resultCode != Activity.RESULT_OK }
} catch (failure: ApiException) {
    when {
        failure.statusCode == CommonStatusCodes.DEVELOPER_ERROR -> ConsentRefusal.NotRegistered
        failure.message != null -> ConsentRefusal.Other(failure.message.orEmpty())
        else -> ConsentRefusal.Cancelled
    }
}

/** Seals the account's file: the same passphrase on every device, never synced; empty to store it as it is. */
@Composable
private fun PassphraseField(sync: GoogleSync) {
    var value by remember { mutableStateOf("") }
    val help = when {
        sync.needsPassphrase -> R.string.sync_passphrase_needed
        sync.hasPassphrase -> R.string.sync_passphrase_set
        else -> R.string.sync_passphrase_help
    }
    Text(
        stringResource(help),
        style = MaterialTheme.typography.bodySmall,
        color = if (sync.needsPassphrase) MaterialTheme.colorScheme.error else Palette.TextDim,
    )
    OutlinedTextField(
        value = value,
        onValueChange = { value = it },
        label = { Text(stringResource(R.string.sync_passphrase)) },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        modifier = Modifier.fillMaxWidth(),
    )
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (value.isNotEmpty()) {
            OutlinedButton(onClick = {
                sync.setPassphrase(value)
                value = ""
            }) { Text(stringResource(R.string.save)) }
        }
        if (sync.hasPassphrase && value.isEmpty()) {
            OutlinedButton(onClick = { sync.setPassphrase("") }) { Text(stringResource(R.string.sync_passphrase_remove)) }
        }
    }
}

@Composable
private fun SyncStatus(sync: GoogleSync) {
    val lines = listOfNotNull(
        sync.email?.let { stringResource(R.string.sync_account, it) },
        when {
            sync.isSyncing -> stringResource(R.string.sync_syncing)
            sync.needsSignIn -> stringResource(R.string.sync_needs_sign_in)
            else -> sync.lastSyncMillis?.let {
                stringResource(R.string.sync_last, DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(it)))
            }
        },
    )
    lines.forEach { Text(it, style = MaterialTheme.typography.bodyMedium, color = Palette.TextDim) }
}
