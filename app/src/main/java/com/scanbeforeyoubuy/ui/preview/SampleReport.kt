package com.scanbeforeyoubuy.ui.preview

import com.scanbeforeyoubuy.domain.Finding
import com.scanbeforeyoubuy.domain.MarketSnapshot
import com.scanbeforeyoubuy.domain.RiskReport
import com.scanbeforeyoubuy.domain.Severity
import com.scanbeforeyoubuy.domain.Verdict

internal fun sampleReport(): RiskReport = RiskReport(
    mintAddress = "EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v",
    verdict = Verdict.Red,
    headline = "High risk",
    summary = "At least one check found a control that can mint, seize, freeze new buyers out, or concentrate the supply. Read the findings before you buy.",
    findings = listOf(
        Finding(
            "mint_authority",
            "Mint authority",
            Severity.Danger,
            "Mint authority is still set to BJE5…5ruG. That account can mint more tokens and dilute holders.",
        ),
        Finding(
            "freeze_authority",
            "Freeze authority",
            Severity.Caution,
            "Freeze authority is still set to 7dGb…Crar. That account can freeze token accounts so the tokens cannot move.",
        ),
        Finding(
            "token_program",
            "Token program",
            Severity.Ok,
            "This is a classic SPL token mint. It does not use Token-2022 extensions.",
        ),
        Finding(
            "supply",
            "Supply and decimals",
            Severity.Info,
            "Supply is 8125034590.493596 tokens with 6 decimals.",
        ),
        Finding(
            "holder_concentration",
            "Holder concentration",
            Severity.Ok,
            "The 10 largest accounts hold 28% of supply. Pools and program accounts are included, so this is a hint, not a list of people.",
        ),
        Finding(
            "market_listing",
            "Listing",
            Severity.Ok,
            "Listed on CoinGecko as USDC (USDC).",
        ),
    ),
    decimals = 6,
    supplyRaw = "8125034590493596",
    supplyUi = "8125034590.493596",
    top10ShareBps = 2800,
    market = MarketSnapshot(
        id = "usd-coin",
        name = "USDC",
        symbol = "USDC",
        priceUsd = 1.0,
        marketCapUsd = 42_000_000_000.0,
        volume24hUsd = 8_200_000_000.0,
        genesisDate = "2018-09-26",
        links = listOf("https://www.circle.com/en/usdc"),
    ),
    marketState = "listed",
    scannedAtEpochMs = 1_765_000_000_000,
)
