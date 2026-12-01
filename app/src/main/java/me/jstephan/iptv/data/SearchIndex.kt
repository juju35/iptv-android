package me.jstephan.iptv.data

import kotlinx.coroutines.ensureActive
import me.jstephan.iptv.model.MediaItem
import java.text.Normalizer
import kotlin.coroutines.coroutineContext

/**
 * Search over item names that forgives what a remote or a phone keyboard makes hard to type: case, accents, punctuation, spacing
 * and word order ("spider man" finds "Spider-Man", "pokemon" finds "Pokémon", "lete" finds "L'Été"). The names are folded once
 * when the index is built, not on every keystroke; a search gives up as soon as its coroutine is cancelled (a newer one replaced it).
 */
class SearchIndex private constructor(private val items: List<MediaItem>, private val texts: Array<String>) {
    /** The items whose name matches [query], best first (whole title, title start, word starts, anywhere), ties in catalog order. */
    suspend fun search(query: String, limit: Int = Int.MAX_VALUE): List<MediaItem> {
        val text = normalize(query)
        if (text.isEmpty()) return items.take(limit)
        val tokens = text.split(' ')
        val compact = text.replace(" ", "")
        val scores = IntArray(items.size)
        var matches = 0
        for (index in items.indices) {
            if (index % CHECK_EVERY == 0) coroutineContext.ensureActive()
            val score = score(texts[index], text, tokens, compact)
            scores[index] = score
            if (score < NO_MATCH) matches++
        }
        val order = ArrayList<Int>(matches)
        for (index in items.indices) if (scores[index] < NO_MATCH) order += index
        order.sortWith(compareBy<Int> { scores[it] }.thenBy { it })
        return order.asSequence().take(limit).map { items[it] }.toList()
    }

    private fun score(name: String, text: String, tokens: List<String>, compact: String): Int = when {
        name == text -> 0
        name.startsWith(text) || name.contains(" $text") -> 1
        tokens.all { token -> name.startsWith(token) || name.contains(" $token") } -> 2
        tokens.all { name.contains(it) } -> 3
        name.replace(" ", "").contains(compact) -> 4
        else -> NO_MATCH
    }

    companion object {
        private const val CHECK_EVERY = 2000
        private const val NO_MATCH = Int.MAX_VALUE
        private val diacritics = Regex("""\p{Mn}+""")

        /** Folds every name once: call off the main thread, it takes a moment for 100,000 names. */
        /**
         * [previous]: an index of the same catalogue (a filter changed): its normalised names are taken again, by id, rather
         * than normalising 100,000 names once more.
         */
        suspend fun build(items: List<MediaItem>, previous: SearchIndex? = null): SearchIndex {
            val known = previous?.let { index ->
                HashMap<String, String>(index.items.size * 2).apply {
                    index.items.forEachIndexed { i, item -> put(item.id, index.texts[i]) }
                }
            }
            val texts = Array(items.size) { index ->
                if (index % CHECK_EVERY == 0) coroutineContext.ensureActive()
                val item = items[index]
                known?.get(item.id) ?: normalize(item.name)
            }
            return SearchIndex(items, texts)
        }

        /** Lowercased, without accents, ligatures spelled out; punctuation kept. */
        fun normalizeKeepingPunctuation(text: String): String = Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD)
            .replace(diacritics, "")
            .replace("œ", "oe")
            .replace("æ", "ae")
            .replace("ß", "ss")

        /** Lowercased, without accents, ligatures spelled out, every run of other characters a single space. */
        fun normalize(text: String): String {
            val folded = normalizeKeepingPunctuation(text)
            val result = StringBuilder(folded.length)
            var pendingSpace = false
            for (char in folded) {
                if (char.isLetterOrDigit()) {
                    if (pendingSpace && result.isNotEmpty()) result.append(' ')
                    result.append(char)
                    pendingSpace = false
                } else {
                    pendingSpace = true
                }
            }
            return result.toString()
        }
    }
}
