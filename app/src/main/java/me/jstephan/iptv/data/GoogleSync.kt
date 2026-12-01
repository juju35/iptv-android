package me.jstephan.iptv.data

import android.app.Application
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import me.jstephan.iptv.model.ProviderKind
import java.io.File
import java.io.IOException

/** Access to the app's hidden Drive folder, and nothing else of the user's Drive. */
object GoogleAuthorization {
    private const val DRIVE_APPDATA = "https://www.googleapis.com/auth/drive.appdata"

    private val request: AuthorizationRequest = AuthorizationRequest.builder()
        .setRequestedScopes(listOf(Scope(DRIVE_APPDATA)))
        .build()

    /** Granted already (a token), or a consent screen to show ([AuthorizationResult.hasResolution]). */
    suspend fun authorize(context: Context): AuthorizationResult = Identity.getAuthorizationClient(context).authorize(request).await()
}

/**
 * Sync through the user's Google account: a [SyncSnapshot] in the app's Drive folder, merged three ways with the one this device
 * last agreed on. Runs at launch, when the app comes back, a few seconds after a setting changes, and a minute after progress
 * stops moving (at the end of playback).
 */
class GoogleSync(
    private val application: Application,
    private val scope: CoroutineScope,
    private val progressStore: ProgressStore,
    private val isPaused: () -> Boolean,
) {
    private val store = application.settings
    private val providers = ProviderStore(application)
    private val guide = GuideSettings(application)
    private val metadata = MetadataSettings(application)
    private val organize = OrganizeSettings(application)
    private val baseFile = File(application.filesDir, BASE_FILE)
    private val mutex = Mutex()

    var isEnabled by mutableStateOf(false)
        private set
    var email by mutableStateOf<String?>(null)
        private set
    var lastSyncMillis by mutableStateOf<Long?>(null)
        private set
    var isSyncing by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    /** The account's file is sealed with a passphrase this device lacks: Settings asks for it. */
    var needsPassphrase by mutableStateOf(false)
        private set

    /** A passphrase is set here: the file is sealed with it. */
    var hasPassphrase by mutableStateOf(false)
        private set

    private var passphrase: String? = null

    /** Access was withdrawn or expired: Settings offers to sign in again. */
    var needsSignIn by mutableStateOf(false)
        private set

    /** After the progress is read from the device: a merge before would lose what the device holds. */
    fun start() {
        scope.launch {
            val values = store.data.first()
            isEnabled = values[ENABLED] == true
            email = values[EMAIL]
            lastSyncMillis = values[LAST_SYNC]
            passphrase = withContext(Dispatchers.IO) { Secrets.open(values[PASSPHRASE]) }?.takeIf { it.isNotEmpty() }
            hasPassphrase = passphrase != null
            if (isEnabled) sync()
            watch()
        }
    }

    private fun watch() {
        scope.launch {
            // Every write to the settings file re-reads them all (the last sync's time too): only real changes count.
            combine(providers.providers, guide.preferences, metadata.preferences, organize.values) { a, b, c, d -> listOf(a, b, c, d) }
                .distinctUntilChanged()
                .drop(1)
                .collect { requestSync(SETTINGS_DELAY_MILLIS, onlyIfChanged = true) }
        }
        scope.launch {
            snapshotFlow { progressStore.entries }.drop(1).collect { requestSync(PROGRESS_DELAY_MILLIS, onlyIfChanged = true) }
        }
    }

    private var pending: Job? = null

    /**
     * A sync after [delayMillis], replacing one already waiting: changes in a row make one sync. [onlyIfChanged]: skipped when
     * nothing changed here since the last one (a sync's own changes).
     */
    fun requestSync(delayMillis: Long = 0, onlyIfChanged: Boolean = false) {
        if (!isEnabled || isPaused()) return
        pending?.cancel()
        pending = scope.launch {
            delay(delayMillis)
            if (!onlyIfChanged || local() != loadBase()) sync()
        }
    }

    /** Signed in from Settings: the first sync merges this device's providers and settings with those already in the account. */
    fun enable(accessToken: String) {
        isEnabled = true
        needsSignIn = false
        scope.launch {
            store.edit { it[ENABLED] = true }
            sync(accessToken)
        }
    }

    /**
     * The passphrase that seals the account's file, the same on every device (empty: none, the file is stored as it is). Kept
     * here sealed by the Keystore, never synced; the next sync seals (or opens) the file with it.
     */
    fun setPassphrase(value: String) {
        passphrase = value.takeIf { it.isNotEmpty() }
        hasPassphrase = passphrase != null
        needsPassphrase = false
        scope.launch {
            store.edit { if (value.isEmpty()) it.remove(PASSPHRASE) else it[PASSPHRASE] = Secrets.seal(value) }
            sync()
        }
    }

    /** Stops syncing; what's on the device and in the account stays. */
    fun disable() {
        pending?.cancel()
        isEnabled = false
        email = null
        lastSyncMillis = null
        error = null
        needsSignIn = false
        scope.launch {
            store.edit {
                it.remove(ENABLED)
                it.remove(EMAIL)
                it.remove(LAST_SYNC)
            }
            withContext(Dispatchers.IO) { baseFile.delete() }
        }
    }

    suspend fun sync(accessToken: String? = null) = mutex.withLock {
        if (!isEnabled) return@withLock
        isSyncing = true
        try {
            val token = accessToken ?: silentToken()
            if (token == null) {
                needsSignIn = true
                return@withLock
            }
            // Providers this device can't open would read as none, and the merge would delete them in the account too.
            if (!providers.isReadable()) {
                error = PROVIDERS_UNREADABLE
                return@withLock
            }
            exchange(DriveAppData(token))
            needsSignIn = false
            error = null
        } catch (expired: DriveAppData.AuthorizationExpired) {
            needsSignIn = true
        } catch (failure: IOException) {
            error = failure.message
        } catch (failure: ApiException) {
            error = failure.message
        } catch (failure: IllegalArgumentException) {
            // An answer that isn't Google's JSON (a Wi-Fi sign-in page, a proxy's): a failed sync, not a crash.
            error = failure.message
        } finally {
            isSyncing = false
        }
    }

    private suspend fun exchange(drive: DriveAppData) {
        if (email == null) {
            email = drive.email()
            email?.let { address -> store.edit { it[EMAIL] = address } }
        }
        val id = drive.fileId()
        val text = id?.let { drive.download(it) }
        val read = text?.let { SyncSnapshot.read(it, passphrase) } ?: Read.Open(SyncSnapshot())
        // Sealed with a passphrase this device doesn't have (or a wrong one): nothing is read nor written over it.
        if (read == Read.Locked) {
            needsPassphrase = true
            return
        }
        needsPassphrase = false
        val remoteSealed = text?.let { SyncSnapshot.read(it, null) } == Read.Locked
        val local = local()
        // A file that can't be read (cut short, damaged) is replaced by this device's state, nothing merged from it: taken as
        // empty, the merge would have deleted everything here.
        val remote = (read as? Read.Open)?.snapshot
        if (remote != null) {
            val merged = SyncMerge.merge(loadBase() ?: SyncSnapshot(), local, remote)
            if (merged != local) apply(merged)
        }
        // As saved here (progress pruned), so the next merge starts from the same state on both sides.
        val result = local()
        // No file yet, an unreadable one, another content, or the passphrase set or removed: the file is written again.
        val differs = remote == null || result != remote
        if (id == null || differs || remoteSealed != !passphrase.isNullOrEmpty()) {
            drive.upload(id, SyncSnapshot.stored(result, passphrase))
        }
        saveBase(result)
        val now = System.currentTimeMillis()
        lastSyncMillis = now
        store.edit { it[LAST_SYNC] = now }
    }

    private suspend fun silentToken(): String? = try {
        GoogleAuthorization.authorize(application).takeUnless { it.hasResolution() }?.accessToken
    } catch (failure: ApiException) {
        error = failure.message
        null
    }

    private suspend fun local() = SyncSnapshot.of(
        providers = providers.providers.first().filter { it.kind != ProviderKind.DEMO },
        guide = guide.preferences.first(),
        metadata = metadata.preferences.first(),
        organize = organize.values.first(),
        progress = progressStore.entries,
    )

    private suspend fun apply(merged: SyncSnapshot) {
        if (merged.providers != providers.providers.first()) providers.replaceAll(merged.providers)
        val currentGuide = guide.preferences.first()
        merged.guide(currentGuide).takeIf { it != currentGuide }?.let { guide.update(it) }
        val currentMetadata = metadata.preferences.first()
        merged.metadata(currentMetadata).takeIf { it != currentMetadata }?.let { next ->
            Tmdb.apiKey = next.tmdbKey.ifBlank { null }
            if (next.tmdbKey != currentMetadata.tmdbKey) TitleExtrasLoader.reset()
            metadata.update(next)
        }
        val organized = merged.organize()
        if (organized != organize.values.first()) organize.update { organized }
        if (merged.progress != progressStore.entries.mapValues { ProgressStore.saved(it.value) }) progressStore.replace(merged.progress)
    }

    private suspend fun loadBase(): SyncSnapshot? = withContext(Dispatchers.IO) {
        try {
            if (baseFile.exists()) SyncSnapshot.decode(baseFile.readText()) else null
        } catch (failure: IOException) {
            null
        }
    }

    private suspend fun saveBase(snapshot: SyncSnapshot) = withContext(Dispatchers.IO) {
        try {
            val temporary = File(baseFile.parentFile, "${baseFile.name}.tmp")
            temporary.writeText(snapshot.encode())
            temporary.renameTo(baseFile)
        } catch (failure: IOException) {
            // Without it the next sync merges as a first one: nothing is lost, deletions may come back.
        }
    }

    companion object {
        /** The snapshot both sides last agreed on, in the app's files. */
        const val BASE_FILE = "sync-base.json"
        private const val PROVIDERS_UNREADABLE = "The providers saved on this device can't be opened: not synced, so the account's stay."
        private val ENABLED = booleanPreferencesKey("sync_enabled")
        private val EMAIL = stringPreferencesKey("sync_email")
        private val PASSPHRASE = stringPreferencesKey("sync_passphrase")
        private val LAST_SYNC = longPreferencesKey("sync_last")
        private const val SETTINGS_DELAY_MILLIS = 3_000L
        private const val PROGRESS_DELAY_MILLIS = 60_000L
    }
}
