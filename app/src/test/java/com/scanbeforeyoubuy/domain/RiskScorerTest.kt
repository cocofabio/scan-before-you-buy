package com.scanbeforeyoubuy.domain

import com.scanbeforeyoubuy.fixture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigInteger
import java.time.LocalDate

class RiskScorerTest {
    private val today = LocalDate.of(2026, 6, 1)
    private val now = 1_700_000_000_000L

    @Test
    fun cleanListedMintIsGreen() {
        val report = report(revokedChain(), listedMarket(), "Mint111111111111111111111111111111111111111")
        assertEquals(Verdict.Green, report.verdict)
        assertEquals("Lower risk", report.headline)
        assertEquals(NOT_FINANCIAL_ADVICE, report.advice)
        assertEquals(3_000, report.top10ShareBps)
        assertTrue(report.findings.none { it.severity == Severity.Danger || it.severity == Severity.Caution })
        assertTrue(report.summary.contains("not a promise"))
    }

    @Test
    fun mintAuthorityForcesRedEvenWhenEverythingElseIsClean() {
        val chain = revokedChain().let { snapshot ->
            snapshot.copy(mint = snapshot.mint.copy(mintAuthority = "Minter111111111111111111111111111111111111"))
        }
        val report = report(chain, listedMarket(), "Mint111111111111111111111111111111111111111")
        assertEquals(Verdict.Red, report.verdict)
        val finding = report.findings.single { it.id == "mint_authority" }
        assertEquals(Severity.Danger, finding.severity)
        assertTrue(finding.detail.contains("dilute"))
    }

    @Test
    fun freezeAuthorityAloneIsYellow() {
        val chain = revokedChain().let { snapshot ->
            snapshot.copy(mint = snapshot.mint.copy(freezeAuthority = "Freeze1111111111111111111111111111111111111"))
        }
        val report = report(chain, listedMarket(), "Mint111111111111111111111111111111111111111")
        assertEquals(Verdict.Yellow, report.verdict)
        assertEquals(Severity.Caution, report.findings.single { it.id == "freeze_authority" }.severity)
    }

    @Test
    fun infoFindingsDoNotChangeAGreenVerdict() {
        val report = report(revokedChain(), listedMarket(), "Mint111111111111111111111111111111111111111")
        assertTrue(report.findings.any { it.severity == Severity.Info })
        assertEquals(Verdict.Green, report.verdict)
    }

    @Test
    fun highTransferFeePermanentDelegateHookAndFrozenAreRed() {
        val mint = (parseMintAccount(fixture("fixtures/token2022_hostile.json")) as MintAccountRead.Mint).facts
        val chain = ChainSnapshot(
            mint = mint,
            supply = SupplyFacts(BigInteger("1000000000"), 9, "1"),
            holders = listOf(HolderAccount("a", BigInteger("100000000"))),
            holdersUnavailable = false,
            currentEpoch = 800,
        )
        val report = report(chain, MarketLookup.NotListed, "HostileMint111111111111111111111111111111111")
        assertEquals(Verdict.Red, report.verdict)
        assertEquals(Severity.Danger, report.findings.single { it.id == "transfer_fee" }.severity)
        assertTrue(report.findings.single { it.id == "transfer_fee" }.detail.contains("15%"))
        assertEquals(Severity.Danger, report.findings.single { it.id == "permanent_delegate" }.severity)
        assertEquals(Severity.Caution, report.findings.single { it.id == "transfer_hook" }.severity)
        assertEquals(Severity.Danger, report.findings.single { it.id == "default_frozen" }.severity)
        assertEquals(Severity.Info, report.findings.single { it.id == "other_extensions" }.severity)
    }

    @Test
    fun zeroFeeWithAuthorityIsCautionAndRevokedFeeIsOk() {
        val open = feeChain(basisPoints = 0, authority = "FeeAuth111111111111111111111111111111111111")
        val closed = feeChain(basisPoints = 0, authority = null)
        assertEquals(Severity.Caution, report(open, listedMarket(), MINT).findings.single { it.id == "transfer_fee" }.severity)
        assertEquals(Severity.Ok, report(closed, listedMarket(), MINT).findings.single { it.id == "transfer_fee" }.severity)
    }

    @Test
    fun modestFeeIsCaution() {
        val report = report(feeChain(250, null), listedMarket(), MINT)
        val finding = report.findings.single { it.id == "transfer_fee" }
        assertEquals(Severity.Caution, finding.severity)
        assertTrue(finding.detail.contains("2.50%"))
        assertTrue(finding.detail.contains("revoked"))
    }

    @Test
    fun nullTransferHookProgramIsOk() {
        val chain = token2022(listOf(TokenExtension.TransferHook("auth", null)))
        val finding = report(chain, listedMarket(), MINT).findings.single { it.id == "transfer_hook" }
        assertEquals(Severity.Ok, finding.severity)
    }

    @Test
    fun systemProgramHookIsOk() {
        val chain = token2022(listOf(TokenExtension.TransferHook(null, SYSTEM_PROGRAM)))
        assertEquals(Severity.Ok, report(chain, listedMarket(), MINT).findings.single { it.id == "transfer_hook" }.severity)
    }

    @Test
    fun concentrationBands() {
        assertEquals(Severity.Ok, concentration(3_000))
        assertEquals(Severity.Caution, concentration(4_000))
        assertEquals(Severity.Caution, concentration(6_999))
        assertEquals(Severity.Danger, concentration(7_000))
        assertEquals(Severity.Danger, concentration(9_100))
    }

    @Test
    fun missingHoldersAreCautionNotGreen() {
        val chain = revokedChain().copy(holders = emptyList(), holdersUnavailable = true)
        val report = report(chain, listedMarket(), MINT)
        assertEquals(Verdict.Yellow, report.verdict)
        assertEquals(Severity.Caution, report.findings.single { it.id == "holder_concentration" }.severity)
    }

    @Test
    fun unlistedAndUnavailableMarketsAreCaution() {
        val chain = revokedChain()
        assertEquals(Verdict.Yellow, report(chain, MarketLookup.NotListed, MINT).verdict)
        assertEquals(
            Verdict.Yellow,
            report(chain, MarketLookup.Unavailable("timed out"), MINT).verdict,
        )
        assertTrue(report(chain, MarketLookup.Unavailable("timed out"), MINT).summary.contains("uncomfortable"))
    }

    @Test
    fun youngAndThinMarketsAreCaution() {
        val young = listedMarket().let { listed ->
            val snap = (listed as MarketLookup.Listed).snapshot.copy(
                genesisDate = "2026-05-20",
                volume24hUsd = 100.0,
                marketCapUsd = 1_000.0,
            )
            MarketLookup.Listed(snap)
        }
        val report = report(revokedChain(), young, MINT)
        assertEquals(Verdict.Yellow, report.verdict)
        assertEquals(Severity.Caution, report.findings.single { it.id == "token_age" }.severity)
        assertEquals(Severity.Caution, report.findings.single { it.id == "liquidity" }.severity)
        assertEquals(Severity.Caution, report.findings.single { it.id == "market_cap" }.severity)
    }

    @Test
    fun zeroSupplyIsCaution() {
        val chain = revokedChain().let { snapshot ->
            snapshot.copy(
                mint = snapshot.mint.copy(supplyRaw = BigInteger.ZERO),
                supply = SupplyFacts(BigInteger.ZERO, 6, "0"),
                holders = emptyList(),
            )
        }
        val finding = report(chain, listedMarket(), MINT).findings.single { it.id == "supply" }
        assertEquals(Severity.Caution, finding.severity)
        assertTrue(finding.detail.contains("nothing to buy"))
    }

    @Test
    fun blockedReportIsRedAndSaysItIsNotAMint() {
        val report = blockedReport(MINT, "No account exists at this address.", now)
        assertEquals(Verdict.Red, report.verdict)
        assertEquals("not_a_mint", report.findings.single().id)
        assertFalse(report.advice.isBlank())
    }

    private fun concentration(bps: Int): Severity {
        val supply = BigInteger.valueOf(10_000)
        val amount = BigInteger.valueOf(bps.toLong())
        val chain = revokedChain().copy(
            mint = revokedMint().copy(supplyRaw = supply),
            supply = SupplyFacts(supply, 0, supply.toString()),
            holders = listOf(HolderAccount("holder", amount)),
        )
        return report(chain, listedMarket(), MINT).findings.single { it.id == "holder_concentration" }.severity
    }

    private fun report(chain: ChainSnapshot, market: MarketLookup, mint: String) =
        score(mint, chain, market, today, now)

    private fun revokedChain(): ChainSnapshot {
        val mint = (parseMintAccount(fixture("fixtures/mint_revoked.json")) as MintAccountRead.Mint).facts
        val supply = (parseTokenSupply(fixture("fixtures/supply_revoked.json")) as ParseResult.Ok).value
        val holders = (parseLargestAccounts(fixture("fixtures/holders_dispersed.json")) as ParseResult.Ok).value
        return ChainSnapshot(mint, supply, holders, holdersUnavailable = false)
    }

    private fun listedMarket(): MarketLookup {
        val coin = (parseMarketCoin(fixture("fixtures/coingecko_listed.json")) as ParseResult.Ok).value
        return MarketLookup.Listed(coin)
    }

    private fun revokedMint() = (parseMintAccount(fixture("fixtures/mint_revoked.json")) as MintAccountRead.Mint).facts

    private fun feeChain(basisPoints: Int, authority: String?): ChainSnapshot {
        return token2022(
            listOf(
                TokenExtension.TransferFee(
                    olderBasisPoints = basisPoints,
                    newerBasisPoints = basisPoints,
                    configAuthority = authority,
                    withdrawAuthority = null,
                ),
            ),
        )
    }

    private fun token2022(extensions: List<TokenExtension>): ChainSnapshot {
        val base = revokedChain()
        return base.copy(
            mint = base.mint.copy(program = TokenProgram.Token2022, extensions = extensions),
        )
    }

    private companion object {
        const val MINT = "Mint111111111111111111111111111111111111111"
    }
}
