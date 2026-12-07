package com.scanbeforeyoubuy.domain

import com.scanbeforeyoubuy.ui.preview.sampleReport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AttributionTest {
    @Test
    fun creditLineAndApiLink() {
        assertEquals("Data provided by CoinGecko", COINGECKO_ATTRIBUTION)
        assertEquals("https://www.coingecko.com/en/api", COINGECKO_ATTRIBUTION_URL)
    }

    @Test
    fun listedReportShowsTheCredit() {
        assertTrue(showsCoinGeckoMarketData(sampleReport()))
    }

    @Test
    fun priceFindingShowsTheCreditEvenWithoutASnapshot() {
        val report = sampleReport().copy(
            market = null,
            findings = listOf(
                Finding(
                    id = "price",
                    title = "Price",
                    severity = Severity.Info,
                    detail = "Last price on CoinGecko is $1.00.",
                ),
            ),
        )
        assertTrue(showsCoinGeckoMarketData(report))
    }

    @Test
    fun onChainOnlyReportHidesTheCredit() {
        val report = sampleReport().copy(
            market = null,
            marketState = "not_listed",
            findings = sampleReport().findings.filter { it.id != "market_listing" },
        )
        assertFalse(showsCoinGeckoMarketData(report))
    }
}
