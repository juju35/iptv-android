package me.jstephan.iptv.data

/** Language and quality tags read from names, as the iOS app does: "FR | Movies", "Dune (VOSTFR)", "TF1 FHD". */
object ContentTags {
    data class Option(val tag: String, val count: Int)

    private val leadingCode = Regex("""^\s*[\[(|]?\s*([A-Z]{2,3})\s*(?:[\])|:•]|\s-\s)""")
    private val releaseTag = Regex("""\b(VOSTFR|VOST|VFF|VFQ|VFI|VF|VO|MULTI(?:SUBS)?)\b""", RegexOption.IGNORE_CASE)
    private val qualityAliases = listOf(
        "8K" to setOf("8K", "4320P"),
        "4K" to setOf("4K", "UHD", "2160P"),
        "FHD" to setOf("FHD", "1080P", "FULLHD"),
        "HD" to setOf("HD", "HD+", "720P"),
        "SD" to setOf("SD", "480P", "576P"),
        "HEVC" to setOf("HEVC", "H265"),
    )
    private val qualitySeparator = Regex("""[^\p{L}\p{N}+]+""")
    private val wordSeparator = Regex("""[^\p{L}\p{N}]+""")

    /** "FR" for "FR | Movies" or "[FR] …", "VOSTFR" for "… (VOSTFR)", "MULTI" for "MULTi" / "MULTISUBS". */
    fun language(name: String): String? {
        leadingCode.find(name)?.let { return it.groupValues[1] }
        val tag = releaseTag.find(name)?.groupValues?.get(1)?.uppercase() ?: return null
        return if (tag.startsWith("MULTI")) "MULTI" else tag
    }

    fun quality(name: String): String? {
        val tokens = name.uppercase().split(qualitySeparator).toSet()
        return qualityAliases.firstOrNull { (_, aliases) -> aliases.any(tokens::contains) }?.first
    }

    /** "TEST" as a word, or a separator line ("★★★ SPORT ★★★"). */
    fun isTest(name: String): Boolean =
        isSeparator(name) || name.uppercase().split(wordSeparator).any { it == "TEST" || it == "TESTS" }

    fun isSeparator(name: String): Boolean {
        // Providers' names often end with "\r" or invisible marks (zero-width space, BOM), as iptv for Apple trims too: framing
        // "TF1 HD" with them must not make it a separator.
        val trimmed = name.trim { it.isWhitespace() || it.category == CharCategory.CONTROL || it.category == CharCategory.FORMAT }
        if (trimmed.isEmpty()) return false
        fun isDecoration(char: Char) = !char.isLetterOrDigit() && !char.isWhitespace() && char !in "[]()+"
        return isDecoration(trimmed.first()) && isDecoration(trimmed.last()) && trimmed.any(Char::isLetter)
    }

    /**
     * [name] without the texts to remove (whole words when they start or end with a letter or digit, any case) and without
     * decoration (emoji, symbols, box bars), spaces tidied. The name as it is when nothing would be left.
     */
    fun cleanedName(name: String, removals: List<String>): String {
        var result = name
        for (removal in removals.filter { it.isNotEmpty() }) {
            val before = if (removal.first().isLetterOrDigit()) """(?<![\p{L}\p{N}])""" else ""
            val after = if (removal.last().isLetterOrDigit()) """(?![\p{L}\p{N}])""" else ""
            result = result.replace(Regex(before + Regex.escape(removal) + after, RegexOption.IGNORE_CASE), " ")
        }
        val kept = StringBuilder(result.length)
        var index = 0
        while (index < result.length) {
            val codePoint = result.codePointAt(index)
            // Invisible marks (zero-width space, BOM, "\r") go too; tabs and no-break spaces become plain spaces.
            when {
                isDecoration(codePoint) || isInvisible(codePoint) -> Unit
                Character.isWhitespace(codePoint) || Character.isSpaceChar(codePoint) -> kept.append(' ')
                else -> kept.appendCodePoint(codePoint)
            }
            index += Character.charCount(codePoint)
        }
        val tidied = kept.toString()
            .trim { it.isWhitespace() || it in "-:•·/[]()" }
            .split(' ')
            .filter { it.isNotEmpty() }
            .joinToString(" ")
        return tidied.ifEmpty { name }
    }

    private fun isInvisible(codePoint: Int): Boolean {
        val type = Character.getType(codePoint)
        return type == Character.FORMAT.toInt() || type == Character.CONTROL.toInt() && !Character.isWhitespace(codePoint)
    }

    private fun isDecoration(codePoint: Int): Boolean {
        if (codePoint <= Char.MAX_VALUE.code && codePoint.toChar() in "|│┃‖¦") return true
        if (codePoint in 0x2460..0x24FF || codePoint in 0x1F100..0x1F1FF) return true
        val type = Character.getType(codePoint)
        return type == Character.OTHER_SYMBOL.toInt() || type == Character.MODIFIER_SYMBOL.toInt()
    }

    /** The tags with how many items carry them, most frequent first. */
    fun options(tags: List<String>): List<Option> = tags.groupingBy { it }
        .eachCount()
        .map { (tag, count) -> Option(tag, count) }
        .sortedWith(compareByDescending<Option> { it.count }.thenBy { it.tag })
}
