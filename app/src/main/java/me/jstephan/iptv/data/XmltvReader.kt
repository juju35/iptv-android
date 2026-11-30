package me.jstephan.iptv.data

import java.io.Reader
import java.time.LocalDateTime
import java.time.ZoneOffset

/**
 * Streams an XMLTV guide (`<channel id>` with its `<display-name>`s, then `<programme start stop channel>` with `<title>` and
 * `<desc>`). Hand-rolled rather than a DOM or pull parser: complete guides are over 100 MB, this reads them in one pass with a
 * small buffer, and builds titles and summaries only for the programmes [Handler.wants] asks for.
 */
class XmltvReader(private val source: Reader) {
    interface Handler {
        fun channel(id: String, names: List<String>) = Unit

        /** Whether the programmes of [channel] are wanted at all: the others are skipped without reading their text. */
        fun wants(channel: String): Boolean = true

        fun programme(channel: String, startMillis: Long, stopMillis: Long, title: String, description: String?)
    }

    private val buffer = CharArray(BUFFER)
    private var length = 0
    private var position = 0

    private fun next(): Int {
        if (position == length) {
            length = source.read(buffer)
            position = 0
            if (length <= 0) {
                length = 0
                return -1
            }
        }
        return buffer[position++].code
    }

    fun read(handler: Handler) {
        val state = State()
        val text = StringBuilder()
        while (true) {
            var char = next()
            while (char != -1 && char != '<'.code) {
                if (state.capturing) text.append(char.toChar())
                char = next()
            }
            if (char == -1) return
            when (val tag = tag(state.capturing, text)) {
                null -> Unit
                is Tag.Start -> state.start(tag, handler, text)
                is Tag.End -> state.end(tag.name, handler, text)
            }
        }
    }

    private sealed interface Tag {
        class Start(val name: String, val attributes: Map<String, String>, val selfClosing: Boolean) : Tag
        class End(val name: String) : Tag
    }

    /** After a `<`: a start or end tag; null for a comment, a declaration or CDATA (whose text goes to [text] when capturing). */
    private fun tag(capturing: Boolean, text: StringBuilder): Tag? {
        val first = next()
        return when (first) {
            '?'.code -> skipPast("?>").let { null }
            '!'.code -> special(capturing, text)
            '/'.code -> {
                val (name, stop) = readName(next())
                if (stop != '>'.code) skipPast(">")
                Tag.End(name)
            }
            else -> startTag(first)
        }
    }

    private fun special(capturing: Boolean, text: StringBuilder): Tag? {
        val marker = StringBuilder()
        while (marker.length < 7) {
            val char = next()
            if (char == -1) return null
            marker.append(char.toChar())
            if (marker.toString() == "--") {
                skipPast("-->")
                return null
            }
            if (marker.toString() == "[CDATA[") {
                val content = readUntil("]]>")
                if (capturing) text.append(content)
                return null
            }
            if (char == '>'.code) return null
        }
        skipPast(">")
        return null
    }

    private fun startTag(first: Int): Tag? {
        val (name, stop) = readName(first)
        val attributes = HashMap<String, String>(4)
        var char = stop
        while (char != -1) {
            when {
                char == '>'.code -> return Tag.Start(name, attributes, selfClosing = false)
                char == '/'.code -> {
                    skipPast(">")
                    return Tag.Start(name, attributes, selfClosing = true)
                }
                char.toChar().isWhitespace() -> char = next()
                else -> char = readAttribute(char, attributes)
            }
        }
        return null
    }

    /** `name="value"` (or single quotes) starting with [first] into [attributes]; the character after it. */
    private fun readAttribute(first: Int, attributes: MutableMap<String, String>): Int {
        val (attribute, after) = readName(first)
        var char = after
        while (char != -1 && char.toChar() !in VALUE_START) char = next()
        if (char != '"'.code && char != '\''.code) return char
        val quote = char
        val value = StringBuilder()
        char = next()
        while (char != -1 && char != quote) {
            value.append(char.toChar())
            char = next()
        }
        attributes[attribute] = decodeEntities(value)
        return next()
    }

    /** A tag or attribute name starting with [first], and the character after it. */
    private fun readName(first: Int): Pair<String, Int> {
        val name = StringBuilder()
        var char = first
        while (char != -1 && !char.toChar().isWhitespace() && char.toChar() !in NAME_END) {
            name.append(char.toChar())
            char = next()
        }
        return name.toString() to char
    }

    private fun skipPast(end: String) {
        readUntil(end)
    }

    private fun readUntil(end: String): String {
        val content = StringBuilder()
        while (true) {
            val char = next()
            if (char == -1) return content.toString()
            content.append(char.toChar())
            if (content.endsWith(end)) return content.substring(0, content.length - end.length)
        }
    }

    /** Element state while reading: the channel or programme open, and what is being captured. */
    private class State {
        var capturing = false
        private var element: String? = null
        private var channelId: String? = null
        private val names = ArrayList<String>(2)
        private var programme: Triple<String, Long, Long>? = null
        private var title: String? = null
        private var description: String? = null

        fun start(tag: Tag.Start, handler: Handler, text: StringBuilder) {
            when (tag.name) {
                "channel" -> {
                    channelId = tag.attributes["id"]
                    names.clear()
                }
                "programme" -> {
                    val channel = tag.attributes["channel"]
                    val start = time(tag.attributes["start"])
                    val stop = time(tag.attributes["stop"])
                    val times = if (start != null && stop != null) start to stop else null
                    programme = if (channel != null && times != null && handler.wants(channel)) {
                        Triple(channel, times.first, times.second)
                    } else {
                        null
                    }
                    title = null
                    description = null
                }
                "display-name", "title", "desc" -> if (!tag.selfClosing && wantsText(tag.name)) {
                    element = tag.name
                    capturing = true
                    text.setLength(0)
                }
            }
        }

        private fun wantsText(name: String) = when (name) {
            "display-name" -> channelId != null
            "title" -> programme != null && title == null
            else -> programme != null && description == null
        }

        fun end(name: String, handler: Handler, text: StringBuilder) {
            if (capturing && name == element) {
                val value = decodeEntities(text).trim()
                when (name) {
                    "display-name" -> if (value.isNotEmpty()) names += value
                    "title" -> title = value
                    "desc" -> description = value.takeIf { it.isNotEmpty() }
                }
                capturing = false
                element = null
                return
            }
            when (name) {
                "channel" -> channelId?.let { handler.channel(it, names.toList()) }.also { channelId = null }
                "programme" -> programme?.let { (channel, start, stop) ->
                    handler.programme(channel, start, stop, title?.takeIf { it.isNotEmpty() } ?: "—", description)
                }.also { programme = null }
            }
        }
    }

    companion object {
        private const val BUFFER = 64 * 1024
        private val VALUE_START = setOf('"', '\'', '>')
        private val NAME_END = setOf('>', '/', '=')
        private val OFFSET = Regex("[+-][0-9]{4}")

        /** `20261029120000 +0100`; without an offset, UTC. Null when it isn't such a time. */
        fun time(value: String?): Long? {
            val text = value?.trim() ?: return null
            if (text.length < 14 || !text.substring(0, 14).all(Char::isDigit)) return null
            val offset = text.substring(14).trim().let { zone ->
                if (zone.matches(OFFSET)) {
                    val sign = if (zone[0] == '-') -1 else 1
                    ZoneOffset.ofHoursMinutes(sign * zone.substring(1, 3).toInt(), sign * zone.substring(3, 5).toInt())
                } else {
                    ZoneOffset.UTC
                }
            }
            return runCatching {
                LocalDateTime.of(
                    text.substring(0, 4).toInt(),
                    text.substring(4, 6).toInt(),
                    text.substring(6, 8).toInt(),
                    text.substring(8, 10).toInt(),
                    text.substring(10, 12).toInt(),
                    text.substring(12, 14).toInt(),
                ).toEpochSecond(offset) * 1000
            }.getOrNull()
        }

        fun decodeEntities(text: CharSequence): String {
            if ('&' !in text) return text.toString()
            val result = StringBuilder(text.length)
            var index = 0
            while (index < text.length) {
                val char = text[index]
                val end = if (char == '&') text.indexOf(';', index) else -1
                if (end in index + 2..index + 10) {
                    val entity = text.substring(index + 1, end)
                    val decoded = when {
                        entity == "amp" -> "&"
                        entity == "lt" -> "<"
                        entity == "gt" -> ">"
                        entity == "quot" -> "\""
                        entity == "apos" -> "'"
                        entity.startsWith("#x") -> entity.drop(2).toIntOrNull(16)?.let(::codePoint)
                        entity.startsWith("#") -> entity.drop(1).toIntOrNull()?.let(::codePoint)
                        else -> null
                    }
                    if (decoded != null) {
                        result.append(decoded)
                        index = end + 1
                        continue
                    }
                }
                result.append(char)
                index++
            }
            return result.toString()
        }

        private fun codePoint(value: Int): String? = if (Character.isValidCodePoint(value)) String(Character.toChars(value)) else null
    }
}
