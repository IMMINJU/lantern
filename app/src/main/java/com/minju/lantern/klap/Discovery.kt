package com.minju.lantern.klap

import android.content.Context
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

/**
 * Finds the bulb by sweeping the local /24.
 *
 * TP-Link's own UDP discovery on port 20002 needs its own key exchange, and all we
 * actually need is an address that completes a KLAP handshake with these credentials.
 * A matching handshake also proves it is the right device and not some other TP-Link box.
 *
 * The sweep runs in two passes. A full handshake is three round trips, which is far too
 * slow to attempt against 254 addresses, so a cheap TCP connect narrows the field first
 * and only the few hosts listening on port 80 get a real handshake.
 */
object Discovery {

    private const val TAG = "Klap"
    private const val PORT = 80
    private const val CONNECT_TIMEOUT_MS = 400
    private const val PROBE_TIMEOUT_MS = 6_000
    private const val CONCURRENCY = 32

    sealed interface Result {
        /** [authHash] is the one that authenticated, which may not be the first tried. */
        data class Found(val host: String, val authHash: ByteArray) : Result
        /** Nothing on the subnet answered a handshake with any of the credential forms. */
        data class NotFound(val subnet: String, val hostsSeen: Int) : Result
        /** The phone is not on Wi-Fi, so there is no LAN to search. */
        data object NoWifi : Result
    }

    suspend fun findBulb(context: Context, authHashes: List<ByteArray>): Result = coroutineScope {
        val prefix = WifiAccess.subnetPrefix(context) ?: return@coroutineScope Result.NoWifi
        val network = { WifiAccess.network(context) }

        val listening = (1..254)
            .map { "$prefix.$it" }
            .chunked(CONCURRENCY)
            .flatMap { chunk ->
                chunk.map { host -> async(Dispatchers.IO) { if (accepts(context, host)) host else null } }
                    .awaitAll()
                    .filterNotNull()
            }

        android.util.Log.i(TAG, "sweep of $prefix.x found ${listening.size} hosts on :80 $listening")
        for (host in listening) {
            val match = authenticate(host, authHashes, PROBE_TIMEOUT_MS, network)
            if (match != null) return@coroutineScope Result.Found(host, match)
        }
        Result.NotFound("$prefix.x", listening.size)
    }

    /** Returns the first auth hash the host accepts, or null if none do. */
    suspend fun authenticate(
        host: String,
        authHashes: List<ByteArray>,
        timeoutMs: Int = DEFAULT_TIMEOUT_MS,
        network: () -> android.net.Network? = { null },
    ): ByteArray? {
        android.util.Log.i(TAG, "trying ${authHashes.size} credential forms against $host")
        return authHashes.firstOrNull { probe(host, it, timeoutMs, network) }
    }

    /** Cheap "is anything listening on port 80" check, bound to the Wi-Fi interface. */
    private fun accepts(context: Context, host: String): Boolean {
        val factory = WifiAccess.network(context)?.socketFactory
        val socket: Socket = factory?.createSocket() ?: Socket()
        return try {
            socket.connect(InetSocketAddress(host, PORT), CONNECT_TIMEOUT_MS)
            true
        } catch (e: IOException) {
            false
        } finally {
            runCatching { socket.close() }
        }
    }

    /** Confirms a specific address answers KLAP with these credentials. */
    private suspend fun probe(
        host: String,
        authHash: ByteArray,
        timeoutMs: Int,
        network: () -> android.net.Network?,
    ): Boolean = withContext(Dispatchers.IO) {
        try {
            TapoBulb(KlapClient(host, authHash, timeoutMs, network)).getState()
            true
        } catch (e: Exception) {
            // Any failure here means "not our bulb at this address", including malformed
            // JSON from some other device that happens to answer on port 80.
            false
        }
    }
}
