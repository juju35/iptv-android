package me.jstephan.iptv.data

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

// Panels send the same field as a string, a number or null from one install to the next: these read any of them.

fun JsonElement?.obj(): JsonObject? = this as? JsonObject

fun JsonElement?.array(): JsonArray? = this as? JsonArray

fun JsonElement?.objects(): List<JsonObject> = array()?.mapNotNull { it as? JsonObject }.orEmpty()

/** The value as text: strings as they are, numbers without a trailing `.0`; null for null, objects and arrays. */
fun JsonElement?.text(): String? {
    val primitive = this as? JsonPrimitive ?: return null
    if (primitive is JsonNull) return null
    return if (primitive.isString) primitive.content else PanelText.number(primitive.content)
}

fun JsonElement?.int(): Int? = PanelText.int(text())

fun JsonElement?.double(): Double? = PanelText.double(text())

/** Portals send booleans as true, 1 or "1". */
fun JsonElement?.flag(): Boolean = text()?.lowercase() in setOf("1", "true")

fun JsonElement?.meaningful(): String? = PanelText.meaningful(text())

fun JsonElement?.imageUrl(): String? = PanelText.imageUrl(text())

/** The same readings on plain text, for the streamed lists. */
object PanelText {
    private val placeholderTexts = setOf(
        "n/a", "na", "n.a.", "none", "null", "nil", "-", "--", "0", "?",
        "no plot", "no description", "not available", "aucun", "aucune",
    )

    private val placeholderImages = listOf(
        "not-found", "notfound", "no-image", "no_image", "noimage", "nopic", "no-poster", "noposter", "default", "placeholder",
    )

    /** A JSON number's literal, without a trailing `.0` (ids sent as 123.0). */
    fun number(literal: String): String {
        val value = literal.toDoubleOrNull() ?: return literal
        val whole = value == Math.floor(value) && kotlin.math.abs(value) < 1e15
        return if (whole) value.toLong().toString() else literal
    }

    fun int(text: String?): Int? = text?.trim()?.toDoubleOrNull()?.toInt()

    fun double(text: String?): Double? = text?.trim()?.replace(',', '.')?.toDoubleOrNull()

    /** The text, unless empty or one of the placeholders panels fill missing fields with ("n/A", "-"…). */
    fun meaningful(text: String?): String? {
        val value = text?.trim().orEmpty()
        return value.takeIf { it.isNotEmpty() && it.lowercase() !in placeholderTexts }
    }

    /** The artwork address, unless missing or a panel's "no image" placeholder (`…/not-found.jpg`). */
    fun imageUrl(text: String?): String? {
        val url = meaningful(text) ?: return null
        if (!url.startsWith("http://") && !url.startsWith("https://")) return null
        val file = url.substringAfterLast('/').lowercase()
        return url.takeUnless { placeholderImages.any(file::startsWith) }
    }
}
