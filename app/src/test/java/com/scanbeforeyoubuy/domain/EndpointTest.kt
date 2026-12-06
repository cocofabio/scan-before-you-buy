package com.scanbeforeyoubuy.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EndpointTest {
    @Test
    fun acceptsHttpsAndStripsATrailingSlash() {
        val url = normalizeHttpsUrl("  https://proxy.example.workers.dev/  ").getOrThrow()
        assertEquals("https://proxy.example.workers.dev", url)
    }

    @Test
    fun rejectsCleartextAndEmbeddedSecrets() {
        assertTrue(normalizeHttpsUrl("http://api.mainnet-beta.solana.com").isFailure)
        assertTrue(normalizeHttpsUrl("https://user:secret@proxy.example").isFailure)
        assertTrue(normalizeHttpsUrl("javascript:alert(1)").isFailure)
        assertTrue(normalizeHttpsUrl("").isFailure)
    }

    @Test
    fun formatsMoneyAndSupplyWithoutLocaleSurprises() {
        assertEquals("$1.20M", formatUsd(1_200_000.0))
        assertEquals("$42.00B", formatUsd(42_000_000_000.0))
        assertEquals("$0.9998", formatUsd(0.9998))
        assertEquals("$0.0500", formatUsd(0.05))
        assertEquals("$0.00001768", formatUsd(0.00001768))
        assertEquals("1000000", formatSupply(java.math.BigInteger("1000000000000"), 6))
        assertEquals("30%", formatPercentFromBps(3_000))
        assertEquals("15%", formatFeePercent(1_500))
        assertEquals("2.50%", formatFeePercent(250))
    }
}
