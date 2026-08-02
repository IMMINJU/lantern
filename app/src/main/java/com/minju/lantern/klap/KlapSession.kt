package com.minju.lantern.klap

import java.nio.ByteBuffer
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

internal fun sha256(vararg parts: ByteArray): ByteArray {
    val md = MessageDigest.getInstance("SHA-256")
    parts.forEach { md.update(it) }
    return md.digest()
}

internal fun sha1(data: ByteArray): ByteArray =
    MessageDigest.getInstance("SHA-1").digest(data)

internal fun md5(data: ByteArray): ByteArray =
    MessageDigest.getInstance("MD5").digest(data)

internal fun int32be(value: Int): ByteArray =
    ByteBuffer.allocate(4).putInt(value).array()

/**
 * One KLAP encryption session, derived from the two handshake seeds and the auth hash.
 *
 * The last 4 bytes of the derived IV are a signed sequence number that increments on
 * every request and is also sent as the `seq` query parameter. Encrypt and decrypt of a
 * single exchange share the same sequence number, so callers must keep request and
 * response paired.
 */
class KlapSession(localSeed: ByteArray, remoteSeed: ByteArray, authHash: ByteArray) {

    private val key = sha256("lsk".toByteArray(), localSeed, remoteSeed, authHash).copyOf(16)
    private val signatureKey =
        sha256("ldk".toByteArray(), localSeed, remoteSeed, authHash).copyOf(28)
    private val ivPrefix: ByteArray
    private var seq: Int

    init {
        val fullIv = sha256("iv".toByteArray(), localSeed, remoteSeed, authHash)
        ivPrefix = fullIv.copyOf(12)
        seq = ByteBuffer.wrap(fullIv, 28, 4).int
    }

    private fun cipher(mode: Int): Cipher {
        val iv = ivPrefix + int32be(seq)
        return Cipher.getInstance("AES/CBC/PKCS5Padding").apply {
            init(mode, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        }
    }

    /** Encrypts a request body and returns it with the sequence number to send as `seq`. */
    fun encrypt(plain: ByteArray): Pair<ByteArray, Int> {
        seq += 1
        val ciphertext = cipher(Cipher.ENCRYPT_MODE).doFinal(plain)
        val signature = sha256(signatureKey, int32be(seq), ciphertext)
        return (signature + ciphertext) to seq
    }

    /** Decrypts a response body. The first 32 bytes are the device's signature. */
    fun decrypt(payload: ByteArray): ByteArray {
        require(payload.size > 32) { "KLAP response too short: ${payload.size} bytes" }
        return cipher(Cipher.DECRYPT_MODE).doFinal(payload, 32, payload.size - 32)
    }
}
