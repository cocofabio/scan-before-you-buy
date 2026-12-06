package com.scanbeforeyoubuy.domain

import com.scanbeforeyoubuy.fixture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.time.LocalDate

class ReviewFixesTest {
    private val today = LocalDate.of(2026, 6, 1)
    private val wallet = "BsQ9kujedHdXDwEhHNsfr8JeqrRxyFfRQsMicocLaUN2"

    @Test
    fun generatedEd25519KeyIsOnCurveAndAnOverflowKeyIsNot() {
        val publicKey = KeyPairGenerator.getInstance("Ed25519").generateKeyPair().public
        val spki = publicKey.encoded
        val encoded = spki.copyOfRange(spki.size - 32, spki.size)
        assertTrue(Ed25519.isOnCurve(encoded))
        val offCurve = ByteArray(32) { 0xff.toByte() }
        offCurve[31] = 0x7f
        assertFalse(Ed25519.isOnCurve(offCurve))
        assertEquals(null, holderExcludeReason(wallet))
        assertEquals("burn address", holderExcludeReason(INCINERATOR))
        assertEquals("AMM program", holderExcludeReason(AMM_PROGRAMS.first()))
    }

    @Test
    fun refusedHolderLookupDoesNotSayCouldNotBeLoaded() {
        val report = score(baseChain().copy(holdersUnavailable = true, holdersRefused = true), MarketLookup.NotListed)
        val finding = report.findings.single { it.id == "holder_concentration" }
        assertEquals(Severity.Caution, finding.severity)
        assertTrue(finding.detail.contains("refused getTokenLargestAccounts"))
        assertFalse(finding.detail.contains("could not be loaded"))
    }

    @Test
    fun poolDominatedTopTenIsNotDangerOnceThePoolIsExcluded() {
        val pool = HolderAccount("PoolAcct111111111111111111111111111111111", BigInteger("900000000000"), excluded = true)
        val person = HolderAccount(wallet, BigInteger("20000000000"), tokenOwner = wallet, excluded = false)
        val chain = baseChain().copy(holders = listOf(pool, person), ownersResolved = true)
        val report = score(chain, listed())
        val concentration = report.findings.single { it.id == "holder_concentration" }
        assertEquals(Severity.Ok, concentration.severity)
        assertEquals(200, report.top10ShareBps)
        val note = report.findings.single { it.id == "holder_exclusions" }
        assertTrue(note.detail.contains("pool, vault, or burn"))
        assertFalse(report.findings.any { it.id == "holder_concentration" && it.severity == Severity.Danger })
    }

    @Test
    fun unresolvedOwnersCapConcentrationAtCaution() {
        val whale = HolderAccount("Whale11111111111111111111111111111111111111", BigInteger("900000000000"))
        val chain = baseChain().copy(holders = listOf(whale), ownersResolved = false)
        val finding = score(chain, listed()).findings.single { it.id == "holder_concentration" }
        assertEquals(Severity.Caution, finding.severity)
        assertTrue(finding.detail.contains("capped at caution"))
    }

    @Test
    fun activeFeeUsesTheEpochAndATinyCapIsNotDanger() {
        val scaryButCapped = feeMint(
            olderBps = 0,
            newerBps = 5_000,
            olderEpoch = 100,
            newerEpoch = 100,
            maximumFee = BigInteger.ONE,
        )
        val capped = score(baseChain().copy(mint = scaryButCapped, currentEpoch = 200), listed())
        val cappedFee = capped.findings.single { it.id == "transfer_fee" }
        assertEquals(Severity.Caution, cappedFee.severity)
        assertTrue(cappedFee.detail.contains("tiny maximum"))

        val scheduledMint = feeMint(
            olderBps = 0,
            newerBps = 2_000,
            olderEpoch = 100,
            newerEpoch = 900,
            maximumFee = null,
        )
        val scheduled = score(baseChain().copy(mint = scheduledMint, currentEpoch = 200), listed())
            .findings.single { it.id == "transfer_fee" }
        assertEquals(Severity.Caution, scheduled.severity)
        assertTrue(scheduled.detail.contains("scheduled for epoch 900"))
        assertFalse(scheduled.detail.contains("trap a seller"))
    }

    @Test
    fun pyusdExtensionsMatchTheRecordedMint() {
        val mint = (parseMintAccount(fixture("fixtures/pyusd_account_info.json")) as MintAccountRead.Mint).facts
        assertTrue(mint.extensions.any { it is TokenExtension.MintCloseAuthority })
        assertTrue(mint.extensions.any { it is TokenExtension.PermanentDelegate })
        assertTrue(mint.extensions.any { it is TokenExtension.Confidential })
        assertTrue(mint.extensions.any { it is TokenExtension.TransferFee })
        val report = score(
            baseChain().copy(mint = mint, currentEpoch = 700),
            MarketLookup.Listed(
                (parseMarketCoin(fixture("fixtures/coingecko_listed.json")) as ParseResult.Ok).value.copy(
                    id = "paypal-usd",
                    name = "PayPal USD",
                    symbol = "PYUSD",
                    stablecoin = true,
                ),
            ),
        )
        assertEquals(Severity.Danger, report.findings.single { it.id == "permanent_delegate" }.severity)
        assertEquals(Severity.Caution, report.findings.single { it.id == "mint_close_authority" }.severity)
        assertEquals(Severity.Info, report.findings.single { it.id == "confidential_transfer" }.severity)
        assertTrue(report.findings.any { it.id == "issuer_controlled" })
        assertEquals(Verdict.Red, report.verdict)
    }

    @Test
    fun nonTransferableIsDangerAndPausableIsCaution() {
        val extensions = listOf(
            TokenExtension.NonTransferable,
            TokenExtension.Pausable("Pause111111111111111111111111111111111111"),
            TokenExtension.ScaledUiAmount(null, "2"),
        )
        val mint = baseChain().mint.copy(program = TokenProgram.Token2022, extensions = extensions)
        val findings = score(baseChain().copy(mint = mint), listed()).findings
        assertEquals(Severity.Danger, findings.single { it.id == "non_transferable" }.severity)
        assertEquals(Severity.Caution, findings.single { it.id == "pausable" }.severity)
        assertEquals(Severity.Caution, findings.single { it.id == "scaled_ui_amount" }.severity)
    }

    @Test
    fun mismatchedListingIsCautionAndDoesNotUseThatMarketsPrice() {
        val report = score(baseChain(), MarketLookup.Mismatch("So11111111111111111111111111111111111111112"))
        val listing = report.findings.single { it.id == "market_listing" }
        assertEquals(Severity.Caution, listing.severity)
        assertTrue(listing.detail.contains("listing doesn't match this mint"))
        assertTrue(report.findings.none { it.id == "price" })
        assertEquals(Verdict.Yellow, report.verdict)
    }

    @Test
    fun stablecoinExplanationDoesNotClearAMintAuthority() {
        val controlled = baseChain().mint.copy(mintAuthority = "Issuer11111111111111111111111111111111111")
        val report = score(baseChain().copy(mint = controlled), listed())
        assertEquals(Verdict.Red, report.verdict)
        assertTrue(report.findings.single { it.id == "issuer_controlled" }.detail.contains("regulated"))
    }

    @Test
    fun tooManyHoldersIsInfoAndDoesNotChangeACleanVerdict() {
        val report = score(baseChain().copy(holdersTooMany = true), listed())
        val finding = report.findings.single { it.id == "holder_concentration" }
        assertEquals(Severity.Info, finding.severity)
        assertEquals("Too many holders to rank with this RPC.", finding.detail)
        assertEquals(Verdict.Green, report.verdict)
        assertEquals(null, report.top10ShareBps)
    }

    @Test
    fun proxyRpcIsTheDefaultOnlyWhenARealProxyIsSet() {
        val publicRpc = "https://api.mainnet-beta.solana.com"
        assertEquals(
            "https://scan.example.workers.dev/v1/rpc",
            defaultRpcUrl("https://scan.example.workers.dev/", publicRpc),
        )
        assertEquals(publicRpc, defaultRpcUrl("https://proxy.example.invalid", publicRpc))
    }

    @Test
    fun marketFailureTextDropsHostnames() {
        val fallback = MARKET_PROXY_UNREACHABLE
        assertEquals(fallback, publicFailureMessage("Unable to resolve host \"proxy.example.invalid\"", fallback))
        assertEquals("The market proxy rate limit was hit.", publicFailureMessage("The market proxy rate limit was hit.", fallback))
    }

    private fun score(chain: ChainSnapshot, market: MarketLookup) =
        score("Mint111111111111111111111111111111111111111", chain, market, today, 1L)

    private fun listed(): MarketLookup {
        val coin = (parseMarketCoin(fixture("fixtures/coingecko_listed.json")) as ParseResult.Ok).value
        return MarketLookup.Listed(coin)
    }

    private fun baseChain(): ChainSnapshot {
        val mint = (parseMintAccount(fixture("fixtures/mint_revoked.json")) as MintAccountRead.Mint).facts
        val supply = (parseTokenSupply(fixture("fixtures/supply_revoked.json")) as ParseResult.Ok).value
        return ChainSnapshot(mint, supply, emptyList(), holdersUnavailable = false)
    }

    private fun feeMint(
        olderBps: Int,
        newerBps: Int,
        olderEpoch: Long,
        newerEpoch: Long,
        maximumFee: BigInteger?,
    ): MintFacts {
        val base = baseChain().mint
        return base.copy(
            program = TokenProgram.Token2022,
            extensions = listOf(
                TokenExtension.TransferFee(
                    olderBasisPoints = olderBps,
                    newerBasisPoints = newerBps,
                    configAuthority = null,
                    withdrawAuthority = null,
                    olderEpoch = olderEpoch,
                    newerEpoch = newerEpoch,
                    olderMaximumFee = maximumFee,
                    newerMaximumFee = maximumFee,
                ),
            ),
        )
    }

}
