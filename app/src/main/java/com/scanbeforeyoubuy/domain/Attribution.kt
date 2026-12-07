package com.scanbeforeyoubuy.domain

internal const val COINGECKO_ATTRIBUTION = "Data provided by CoinGecko"
internal const val COINGECKO_ATTRIBUTION_URL = "https://www.coingecko.com/en/api"

private val MARKET_DATA_FINDING_IDS = setOf("price", "liquidity", "market_cap")

internal fun showsCoinGeckoMarketData(report: RiskReport): Boolean {
    if (report.market != null) return true
    return report.findings.any { it.id in MARKET_DATA_FINDING_IDS }
}
