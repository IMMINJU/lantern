package com.minju.lantern.klap

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Checks the Kotlin KLAP v2 port against reference values produced by python-kasa.
 *
 * Regenerate the expected values with tools/klap_vectors.py if the protocol changes.
 */
class KlapVectorsTest {

    private val username = "user@example.com"
    private val password = "hunter2"
    private val localSeed = ByteArray(16) { it.toByte() }
    private val remoteSeed = ByteArray(16) { (it + 16).toByte() }
    private val request = """{"method":"get_device_info"}"""

    private val authHash = KlapClient.authHash(username, password)

    @Test
    fun `auth hash matches python-kasa`() {
        assertEquals(
            "b49b2da16ee8155335c944a908c08fb4d18ea952ca0f73b60c8f77d08642e781",
            authHash.toHex(),
        )
    }

    @Test
    fun `handshake hashes match python-kasa`() {
        assertEquals(
            "f55f1932e0bebe2e755839cf79f0ac918e136ae7038f9effbe21bf1285b3a1c2",
            sha256(localSeed, remoteSeed, authHash).toHex(),
        )
        assertEquals(
            "94bdb61c3b7f1fbe093dfc783d8dd91f8fb9141d0f99ccad01f0831c1c3dbcbe",
            sha256(remoteSeed, localSeed, authHash).toHex(),
        )
    }

    @Test
    fun `first encrypted request matches python-kasa byte for byte`() {
        val session = KlapSession(localSeed, remoteSeed, authHash)
        val (payload, seq) = session.encrypt(request.toByteArray())

        assertEquals(-1214602356, seq)
        assertEquals(
            "4a9557ab0c4032934d2492030180a48b954b109b6c3b06921cc71ad321c2cd9d" +
                "1b303cb7964666646cc7b197a94ec8b5022041706736544b70a31400646797cb",
            payload.toHex(),
        )
    }

    @Test
    fun `decrypt reverses encrypt for the same sequence number`() {
        val session = KlapSession(localSeed, remoteSeed, authHash)
        val (payload, _) = session.encrypt(request.toByteArray())
        assertArrayEquals(request.toByteArray(), session.decrypt(payload))
    }

    @Test
    fun `sequence number increments on every request`() {
        val session = KlapSession(localSeed, remoteSeed, authHash)
        val first = session.encrypt(request.toByteArray()).second
        val second = session.encrypt(request.toByteArray()).second
        assertEquals(first + 1, second)
    }

    private fun ByteArray.toHex() = joinToString("") { "%02x".format(it) }
}
