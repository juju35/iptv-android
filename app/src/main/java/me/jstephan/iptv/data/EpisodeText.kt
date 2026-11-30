package me.jstephan.iptv.data

import java.text.Normalizer

/** Cleans up the episode titles and summaries panels send. */
object EpisodeText {
    /** Release tags panels add to names: "(MULTi)", "[VOSTFR]", "1080p"… */
    private val tags = Regex(
        """[\[(]?\b(?:multi|vostfr|vost|vff|vfq|vf|truefrench|french|1080p|720p|2160p|4k|uhd|fhd|hd|sd|hevc|x264|x265)\b[\])]?""",
        RegexOption.IGNORE_CASE,
    )

    /** "S03E01", "3x01", "E01", "Episode 1" and what follows it. */
    private val numbered = Regex(
        """(?iu)(?:\bs\d{1,3}\s*e\d{1,4}|\b\d{1,3}x\d{1,4}|\be\d{1,4}|épisode\s*\d+|episode\s*\d+)\s*[-:–—.]*\s*(.*)$""",
    )

    private val diacritics = Regex("""\p{Mn}+""")
    private val nonAlphanumeric = Regex("""[^a-z0-9]+""")

    /** Lowercased, without accents, punctuation or spaces: to compare titles and summaries. */
    fun normalized(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFD)
        .replace(diacritics, "")
        .lowercase()
        .replace(nonAlphanumeric, "")

    fun withoutTags(text: String): String = text.replace(tags, " ").replace(Regex("""\s{2,}"""), " ").trim(' ', '-', '–', '|', ':')

    /**
     * The episode's own title: one of [ownNames] when it isn't the series' name, else what follows the episode number in
     * [rawTitle] ("Lost in Space S03E01 (MULTi) - Three Little Birds" → "Three Little Birds"). Null when there's none.
     */
    fun title(ownNames: List<String>, rawTitle: String?, seriesName: String): String? {
        val seriesKey = normalized(withoutTags(seriesName))
        ownNames.map(::withoutTags).firstOrNull { it.isNotEmpty() && normalized(it) != seriesKey }?.let { return it }
        val afterNumber = rawTitle?.let { numbered.find(it)?.groupValues?.get(1) }?.let(::withoutTags) ?: return null
        return afterNumber.takeIf { it.isNotEmpty() && normalized(it) != seriesKey }
    }
}
