package me.jstephan.iptv.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.dnsoverhttps.DnsOverHttps
import java.net.Inet4Address
import java.net.InetAddress
import java.net.UnknownHostException

/**
 * Name resolution through an encrypted resolver (DNS over HTTPS) instead of the network's, for providers the internet provider's
 * DNS blocks. Applied to the app's HTTP client (lists, guides, images, Media3). VLC resolves names on its own: its HTTP stream
 * addresses are looked up here and played by address when the network's DNS blocks them.
 */
enum class EncryptedDns(val key: String, private val url: String?, private val bootstrap: List<String>) {
    SYSTEM("system", null, emptyList()),
    CLOUDFLARE("cloudflare", "https://cloudflare-dns.com/dns-query", listOf("1.1.1.1", "1.0.0.1")),
    QUAD9("quad9", "https://dns.quad9.net/dns-query", listOf("9.9.9.9", "149.112.112.112")),
    GOOGLE("google", "https://dns.google/dns-query", listOf("8.8.8.8", "8.8.4.4")),
    CUSTOM("custom", null, emptyList()),
    ;

    fun resolver(customUrl: String): Dns? {
        val address = if (this == CUSTOM) customUrl.trim() else url
        val endpoint = address?.toHttpUrlOrNull()?.takeIf { it.isHttps } ?: return null
        return DnsOverHttps.Builder()
            .client(bootstrapClient)
            .url(endpoint)
            // A custom resolver's own name is looked up by the network's DNS.
            .apply { if (bootstrap.isNotEmpty()) bootstrapDnsHosts(bootstrap.map(InetAddress::getByName)) }
            .includeIPv6(false)
            .build()
    }

    companion object {
        /** The resolvers' own lookups: the network's DNS, or their fixed addresses. */
        private val bootstrapClient = OkHttpClient()

        fun of(key: String?) = entries.firstOrNull { it.key == key } ?: SYSTEM

        @Volatile
        private var current: Dns? = null

        /** Applies a choice to every new connection of the app. */
        fun apply(choice: EncryptedDns, customUrl: String) {
            current = choice.resolver(customUrl)
        }

        /** The app's resolver: the encrypted one chosen, else the network's. */
        val dns = Dns { host -> (current ?: Dns.SYSTEM).lookup(host) }

        /**
         * [url] with its host replaced by an address from the encrypted resolver, for VLC, only when the network's DNS doesn't
         * find the host or answers other addresses (a block): servers behind a CDN refuse an address as host name. HTTP only
         * (an HTTPS certificate wouldn't match an address); unchanged otherwise.
         */
        suspend fun playableByVlc(url: String): String = withContext(Dispatchers.IO) {
            val resolver = current
            val parsed = url.toHttpUrlOrNull()
            if (resolver == null || parsed == null || !isNamedHttp(parsed.scheme, parsed.host)) return@withContext url
            val encrypted = ipv4(runCatching { resolver.lookup(parsed.host) }.getOrDefault(emptyList()))
            if (encrypted.isEmpty()) return@withContext url
            val network = try {
                ipv4(Dns.SYSTEM.lookup(parsed.host))
            } catch (error: UnknownHostException) {
                emptySet()
            }
            val loopback = network.any { it.startsWith("127.") || it == "0.0.0.0" }
            val blocked = network.isEmpty() || network.none(encrypted::contains) || loopback
            if (blocked) parsed.newBuilder().host(encrypted.min()).build().toString() else url
        }

        private fun isNamedHttp(scheme: String, host: String): Boolean {
            val isAddress = host.all { it.isDigit() || it == '.' } || host.contains(':')
            return scheme == "http" && host.contains('.') && !isAddress && !host.endsWith(".local")
        }

        private fun ipv4(addresses: List<InetAddress>): Set<String> =
            addresses.filterIsInstance<Inet4Address>().mapNotNullTo(HashSet()) { it.hostAddress }
    }
}
