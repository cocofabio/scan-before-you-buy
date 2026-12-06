package com.scanbeforeyoubuy.domain

import java.math.BigInteger
import java.time.LocalDate
import java.time.format.DateTimeParseException
import java.time.temporal.ChronoUnit

internal object RiskThresholds {
    const val FEE_DANGER_BPS = 1_000
    const val CONCENTRATION_CAUTION_BPS = 4_000
    const val CONCENTRATION_DANGER_BPS = 7_000
    const val VERY_YOUNG_DAYS = 7
    const val YOUNG_DAYS = 30
    const val THIN_VOLUME_USD = 5_000.0
    const val THIN_MARKET_CAP_USD = 25_000.0
}

internal fun score(
    mintAddress: String,
    chain: ChainSnapshot,
    market: MarketLookup,
    today: LocalDate,
    scannedAtEpochMs: Long,
): RiskReport {
    val mint = chain.mint
    val supplyRaw = chain.supply?.amountRaw ?: mint.supplyRaw
    val decimals = chain.supply?.decimals ?: mint.decimals
    val supplyUi = chain.supply?.uiAmountString?.takeIf { it.isNotBlank() }
        ?: formatSupply(supplyRaw, decimals)
    val findings = buildList {
        add(mintAuthorityFinding(mint.mintAuthority))
        add(freezeAuthorityFinding(mint.freezeAuthority))
        addAll(extensionFindings(mint))
        add(supplyFinding(mint, chain.supply, supplyUi))
        val concentration = concentrationFinding(supplyRaw, chain)
        add(concentration.finding)
        addAll(marketFindings(market, today))
    }
    val top10 = concentrationShare(supplyRaw, chain)
    val verdict = verdictOf(findings)
    val snapshot = (market as? MarketLookup.Listed)?.snapshot
    return RiskReport(
        mintAddress = mintAddress,
        verdict = verdict,
        headline = headline(verdict),
        summary = summary(verdict),
        findings = findings,
        decimals = decimals,
        supplyRaw = supplyRaw.toString(),
        supplyUi = supplyUi,
        top10ShareBps = top10,
        market = snapshot,
        marketState = when (market) {
            is MarketLookup.Listed -> "listed"
            MarketLookup.NotListed -> "not_listed"
            is MarketLookup.Unavailable -> "unavailable"
        },
        scannedAtEpochMs = scannedAtEpochMs,
    )
}

internal fun blockedReport(mintAddress: String, reason: String, scannedAtEpochMs: Long): RiskReport {
    return RiskReport(
        mintAddress = mintAddress,
        verdict = Verdict.Red,
        headline = headline(Verdict.Red),
        summary = reason,
        findings = listOf(
            Finding(
                id = "not_a_mint",
                title = "Not a token mint",
                severity = Severity.Danger,
                detail = reason,
            ),
        ),
        decimals = 0,
        supplyRaw = "0",
        supplyUi = "0",
        top10ShareBps = null,
        market = null,
        marketState = "skipped",
        scannedAtEpochMs = scannedAtEpochMs,
    )
}

private fun mintAuthorityFinding(authority: String?): Finding {
    return if (authority == null) {
        Finding(
            id = "mint_authority",
            title = "Mint authority",
            severity = Severity.Ok,
            detail = "Mint authority is revoked. No one can create more of this token.",
        )
    } else {
        Finding(
            id = "mint_authority",
            title = "Mint authority",
            severity = Severity.Danger,
            detail = "Mint authority is still set to ${shortenAddress(authority)}. That account can mint more tokens and dilute holders.",
        )
    }
}

private fun freezeAuthorityFinding(authority: String?): Finding {
    return if (authority == null) {
        Finding(
            id = "freeze_authority",
            title = "Freeze authority",
            severity = Severity.Ok,
            detail = "Freeze authority is revoked. The mint cannot freeze holder accounts.",
        )
    } else {
        Finding(
            id = "freeze_authority",
            title = "Freeze authority",
            severity = Severity.Caution,
            detail = "Freeze authority is still set to ${shortenAddress(authority)}. That account can freeze token accounts so the tokens cannot move. Some regulated assets keep this on purpose. On an unknown token it is a serious control.",
        )
    }
}

private fun extensionFindings(mint: MintFacts): List<Finding> {
    if (mint.program == TokenProgram.Legacy) {
        return listOf(
            Finding(
                id = "token_program",
                title = "Token program",
                severity = Severity.Ok,
                detail = "This is a classic SPL token mint. It does not use Token-2022 extensions.",
            ),
        )
    }
    val fee = mint.extensions.filterIsInstance<TokenExtension.TransferFee>().firstOrNull()
    val delegate = mint.extensions.filterIsInstance<TokenExtension.PermanentDelegate>().firstOrNull()
    val hook = mint.extensions.filterIsInstance<TokenExtension.TransferHook>().firstOrNull()
    val frozen = mint.extensions.filterIsInstance<TokenExtension.DefaultAccountState>().firstOrNull()
    val others = mint.extensions.filterIsInstance<TokenExtension.Other>()
    val findings = mutableListOf(
        transferFeeFinding(fee),
        permanentDelegateFinding(delegate),
        transferHookFinding(hook),
        defaultFrozenFinding(frozen),
    )
    if (others.isNotEmpty()) {
        findings += Finding(
            id = "other_extensions",
            title = "Other extensions",
            severity = Severity.Info,
            detail = "Other Token-2022 extensions on this mint: ${others.joinToString { it.name }}. This check does not score them.",
        )
    }
    return findings
}

private fun transferFeeFinding(fee: TokenExtension.TransferFee?): Finding {
    if (fee == null) {
        return Finding(
            id = "transfer_fee",
            title = "Transfer fee",
            severity = Severity.Ok,
            detail = "No transfer fee is configured.",
        )
    }
    val higher = maxOf(fee.olderBasisPoints, fee.newerBasisPoints).coerceAtLeast(0)
    val authority = fee.configAuthority
    val authorityNote = if (authority == null) {
        " The fee authority is revoked."
    } else {
        " ${shortenAddress(authority)} can change the fee."
    }
    return when {
        higher == 0 && authority == null -> Finding(
            id = "transfer_fee",
            title = "Transfer fee",
            severity = Severity.Ok,
            detail = "A transfer-fee extension is present, but the fee is 0% and nobody can turn it back on.",
        )
        higher == 0 -> Finding(
            id = "transfer_fee",
            title = "Transfer fee",
            severity = Severity.Caution,
            detail = "The transfer fee is 0% right now, but ${shortenAddress(authority!!)} can raise it later.",
        )
        higher >= RiskThresholds.FEE_DANGER_BPS -> Finding(
            id = "transfer_fee",
            title = "Transfer fee",
            severity = Severity.Danger,
            detail = "Transfers can take a fee of ${formatFeePercent(higher)}, which is high enough to trap a seller.$authorityNote",
        )
        else -> Finding(
            id = "transfer_fee",
            title = "Transfer fee",
            severity = Severity.Caution,
            detail = "Transfers can take a fee of ${formatFeePercent(higher)}.$authorityNote",
        )
    }
}

private fun permanentDelegateFinding(delegate: TokenExtension.PermanentDelegate?): Finding {
    val address = delegate?.delegate
    return if (address == null) {
        Finding(
            id = "permanent_delegate",
            title = "Permanent delegate",
            severity = Severity.Ok,
            detail = "No permanent delegate. A third party cannot pull tokens out of holder accounts.",
        )
    } else {
        Finding(
            id = "permanent_delegate",
            title = "Permanent delegate",
            severity = Severity.Danger,
            detail = "A permanent delegate is set to ${shortenAddress(address)}. That account can move tokens out of any holder without the holder's signature.",
        )
    }
}

private fun transferHookFinding(hook: TokenExtension.TransferHook?): Finding {
    val program = hook?.programId?.takeUnless { it == SYSTEM_PROGRAM }
    return if (program == null) {
        Finding(
            id = "transfer_hook",
            title = "Transfer hook",
            severity = Severity.Ok,
            detail = "No transfer hook program is set. Transfers are not routed through an extra program.",
        )
    } else {
        Finding(
            id = "transfer_hook",
            title = "Transfer hook",
            severity = Severity.Caution,
            detail = "A transfer hook calls ${shortenAddress(program)} on every transfer. That program can block or tax transfers.",
        )
    }
}

private fun defaultFrozenFinding(state: TokenExtension.DefaultAccountState?): Finding {
    val frozen = state?.accountState.equals("frozen", ignoreCase = true)
    return if (!frozen) {
        Finding(
            id = "default_frozen",
            title = "Default account state",
            severity = Severity.Ok,
            detail = "New token accounts are not frozen by default.",
        )
    } else {
        Finding(
            id = "default_frozen",
            title = "Default account state",
            severity = Severity.Danger,
            detail = "New token accounts start frozen. A buyer cannot move the tokens until someone thaws the account.",
        )
    }
}

private fun supplyFinding(mint: MintFacts, supply: SupplyFacts?, supplyUi: String): Finding {
    val decimals = supply?.decimals ?: mint.decimals
    val amount = supply?.amountRaw ?: mint.supplyRaw
    val notes = mutableListOf<String>()
    if (supply == null) {
        notes += "Supply was read from the mint account because getTokenSupply did not return."
    } else if (supply.amountRaw != mint.supplyRaw || supply.decimals != mint.decimals) {
        notes += "getTokenSupply and the mint account disagree. This report uses getTokenSupply."
    }
    val unusualDecimals = decimals !in 0..9
    val detail = buildString {
        append("Supply is $supplyUi tokens with $decimals decimals.")
        if (notes.isNotEmpty()) {
            append(" ")
            append(notes.joinToString(" "))
        }
        if (unusualDecimals && amount.signum() > 0) {
            append(" That decimal count is unusual and can make balances look wrong in a wallet.")
        }
    }
    val severity = when {
        amount.signum() == 0 -> Severity.Caution
        unusualDecimals -> Severity.Caution
        supply != null && (supply.amountRaw != mint.supplyRaw || supply.decimals != mint.decimals) -> Severity.Caution
        else -> Severity.Info
    }
    val zeroDetail = if (amount.signum() == 0) {
        "Supply is zero. There is nothing to buy. $detail"
    } else {
        detail
    }
    return Finding(
        id = "supply",
        title = "Supply and decimals",
        severity = severity,
        detail = zeroDetail,
    )
}

private data class Concentration(val finding: Finding, val bps: Int?)

private fun concentrationFinding(supplyRaw: BigInteger, chain: ChainSnapshot): Concentration {
    if (chain.holdersUnavailable) {
        return Concentration(
            Finding(
                id = "holder_concentration",
                title = "Holder concentration",
                severity = Severity.Caution,
                detail = "The largest holder accounts could not be loaded, so concentration is unknown.",
            ),
            null,
        )
    }
    if (supplyRaw.signum() <= 0) {
        return Concentration(
            Finding(
                id = "holder_concentration",
                title = "Holder concentration",
                severity = Severity.Info,
                detail = "Holder concentration was skipped because supply is zero.",
            ),
            null,
        )
    }
    val top = chain.holders.sortedByDescending { it.amountRaw }.take(10)
    if (top.isEmpty()) {
        return Concentration(
            Finding(
                id = "holder_concentration",
                title = "Holder concentration",
                severity = Severity.Caution,
                detail = "The RPC returned no holder accounts, so concentration is unknown.",
            ),
            null,
        )
    }
    val sum = top.fold(BigInteger.ZERO) { acc, holder -> acc + holder.amountRaw }
    if (sum > supplyRaw) {
        return Concentration(
            Finding(
                id = "holder_concentration",
                title = "Holder concentration",
                severity = Severity.Caution,
                detail = "The largest accounts add up to more than the reported supply. That can happen when the two reads land on different slots, so concentration is not trusted here.",
            ),
            null,
        )
    }
    val bps = sum.multiply(BigInteger.valueOf(10_000)).divide(supplyRaw).toInt()
    val countLabel = if (top.size == 1) "The largest account holds" else "The ${top.size} largest accounts hold"
    val share = formatPercentFromBps(bps)
    val pools = " Pools and program accounts are included, so this is a hint, not a list of people."
    val finding = when {
        bps >= RiskThresholds.CONCENTRATION_DANGER_BPS -> Finding(
            id = "holder_concentration",
            title = "Holder concentration",
            severity = Severity.Danger,
            detail = "$countLabel $share of supply. Most of the tokens sit in a handful of accounts, which can dump the price.$pools",
        )
        bps >= RiskThresholds.CONCENTRATION_CAUTION_BPS -> Finding(
            id = "holder_concentration",
            title = "Holder concentration",
            severity = Severity.Caution,
            detail = "$countLabel $share of supply. A few accounts can move the price.$pools",
        )
        else -> Finding(
            id = "holder_concentration",
            title = "Holder concentration",
            severity = Severity.Ok,
            detail = "$countLabel $share of supply.$pools",
        )
    }
    return Concentration(finding, bps)
}

private fun concentrationShare(supplyRaw: BigInteger, chain: ChainSnapshot): Int? {
    if (chain.holdersUnavailable || supplyRaw.signum() <= 0) return null
    val top = chain.holders.sortedByDescending { it.amountRaw }.take(10)
    if (top.isEmpty()) return null
    val sum = top.fold(BigInteger.ZERO) { acc, holder -> acc + holder.amountRaw }
    if (sum > supplyRaw) return null
    return sum.multiply(BigInteger.valueOf(10_000)).divide(supplyRaw).toInt()
}

private fun marketFindings(market: MarketLookup, today: LocalDate): List<Finding> {
    return when (market) {
        MarketLookup.NotListed -> listOf(
            Finding(
                id = "market_listing",
                title = "Listing",
                severity = Severity.Caution,
                detail = "CoinGecko has no listing for this mint. There is no public price, market cap, or volume here to compare against.",
            ),
        )
        is MarketLookup.Unavailable -> listOf(
            Finding(
                id = "market_listing",
                title = "Listing",
                severity = Severity.Caution,
                detail = "CoinGecko could not be checked (${market.reason}). The on-chain checks above still stand.",
            ),
        )
        is MarketLookup.Listed -> listedFindings(market.snapshot, today)
    }
}

private fun listedFindings(snapshot: MarketSnapshot, today: LocalDate): List<Finding> {
    val symbol = snapshot.symbol.ifBlank { snapshot.id }
    val findings = mutableListOf(
        Finding(
            id = "market_listing",
            title = "Listing",
            severity = Severity.Ok,
            detail = "Listed on CoinGecko as ${snapshot.name} ($symbol).",
        ),
    )
    findings += if (snapshot.priceUsd == null) {
        Finding(
            id = "price",
            title = "Price",
            severity = Severity.Info,
            detail = "CoinGecko did not return a last price.",
        )
    } else {
        Finding(
            id = "price",
            title = "Price",
            severity = Severity.Info,
            detail = "Last price on CoinGecko is ${formatUsd(snapshot.priceUsd)}.",
        )
    }
    findings += liquidityFindings(snapshot)
    findings += ageFinding(snapshot.genesisDate, today)
    return findings
}

private fun liquidityFindings(snapshot: MarketSnapshot): List<Finding> {
    val volume = snapshot.volume24hUsd
    val cap = snapshot.marketCapUsd
    val markets = if (snapshot.tickerCount > 0) {
        " CoinGecko returned ${snapshot.tickerCount} market tickers in this response."
    } else {
        ""
    }
    val findings = mutableListOf<Finding>()
    when {
        volume == null && cap == null -> findings += Finding(
            id = "liquidity",
            title = "Liquidity",
            severity = Severity.Caution,
            detail = "CoinGecko did not return a market cap or 24h volume.$markets",
        )
        volume == null -> findings += Finding(
            id = "liquidity",
            title = "Liquidity",
            severity = Severity.Caution,
            detail = "24h volume was not provided. Market cap is ${formatUsd(cap!!)}.$markets",
        )
        volume < RiskThresholds.THIN_VOLUME_USD -> findings += Finding(
            id = "liquidity",
            title = "Liquidity",
            severity = Severity.Caution,
            detail = "24h volume is ${formatUsd(volume)}, under \$5,000. A small trade can move the price.$markets",
        )
        else -> {
            val capText = if (cap != null && cap >= RiskThresholds.THIN_MARKET_CAP_USD) {
                " Market cap is ${formatUsd(cap)}."
            } else {
                ""
            }
            findings += Finding(
                id = "liquidity",
                title = "Liquidity",
                severity = Severity.Ok,
                detail = "24h volume is ${formatUsd(volume)}.$capText$markets",
            )
        }
    }
    if (cap != null && cap < RiskThresholds.THIN_MARKET_CAP_USD && volume != null) {
        findings += Finding(
            id = "market_cap",
            title = "Market cap",
            severity = Severity.Caution,
            detail = "Market cap is ${formatUsd(cap)}, under \$25,000.",
        )
    }
    return findings
}

private fun ageFinding(genesisDate: String?, today: LocalDate): Finding {
    if (genesisDate == null) {
        return Finding(
            id = "token_age",
            title = "Age",
            severity = Severity.Info,
            detail = "CoinGecko did not publish a genesis date, so age is unknown.",
        )
    }
    val date = try {
        LocalDate.parse(genesisDate)
    } catch (_: DateTimeParseException) {
        return Finding(
            id = "token_age",
            title = "Age",
            severity = Severity.Info,
            detail = "CoinGecko did not publish a genesis date, so age is unknown.",
        )
    }
    val days = ChronoUnit.DAYS.between(date, today).toInt()
    return when {
        days < 0 -> Finding(
            id = "token_age",
            title = "Age",
            severity = Severity.Caution,
            detail = "The recorded genesis date $genesisDate is in the future.",
        )
        days < RiskThresholds.VERY_YOUNG_DAYS -> Finding(
            id = "token_age",
            title = "Age",
            severity = Severity.Caution,
            detail = "The recorded genesis date is $genesisDate, $days days ago. Brand-new mints are where a lot of rugs show up.",
        )
        days < RiskThresholds.YOUNG_DAYS -> Finding(
            id = "token_age",
            title = "Age",
            severity = Severity.Caution,
            detail = "The recorded genesis date is $genesisDate, $days days ago.",
        )
        else -> Finding(
            id = "token_age",
            title = "Age",
            severity = Severity.Ok,
            detail = "The recorded genesis date is $genesisDate, $days days ago.",
        )
    }
}

private fun verdictOf(findings: List<Finding>): Verdict = when {
    findings.any { it.severity == Severity.Danger } -> Verdict.Red
    findings.any { it.severity == Severity.Caution } -> Verdict.Yellow
    else -> Verdict.Green
}

private fun headline(verdict: Verdict): String = when (verdict) {
    Verdict.Green -> "Lower risk"
    Verdict.Yellow -> "Caution"
    Verdict.Red -> "High risk"
}

private fun summary(verdict: Verdict): String = when (verdict) {
    Verdict.Red -> "At least one check found a control that can mint, seize, freeze new buyers out, or concentrate the supply. Read the findings before you buy."
    Verdict.Yellow -> "No automatic deal-breaker showed up, but at least one check is uncomfortable or incomplete."
    Verdict.Green -> "These checks did not find a mint authority, a freeze authority, a hostile Token-2022 control, or a heavily concentrated top 10. That is not a promise the token is safe or fairly priced."
}
