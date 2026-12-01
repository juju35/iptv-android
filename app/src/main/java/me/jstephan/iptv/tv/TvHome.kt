package me.jstephan.iptv.tv

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.BaseColumns
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import androidx.core.net.toUri
import androidx.tvprovider.media.tv.PreviewChannel
import androidx.tvprovider.media.tv.PreviewChannelHelper
import androidx.tvprovider.media.tv.PreviewProgram
import androidx.tvprovider.media.tv.TvContractCompat
import androidx.tvprovider.media.tv.WatchNextProgram
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.jstephan.iptv.R
import me.jstephan.iptv.data.PlaybackProgress
import me.jstephan.iptv.model.MediaItem
import me.jstephan.iptv.model.MediaKind
import java.io.IOException
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Android TV's home screen: Continue watching in the system's Watch Next row, and My list as the app's own channel. Each card
 * opens the app on its page (or plays a channel) through an `iptv://item/<id>` link.
 */
// TV Provider 1.0.0 marks some public constants and builder methods (program types, setType) as restricted through its shared
// base classes; they are the documented API for home screen channels.
@SuppressLint("RestrictedApi")
object TvHome {
    private const val SCHEME = "iptv"
    private const val HOST = "item"
    private const val PLAY = "play"
    private const val MY_LIST_CHANNEL = "my-list"
    private const val PREFERENCES = "tv_home"
    private const val CHANNEL_ID = "my_list_channel_id"
    private const val MAX_PROGRAMS = 40
    private const val LOGO_SIZE = 160
    private const val LINK_KEY = "link_key"
    private const val KEY_BYTES = 16

    fun isSupported(context: Context) = context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)

    /**
     * The link a card opens: the item's page, or its playback when [play]. A playing link carries this install's key, so only
     * the cards the app published start playback; any other app's link opens the page at most.
     */
    fun link(context: Context, itemId: String, play: Boolean = false): Uri = Uri.Builder()
        .scheme(SCHEME)
        .authority(HOST)
        .appendPath(itemId)
        .apply { if (play) appendQueryParameter(PLAY, key(context)) }
        .build()

    /** The item id and whether to play, from a card's link; null for any other address. */
    fun parse(context: Context, uri: Uri?): Pair<String, Boolean>? {
        if (uri?.scheme != SCHEME || uri.host != HOST) return null
        val id = uri.pathSegments.firstOrNull() ?: return null
        val play = uri.getQueryParameter(PLAY)?.let { MessageDigest.isEqual(it.toByteArray(), key(context).toByteArray()) } == true
        return id to play
    }

    /** A random key made once per install, kept in the app's private preferences. */
    private fun key(context: Context): String {
        val preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
        preferences.getString(LINK_KEY, null)?.let { return it }
        val bytes = ByteArray(KEY_BYTES).also(SecureRandom()::nextBytes)
        val key = bytes.joinToString("") { "%02x".format(it) }
        preferences.edit().putString(LINK_KEY, key).apply()
        return key
    }

    /** Watch Next: the films and episodes in progress, most recent first; those the user took off the row stay off. */
    suspend fun publishWatchNext(context: Context, entries: List<PlaybackProgress>) = withContext(Dispatchers.IO) {
        if (!isSupported(context)) return@withContext
        val helper = PreviewChannelHelper(context)
        val existing = watchNext(context)
        val wanted = entries.filter { it.item != null }.take(MAX_PROGRAMS)
        val wantedKeys = wanted.mapTo(HashSet()) { it.key }
        for ((key, program) in existing) {
            if (key !in wantedKeys) context.contentResolver.delete(TvContractCompat.buildWatchNextProgramUri(program.id), null, null)
        }
        for (entry in wanted) {
            val known = existing[entry.key]
            // Removed by the user from the row: not added back.
            if (known != null && !known.isBrowsable) continue
            val program = watchNextProgram(context, entry)
            try {
                if (known == null) helper.publishWatchNextProgram(program) else helper.updateWatchNextProgram(program, known.id)
            } catch (failure: IllegalArgumentException) {
                // A launcher without Watch Next.
            }
        }
    }

    /** The "My list" channel: added to the home screen the first time, its cards kept in step with My list. */
    suspend fun publishMyList(context: Context, items: List<MediaItem>) = withContext(Dispatchers.IO) {
        if (!isSupported(context)) return@withContext
        val helper = PreviewChannelHelper(context)
        val channelId = channel(context, helper) ?: return@withContext
        val existing = previewPrograms(context, channelId)
        val wanted = items.take(MAX_PROGRAMS)
        val wantedIds = wanted.mapTo(HashSet()) { it.id }
        for ((id, program) in existing) {
            if (id !in wantedIds) helper.deletePreviewProgram(program.id)
        }
        wanted.forEachIndexed { index, item ->
            val program = previewProgram(context, channelId, item, weight = wanted.size - index)
            val known = existing[item.id]
            if (known == null) helper.publishPreviewProgram(program) else helper.updatePreviewProgram(known.id, program)
        }
    }

    private fun watchNextProgram(context: Context, entry: PlaybackProgress): WatchNextProgram {
        val item = checkNotNull(entry.item)
        val isEpisode = entry.episodeId != null
        return WatchNextProgram.Builder()
            .setWatchNextType(TvContractCompat.WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE)
            .setType(if (isEpisode) TvContractCompat.PreviewPrograms.TYPE_TV_EPISODE else TvContractCompat.PreviewPrograms.TYPE_MOVIE)
            .setLastEngagementTimeUtcMillis(entry.updatedAtMillis)
            .setLastPlaybackPositionMillis(entry.positionMillis.toInt())
            .setDurationMillis(entry.durationMillis.toInt())
            .setTitle(item.name)
            .apply {
                entry.season?.let { setSeasonNumber(it) }
                entry.episode?.let { setEpisodeNumber(it) }
                item.posterUrl?.let { setPosterArtUri(it.toUri()) }
            }
            .setPosterArtAspectRatio(TvContractCompat.PreviewPrograms.ASPECT_RATIO_2_3)
            // A film resumes at once; a series opens on its page, where Play resumes its episode.
            .setIntentUri(link(context, item.id, play = !isEpisode))
            .setInternalProviderId(entry.key)
            .build()
    }

    private fun previewProgram(context: Context, channelId: Long, item: MediaItem, weight: Int): PreviewProgram {
        val isLive = item.kind == MediaKind.LIVE
        val type = when (item.kind) {
            MediaKind.LIVE -> TvContractCompat.PreviewPrograms.TYPE_CHANNEL
            MediaKind.MOVIE -> TvContractCompat.PreviewPrograms.TYPE_MOVIE
            MediaKind.SERIES -> TvContractCompat.PreviewPrograms.TYPE_TV_SERIES
        }
        return PreviewProgram.Builder()
            .setChannelId(channelId)
            .setType(type)
            .setTitle(item.name)
            .apply { item.posterUrl?.let { setPosterArtUri(it.toUri()) } }
            .setPosterArtAspectRatio(
                if (isLive) TvContractCompat.PreviewPrograms.ASPECT_RATIO_16_9 else TvContractCompat.PreviewPrograms.ASPECT_RATIO_2_3,
            )
            .setIntentUri(link(context, item.id, play = isLive))
            .setInternalProviderId(item.id)
            .setWeight(weight)
            .build()
    }

    /** The channel's id, published as the app's default channel the first time (or again when the user deleted it). */
    private fun channel(context: Context, helper: PreviewChannelHelper): Long? {
        val preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
        val saved = preferences.getLong(CHANNEL_ID, -1L)
        if (saved >= 0 && runCatching { helper.getPreviewChannel(saved) }.getOrNull() != null) return saved
        val logo = ContextCompat.getDrawable(context, R.mipmap.ic_launcher)?.toBitmap(LOGO_SIZE, LOGO_SIZE) ?: return null
        val channel = PreviewChannel.Builder()
            .setDisplayName(context.getString(R.string.my_list))
            .setAppLinkIntentUri("$SCHEME://home".toUri())
            .setInternalProviderId(MY_LIST_CHANNEL)
            .setLogo(logo)
            .build()
        return try {
            helper.publishDefaultChannel(channel).also { preferences.edit().putLong(CHANNEL_ID, it).apply() }
        } catch (failure: IOException) {
            null
        }
    }

    /** A row of ours in the TV provider: read by column, the library's getters being internal. */
    private class Row(val id: Long, val isBrowsable: Boolean)

    private fun watchNext(context: Context): Map<String, Row> = rows(context, TvContractCompat.WatchNextPrograms.CONTENT_URI)

    private fun previewPrograms(context: Context, channelId: Long): Map<String, Row> =
        rows(context, TvContractCompat.buildPreviewProgramsUriForChannel(channelId))

    private fun rows(context: Context, uri: Uri): Map<String, Row> {
        val projection = arrayOf(
            BaseColumns._ID,
            TvContractCompat.PreviewPrograms.COLUMN_INTERNAL_PROVIDER_ID,
            TvContractCompat.PreviewPrograms.COLUMN_BROWSABLE,
        )
        return context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
            buildMap {
                while (cursor.moveToNext()) {
                    val key = cursor.getString(1) ?: continue
                    put(key, Row(id = cursor.getLong(0), isBrowsable = cursor.isNull(2) || cursor.getInt(2) != 0))
                }
            }
        }.orEmpty()
    }
}
