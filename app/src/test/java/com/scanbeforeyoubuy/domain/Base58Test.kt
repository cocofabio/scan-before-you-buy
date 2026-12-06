package com.scanbeforeyoubuy.domain

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Base58Test {
    @Test
    fun roundTripsKnownVectors() {
        assertEquals("", Base58.encode(ByteArray(0)))
        assertArrayEquals(ByteArray(0), Base58.decode(""))
        assertEquals("2g", Base58.encode(hex("61")))
        assertEquals("a3gV", Base58.encode(hex("626262")))
        assertEquals("aPEr", Base58.encode(hex("636363")))
        assertEquals("JxF12TrwUP45BMd", Base58.encode("Hello World".toByteArray()))
        assertEquals("Hello World", String(Base58.decode("JxF12TrwUP45BMd")))
        assertEquals("1".repeat(32), Base58.encode(ByteArray(32)))
        assertEquals(32, Base58.decode("1".repeat(32)).size)
    }

    @Test
    fun rejectsAlphabetLookalikes() {
        assertFalse(isSolanaAddress("0".repeat(32)))
        assertFalse(isSolanaAddress("O".repeat(44)))
        assertFalse(isSolanaAddress("I".repeat(44)))
        assertFalse(isSolanaAddress("l".repeat(44)))
        assertFalse(isSolanaAddress(""))
    }

    @Test
    fun acceptsARealMintAndFindsItInsideAUrl() {
        val usdc = "EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v"
        assertTrue(isSolanaAddress(usdc))
        assertEquals(usdc, Base58.encode(Base58.decode(usdc)))
        assertEquals(usdc, extractMint("  $usdc\n"))
        assertEquals(usdc, extractMint("https://solscan.io/token/$usdc"))
        assertEquals(usdc, extractMint("https://pump.fun/coin/$usdc"))
        assertNull(extractMint("not a mint"))
        assertNull(extractMint("https://example.com/nope"))
    }

    private fun hex(value: String): ByteArray {
        return value.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    }
}
