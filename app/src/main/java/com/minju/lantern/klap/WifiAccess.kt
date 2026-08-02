package com.minju.lantern.klap

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import java.net.Inet4Address

/**
 * Picks the Wi-Fi network explicitly instead of relying on the default one.
 *
 * The bulb only exists on the LAN, but Android makes mobile data the default network
 * whenever it decides Wi-Fi has no internet. Sockets opened without binding then leave
 * over the cellular interface and can never reach a 192.168.x.x address, so every call
 * here goes through the Wi-Fi [Network] object.
 */
object WifiAccess {

    fun network(context: Context): Network? {
        val manager = context.getSystemService(ConnectivityManager::class.java) ?: return null
        @Suppress("DEPRECATION")
        return manager.allNetworks.firstOrNull { network ->
            val capabilities = manager.getNetworkCapabilities(network)
            capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        }
    }

    /** The phone's own IPv4 address on Wi-Fi, e.g. "192.168.0.31". */
    fun localAddress(context: Context): String? {
        val manager = context.getSystemService(ConnectivityManager::class.java) ?: return null
        val network = network(context) ?: return null
        val properties: LinkProperties = manager.getLinkProperties(network) ?: return null
        return properties.linkAddresses
            .map { it.address }
            .filterIsInstance<Inet4Address>()
            .firstOrNull { !it.isLoopbackAddress }
            ?.hostAddress
    }

    /** The /24 prefix to sweep, e.g. "192.168.0". */
    fun subnetPrefix(context: Context): String? =
        localAddress(context)?.substringBeforeLast('.')
}
