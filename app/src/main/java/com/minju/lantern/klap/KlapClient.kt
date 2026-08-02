package com.minju.lantern.klap

import android.net.Network
import android.util.Log
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.SecureRandom
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class KlapAuthException(message: String) : IOException(message)

private const val SESSION_COOKIE = "TP_SESSIONID"
private const val TAG = "Klap"
const val DEFAULT_TIMEOUT_MS = 5_000

/** Sessions are good for 24h on the device; re-handshake well before that. */
private const val SESSION_LIFETIME_MS = 20 * 60 * 60 * 1000L

/**
 * Local KLAP v2 transport for Tapo devices.
 *
 * Requires "Third-Party Compatibility" to be enabled in the Tapo app, otherwise the
 * device answers with the TPAP scheme instead and every handshake here fails.
 */
class KlapClient(
    private val host: String,
    private val authHash: ByteArray,
    private val timeoutMs: Int = DEFAULT_TIMEOUT_MS,
    /**
     * Resolved per call, because the Wi-Fi network object changes across reconnects.
     * Returning null falls back to the default network.
     */
    private val network: () -> Network? = { null },
) {

    private val base = "http://$host:80/app"
    private val mutex = Mutex()
    private var session: KlapSession? = null
    private var sessionCookie: String? = null
    private var sessionStartedAt = 0L

    /** Sends one JSON request and returns the decrypted JSON response. */
    suspend fun request(json: String): String = withContext(Dispatchers.IO) {
        mutex.withLock {
            try {
                sendLocked(json)
            } catch (e: KlapAuthException) {
                throw e
            } catch (e: IOException) {
                // A stale session shows up as a 403 or a decrypt failure. Retry once.
                session = null
                sendLocked(json)
            }
        }
    }

    private fun sendLocked(json: String): String {
        val current = ensureSession()
        val (body, seq) = current.encrypt(json.toByteArray())
        val response = post("$base/request?seq=$seq", body, sessionCookie)
        if (response.status == 403) {
            session = null
            throw IOException("Device rejected the session (403)")
        }
        if (response.status != 200) {
            throw IOException("Device returned HTTP ${response.status} for seq $seq")
        }
        return String(current.decrypt(response.body))
    }

    private fun ensureSession(): KlapSession {
        val existing = session
        val fresh = System.currentTimeMillis() - sessionStartedAt < SESSION_LIFETIME_MS
        if (existing != null && fresh) return existing
        return handshake()
    }

    private fun handshake(): KlapSession {
        val localSeed = ByteArray(16).also { SecureRandom().nextBytes(it) }

        val first = post("$base/handshake1", localSeed, null)
        if (first.status != 200) {
            Log.w(TAG, "$host handshake1 HTTP ${first.status}")
            throw IOException("handshake1 returned HTTP ${first.status}")
        }
        if (first.body.size != 48) {
            Log.w(TAG, "$host handshake1 body was ${first.body.size} bytes, expected 48")
            throw IOException("handshake1 returned ${first.body.size} bytes, expected 48")
        }
        val remoteSeed = first.body.copyOfRange(0, 16)
        val deviceHash = first.body.copyOfRange(16, 48)

        val expected = sha256(localSeed, remoteSeed, authHash)
        if (!expected.contentEquals(deviceHash)) {
            Log.w(
                TAG,
                "$host rejected these credentials. " +
                    "expected=${expected.take(4).toHex()} device=${deviceHash.take(4).toHex()}",
            )
            throw KlapAuthException(
                "Device rejected the credentials. Check the TP-Link account and password."
            )
        }
        Log.i(TAG, "$host accepted the credentials")

        sessionCookie = first.cookie
        val second = post(
            "$base/handshake2",
            sha256(remoteSeed, localSeed, authHash),
            sessionCookie,
        )
        if (second.status != 200) {
            throw IOException("handshake2 returned HTTP ${second.status}")
        }

        return KlapSession(localSeed, remoteSeed, authHash).also {
            session = it
            sessionStartedAt = System.currentTimeMillis()
        }
    }

    private class Response(val status: Int, val body: ByteArray, val cookie: String?)

    private fun List<Byte>.toHex() = joinToString("") { "%02x".format(it) }

    private fun post(url: String, payload: ByteArray, cookie: String?): Response {
        val target = URL(url)
        val opened = network()?.openConnection(target) ?: target.openConnection()
        val connection = (opened as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            doOutput = true
            setFixedLengthStreamingMode(payload.size)
            setRequestProperty("Content-Type", "application/octet-stream")
            cookie?.let { setRequestProperty("Cookie", it) }
        }
        try {
            connection.outputStream.use { it.write(payload) }
            val status = connection.responseCode
            val stream = if (status == 200) connection.inputStream else connection.errorStream
            val body = stream?.use { it.readBytes() } ?: ByteArray(0)
            return Response(status, body, extractSessionCookie(connection))
        } finally {
            connection.disconnect()
        }
    }

    /**
     * The device also sets a TIMEOUT cookie on handshake1 that it does not accept back,
     * so only TP_SESSIONID is kept.
     */
    private fun extractSessionCookie(connection: HttpURLConnection): String? {
        val headers = connection.headerFields["Set-Cookie"] ?: return null
        for (header in headers) {
            val pair = header.split(";").first().trim()
            if (pair.startsWith("$SESSION_COOKIE=")) return pair
        }
        return null
    }

    companion object {
        /** KLAP v2 auth hash. The raw password is never needed again once this is derived. */
        fun authHash(username: String, password: String): ByteArray =
            sha256(sha1(username.toByteArray()), sha1(password.toByteArray()))

        /**
         * The hash is over the exact username string, and a TP-Link account can be a phone
         * number as easily as an email. "010-1234-5678", "01012345678" and "+821012345678"
         * all hash differently, and a phone keyboard may capitalise or append a space, so
         * setup tries each plausible spelling rather than making the user guess.
         */
        fun usernameCandidates(raw: String): List<String> {
            val trimmed = raw.trim()
            val digits = trimmed.filter { it.isDigit() }
            val forms = mutableListOf(trimmed, trimmed.lowercase())
            if (digits.isNotEmpty()) {
                forms += digits
                if (digits.startsWith("0")) {
                    val withoutZero = digits.drop(1)
                    forms += "+82$withoutZero"
                    forms += "82$withoutZero"
                    forms += "0082$withoutZero"
                }
                if (digits.startsWith("82")) {
                    forms += "0${digits.drop(2)}"
                    forms += "+$digits"
                }
            }
            return forms.filter { it.isNotEmpty() }.distinct()
        }

        /** Passwords rarely have surrounding spaces, but phone keyboards add them. */
        fun passwordCandidates(raw: String): List<String> =
            listOf(raw, raw.trim()).filter { it.isNotEmpty() }.distinct()
    }
}
