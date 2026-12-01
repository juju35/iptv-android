package me.jstephan.iptv.data

import me.jstephan.iptv.model.Provider

private const val MASK = "•••"
private const val SHORTEST = 3

/**
 * [this] (an error shown on screen) without the provider's username, password and MAC address: errors carry stream addresses,
 * and Xtream puts the account in them.
 */
fun String.redacted(provider: Provider?): String {
    provider ?: return this
    return listOf(provider.password, provider.username, provider.macAddress)
        .filter { it.length >= SHORTEST }
        .sortedByDescending { it.length }
        .fold(this) { text, secret -> text.replace(secret, MASK, ignoreCase = true) }
}
