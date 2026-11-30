package me.jstephan.iptv.data

import me.jstephan.iptv.model.EpgEntry

/** Programmes by channel: `MediaItem.id` for the provider's guides, the guide's channel id while reading one. */
typealias Guide = Map<String, List<EpgEntry>>

/** How the guides of a channel are put together, as in the iOS app. */
object GuideMerge {
    private const val MIN_FILL_MILLIS = 5 * 60_000L

    /**
     * The provider's short guide wins: the whole guide (XMLTV) often lists a channel several times from sources whose times
     * differ. Its programmes fill the hours the short guide doesn't cover; within each source, two programmes overlapping for
     * more than half of the shorter one are the same programme, the longest kept. The fallback guide only fills hours the
     * provider's guides leave empty, a programme running into the provider's next one cut where that one starts.
     */
    fun merge(full: List<EpgEntry>, short: List<EpgEntry>, fallback: List<EpgEntry> = emptyList()): List<EpgEntry> {
        val fromShort = collapse(short)
        val fromFull = collapse(full).filter { entry -> fromShort.none { isSameProgramme(it, entry) } }
        val provider = collapse(fromShort + fromFull)
        if (fallback.isEmpty()) return provider
        val fills = collapse(fallback).mapNotNull { entry ->
            val overlapping = provider.filter { it.startMillis < entry.endMillis && entry.startMillis < it.endMillis }
            val first = overlapping.minByOrNull { it.startMillis } ?: return@mapNotNull entry
            if (entry.startMillis < first.startMillis && first.startMillis - entry.startMillis >= MIN_FILL_MILLIS) {
                entry.copy(endMillis = first.startMillis)
            } else {
                null
            }
        }
        return (provider + fills).sortedBy { it.startMillis }
    }

    /** Sorted, without programmes of no duration, repeats collapsed into the longest. */
    fun collapse(entries: List<EpgEntry>): List<EpgEntry> {
        val kept = ArrayList<EpgEntry>(entries.size)
        for (entry in entries.filter { it.endMillis > it.startMillis }.sortedBy { it.startMillis }) {
            val last = kept.lastOrNull()
            if (last != null && isSameProgramme(last, entry)) {
                if (entry.endMillis - entry.startMillis > last.endMillis - last.startMillis) kept[kept.lastIndex] = entry
            } else {
                kept += entry
            }
        }
        return kept
    }

    fun isSameProgramme(lhs: EpgEntry, rhs: EpgEntry): Boolean {
        val overlap = minOf(lhs.endMillis, rhs.endMillis) - maxOf(lhs.startMillis, rhs.startMillis)
        val shorter = minOf(lhs.endMillis - lhs.startMillis, rhs.endMillis - rhs.startMillis)
        return overlap > shorter / 2
    }

    /**
     * [fetched] plus the programmes of [old] still on at [now] that it no longer lists: providers drop a programme from their
     * guide some time after it starts.
     */
    fun keepingRunning(old: Guide, fetched: Guide, now: Long): Guide {
        val guide = HashMap(fetched)
        for ((channel, entries) in old) {
            val current = fetched[channel].orEmpty()
            val running = entries.filter { entry -> entry.isOn(now) && current.none { isSameProgramme(it, entry) } }
            if (running.isNotEmpty()) guide[channel] = (running + current).sortedBy { it.startMillis }
        }
        return guide
    }

    /** The programme on at [now] and those starting once it ends (a programme listed during the current one isn't "next"). */
    fun schedule(entries: List<EpgEntry>, now: Long): Pair<EpgEntry?, List<EpgEntry>> {
        val current = entries.firstOrNull { it.isOn(now) }
        val after = current?.endMillis ?: now
        return current to entries.filter { it.startMillis >= after }
    }
}

/** Finds a provider's channels in a public guide: by guide id, else by a name key ("FR | TF1 FHD", "TF1.fr" → "tf1"). */
object ChannelMatcher {
    /** Countries whose channels the French guides describe: a German "RTL" isn't the guide's RTL. */
    private val frenchSpeaking = setOf("fr", "be", "ch", "lu", "mc", "ca", "qc")
    private val domains = listOf(".fr", ".be", ".ch", ".ca", ".lu", ".mc")
    private val noise = setOf(
        "uhd", "fhd", "hd", "sd", "4k", "8k", "hevc", "h265", "h264", "50fps", "60fps", "hdr", "backup", "raw", "fr", "france",
    )
    private val separator = Regex("""[^\p{L}\p{N}]+""")

    /** The country tag before a channel's name ("FR | TF1", "UK: BBC One"), if any. */
    fun countryPrefix(name: String): String? {
        val index = name.indexOfFirst { it == '|' || it == ':' }
        if (index < 0) return null
        val tag = name.substring(0, index).trim().lowercase()
        return tag.takeIf { it.length in 2..3 && it.all(Char::isLetter) }
    }

    fun key(name: String): String {
        var text = SearchIndex.normalizeKeepingPunctuation(name)
        if (countryPrefix(name) != null) text = text.substring(text.indexOfFirst { it == '|' || it == ':' } + 1)
        domains.firstOrNull { text.endsWith(it) }?.let { text = text.dropLast(it.length) }
        val words = text.split(separator).filter { it.isNotEmpty() }
        // "France" is noise as a tag, not in "France 2".
        return words.filterIndexed { index, word ->
            !(word in noise && (word != "france" || (index == words.lastIndex && words.size > 1)))
        }.joinToString("")
    }

    data class Channel(val itemId: String, val guideId: String?, val name: String)

    /** Guide channel id → the provider's items it stands for. */
    fun match(channels: List<Channel>, guideNames: Map<String, List<String>>): Map<String, List<String>> {
        val byKey = HashMap<String, String>()
        val byId = HashMap<String, String>()
        for ((guideId, names) in guideNames) {
            byId[guideId.lowercase()] = guideId
            for (name in names + guideId) byKey.putIfAbsent(key(name), guideId)
        }
        byKey.remove("")
        val matches = HashMap<String, MutableList<String>>()
        for (channel in channels) {
            val key = key(channel.name)
            val byNameAllowed = countryPrefix(channel.name)?.let { it in frenchSpeaking } ?: true
            val byName = if (byNameAllowed && key.isNotEmpty()) byKey[key] else null
            val guideId = channel.guideId?.let { byId[it.lowercase()] } ?: byName
            if (guideId != null) matches.getOrPut(guideId) { ArrayList(1) } += channel.itemId
        }
        return matches
    }
}
