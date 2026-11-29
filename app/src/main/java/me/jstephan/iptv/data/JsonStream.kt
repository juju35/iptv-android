package me.jstephan.iptv.data

import com.google.gson.Strictness
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken

/**
 * One object of a streamed list, flat: its primitive fields as text and its arrays of primitives as lists. Nested objects are
 * skipped. Panels' lists hold 100,000 entries: reading them this way never builds the whole JSON tree in memory.
 */
class Fields(private val values: Map<String, String>, private val lists: Map<String, List<String>>) {
    operator fun get(key: String): String? = values[key]

    fun list(key: String): List<String> = lists[key].orEmpty()

    fun int(key: String): Int? = PanelText.int(values[key])

    fun double(key: String): Double? = PanelText.double(values[key])

    fun meaningful(key: String): String? = PanelText.meaningful(values[key])

    fun imageUrl(key: String): String? = PanelText.imageUrl(values[key])
}

object JsonStream {
    /**
     * Calls [onItem] for each object of the array found at [path] (keys of nested objects, empty for a top-level array).
     * Anything else (a panel answering an error object, or nothing) yields no item.
     */
    fun objects(reader: JsonReader, path: List<String>, onItem: (Fields) -> Unit) {
        reader.setStrictness(Strictness.LENIENT)
        if (!descend(reader, path)) return
        if (reader.peek() != JsonToken.BEGIN_ARRAY) return
        reader.beginArray()
        while (reader.hasNext()) {
            if (reader.peek() == JsonToken.BEGIN_OBJECT) onItem(readFields(reader)) else reader.skipValue()
        }
        reader.endArray()
    }

    /** Moves into the value at [path]; false when it isn't there. */
    private fun descend(reader: JsonReader, path: List<String>): Boolean {
        for (key in path) {
            if (reader.peek() != JsonToken.BEGIN_OBJECT) return false
            reader.beginObject()
            var found = false
            while (reader.hasNext()) {
                if (reader.nextName() == key) {
                    found = true
                    break
                }
                reader.skipValue()
            }
            if (!found) return false
        }
        return true
    }

    private fun readFields(reader: JsonReader): Fields {
        val values = HashMap<String, String>(32)
        var lists: HashMap<String, List<String>>? = null
        reader.beginObject()
        while (reader.hasNext()) {
            val name = reader.nextName()
            when (reader.peek()) {
                JsonToken.STRING -> values[name] = reader.nextString()
                JsonToken.NUMBER -> values[name] = PanelText.number(reader.nextString())
                JsonToken.BOOLEAN -> values[name] = reader.nextBoolean().toString()
                JsonToken.BEGIN_ARRAY -> {
                    val list = primitives(reader)
                    if (list.isNotEmpty()) (lists ?: HashMap<String, List<String>>().also { lists = it })[name] = list
                }
                else -> reader.skipValue()
            }
        }
        reader.endObject()
        return Fields(values, lists.orEmpty())
    }

    private fun primitives(reader: JsonReader): List<String> {
        val list = ArrayList<String>(4)
        reader.beginArray()
        while (reader.hasNext()) {
            when (reader.peek()) {
                JsonToken.STRING -> list += reader.nextString()
                JsonToken.NUMBER -> list += PanelText.number(reader.nextString())
                else -> reader.skipValue()
            }
        }
        reader.endArray()
        return list
    }
}
