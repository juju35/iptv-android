package me.jstephan.iptv.data

import androidx.compose.runtime.mutableStateMapOf
import me.jstephan.iptv.model.Provider
import java.text.ParseException
import java.text.SimpleDateFormat
import java.util.Locale

/** A subscription's end ([expiresAtMillis] null and not [isUnlimited]: the provider doesn't say) and its connections. */
data class AccountInfo(
    val expiresAtMillis: Long? = null,
    val isUnlimited: Boolean = false,
    val maxConnections: Int? = null,
    val activeConnections: Int? = null,
) {
    companion object {
        // Years 2000…2100 only, so a phone number isn't taken for a timestamp.
        private val timestamps = 946_684_800L..4_102_444_800L
        private val formats = listOf(
            "yyyy-MM-dd HH:mm:ss",
            "yyyy-MM-dd'T'HH:mm:ss",
            "yyyy-MM-dd",
            "MMMM d, yyyy, h:mm a",
            "MMMM d, yyyy",
            "dd.MM.yyyy",
            "dd/MM/yyyy",
        )

        /** The formats portals use ("2026-12-31 23:59:59", "December 31, 2026, 11:59 pm", a Unix timestamp…), in milliseconds. */
        fun date(value: String?): Long? {
            val text = value?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            text.toDoubleOrNull()?.let { seconds -> return seconds.toLong().takeIf { it in timestamps }?.times(MILLIS) }
            for (format in formats) {
                val parser = SimpleDateFormat(format, Locale.US).apply { isLenient = false }
                try {
                    return parser.parse(text)?.time
                } catch (error: ParseException) {
                    continue
                }
            }
            return null
        }

        private const val MILLIS = 1000L
    }
}

/** Each provider's subscription, asked when Settings opens; kept for the session. */
object AccountStore {
    val infos = mutableStateMapOf<String, AccountInfo>()

    /** [clientFor]: a client already signed in for that provider (the selected one's), else a new one. */
    suspend fun refresh(providers: List<Provider>, clientFor: (Provider) -> IptvClient? = { null }) {
        for (provider in providers) {
            val client = clientFor(provider) ?: IptvClient.forProvider(provider)
            attempt { (client as? AccountSource)?.accountInfo() }.getOrNull()?.let { infos[provider.id] = it }
        }
    }
}
