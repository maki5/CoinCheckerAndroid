package com.coinchecker.android.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class CoinIdentityTest {
    @Test
    fun `identity key is stable across formatting and notes`() {
        val first = CoinIdentity.create(" 2 ", "eur", "Germany", notes = "first")
        val second = CoinIdentity.create("2", "EUR", "germany", notes = "second")

        assertEquals(first.identityKey, second.identityKey)
        assertEquals("EUR", second.currency)
    }

    @Test
    fun `identity key normalizes unicode composed and decomposed names`() {
        val composed = CoinIdentity.create("2", "EUR", "Côte d'Ivoire")
        val decomposed = CoinIdentity.create("2", "EUR", "Co\u0302te d'Ivoire")

        assertEquals(composed.identityKey, decomposed.identityKey)
    }

    @Test
    fun `national designs are separate identities`() {
        val german = CoinIdentity.create("2", "EUR", "Germany")
        val spanish = CoinIdentity.create("2", "EUR", "Spain")

        assertNotEquals(german.identityKey, spanish.identityKey)
    }

    @Test
    fun `incomplete identity is rejected`() {
        assertThrows(IllegalArgumentException::class.java) {
            CoinIdentity.create("2", "EUR", " ")
        }
    }
}
