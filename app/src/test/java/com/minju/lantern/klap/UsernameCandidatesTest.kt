package com.minju.lantern.klap

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A TP-Link account can be a phone number, and the KLAP hash is over the exact string,
 * so setup has to try the spellings a user might type.
 */
class UsernameCandidatesTest {

    @Test
    fun `hyphenated korean mobile number expands to the usual forms`() {
        val forms = KlapClient.usernameCandidates("010-1234-5678")
        assertTrue("01012345678" in forms)
        assertTrue("+821012345678" in forms)
        assertTrue("821012345678" in forms)
        assertTrue("00821012345678" in forms)
    }

    @Test
    fun `international form expands back to the local one`() {
        val forms = KlapClient.usernameCandidates("+82 10 1234 5678")
        assertTrue("01012345678" in forms)
        assertTrue("+821012345678" in forms)
    }

    @Test
    fun `email keeps its exact spelling and gains a lowercase form`() {
        val forms = KlapClient.usernameCandidates("  Minju@Example.com ")
        assertEquals("Minju@Example.com", forms.first())
        assertTrue("minju@example.com" in forms)
    }

    @Test
    fun `candidates are free of duplicates and blanks`() {
        val forms = KlapClient.usernameCandidates("minju@example.com")
        assertEquals(forms.distinct(), forms)
        assertTrue(forms.none { it.isBlank() })
    }

    @Test
    fun `password candidates cover a trailing space from the keyboard`() {
        assertEquals(listOf("hunter2 ", "hunter2"), KlapClient.passwordCandidates("hunter2 "))
        assertEquals(listOf("hunter2"), KlapClient.passwordCandidates("hunter2"))
    }
}
