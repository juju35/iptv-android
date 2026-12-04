package me.jstephan.iptv.player

import android.content.Context
import android.content.IntentFilter
import androidx.core.os.bundleOf
import androidx.mediarouter.media.MediaRouteDescriptor
import androidx.mediarouter.media.MediaRouteDiscoveryRequest
import androidx.mediarouter.media.MediaRouteProvider
import androidx.mediarouter.media.MediaRouteProviderDescriptor
import androidx.mediarouter.media.MediaRouter
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import me.jstephan.iptv.R

/**
 * DLNA TVs as routes of the system's media router: the Cast button lists them beside the Chromecasts, in the same picker.
 * They are searched for only while a Cast button is on screen, more often while its picker is open.
 */
class DlnaRouteProvider(context: Context) : MediaRouteProvider(context) {
    private val scope = MainScope()
    private val discovery = DlnaDiscovery(context)

    /** By description address: a renderer already described isn't asked again. */
    private val known = mutableMapOf<String, DlnaDevice>()

    /** Searches in a row a renderer didn't answer: it is dropped after a few, not at the first lost answer. */
    private val misses = mutableMapOf<String, Int>()
    private var scanning: Job? = null

    /** The renderer behind a route (its UDN is in the route's extras). */
    fun device(udn: String): DlnaDevice? = known.values.firstOrNull { it.udn == udn }

    override fun onDiscoveryRequestChanged(request: MediaRouteDiscoveryRequest?) {
        scanning?.cancel()
        scanning = null
        if (request?.selector?.hasControlCategory(CATEGORY) != true) return
        val active = request.isActiveScan
        scanning = scope.launch {
            while (isActive) {
                scan()
                delay(if (active) ACTIVE_EVERY_MILLIS else PASSIVE_EVERY_MILLIS)
            }
        }
    }

    override fun onCreateRouteController(routeId: String): RouteController = object : RouteController() {}

    private suspend fun scan() {
        val locations = discovery.search()
        val described = coroutineScope {
            locations.filter { it !in known }.map { location -> async { location to DlnaRenderer.describe(location) } }.awaitAll()
        }
        described.forEach { (location, device) -> if (device != null) known[location] = device }
        known.keys.toList().forEach { location ->
            if (location in locations) {
                misses.remove(location)
            } else {
                val missed = (misses[location] ?: 0) + 1
                misses[location] = missed
                if (missed >= MAX_MISSES) {
                    known.remove(location)
                    misses.remove(location)
                }
            }
        }
        publish()
    }

    private fun publish() {
        val routes = known.values.distinctBy { it.udn }.map { device ->
            MediaRouteDescriptor.Builder(device.udn, device.name)
                .setDescription(context.getString(R.string.dlna_route_description))
                .addControlFilter(IntentFilter().apply { addCategory(CATEGORY) })
                .setPlaybackType(MediaRouter.RouteInfo.PLAYBACK_TYPE_REMOTE)
                .setDeviceType(MediaRouter.RouteInfo.DEVICE_TYPE_TV)
                .setEnabled(true)
                .setExtras(bundleOf(EXTRA_UDN to device.udn))
                .build()
        }
        descriptor = MediaRouteProviderDescriptor.Builder().addRoutes(routes).build()
    }

    companion object {
        /** The control category of DLNA routes, in the Cast button's selector. */
        const val CATEGORY = "me.jstephan.iptv.CATEGORY_DLNA"
        const val EXTRA_UDN = "me.jstephan.iptv.DLNA_UDN"
        private const val ACTIVE_EVERY_MILLIS = 4_000L
        private const val PASSIVE_EVERY_MILLIS = 30_000L
        private const val MAX_MISSES = 3
    }
}
