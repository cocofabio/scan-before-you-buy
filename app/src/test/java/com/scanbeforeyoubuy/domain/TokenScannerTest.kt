package com.scanbeforeyoubuy.domain

import com.scanbeforeyoubuy.fixture
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class TokenScannerTest {
    private val usdc = "EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v"

    @Test
    fun rejectsGarbageBeforeAnyNetworkCall() = runBlocking {
        var called = false
        val scanner = TokenScanner(
            rpc = object : RpcApi {
                override suspend fun accountInfo(mint: String): String { called = true; return "" }
                override suspend fun tokenSupply(mint: String): String = ""
                override suspend fun largestAccounts(mint: String): String = ""
                override suspend fun multipleAccounts(addresses: List<String>): String = ""
                override suspend fun epochInfo(): String = ""
            },
            market = lookup { MarketLookup.NotListed },
        )
        val outcome = scanner.scan("hello")
        assertTrue(outcome is ScanOutcome.Invalid)
        assertTrue(!called)
    }

    @Test
    fun recordedCleanFixturesProduceAGreenReport() = runBlocking {
        val scanner = TokenScanner(
            rpc = FixtureRpc(
                account = fixture("fixtures/mint_revoked.json"),
                supply = fixture("fixtures/supply_revoked.json"),
                holders = fixture("fixtures/holders_dispersed.json"),
            ),
            market = lookup {
                MarketLookup.Listed(
                    (parseMarketCoin(fixture("fixtures/coingecko_listed.json")) as ParseResult.Ok).value,
                )
            },
        )
        val outcome = scanner.scan(usdc, today = LocalDate.of(2026, 6, 1), nowEpochMs = 10L)
        val report = (outcome as ScanOutcome.Report).report
        assertEquals(Verdict.Green, report.verdict)
        assertEquals(usdc, report.mintAddress)
        assertEquals("1000000", report.supplyUi)
    }

    @Test
    fun recordedUsdcAuthoritiesAreRed() = runBlocking {
        val scanner = TokenScanner(
            rpc = FixtureRpc(
                account = fixture("fixtures/usdc_account_info.json"),
                supply = fixture("fixtures/usdc_supply.json"),
                holders = fixture("fixtures/holders_dispersed.json"),
            ),
            market = lookup { MarketLookup.NotListed },
        )
        val report = (scanner.scan(usdc) as ScanOutcome.Report).report
        assertEquals(Verdict.Red, report.verdict)
        assertTrue(report.findings.any { it.id == "mint_authority" && it.severity == Severity.Danger })
    }

    @Test
    fun missingAccountIsARedReportNotATransportFailure() = runBlocking {
        val scanner = TokenScanner(
            rpc = FixtureRpc(fixture("fixtures/mint_missing.json"), "{}", "{}"),
            market = lookup { error("market should not be required") },
        )
        val report = (scanner.scan(usdc) as ScanOutcome.Report).report
        assertEquals(Verdict.Red, report.verdict)
        assertEquals("not_a_mint", report.findings.single().id)
    }

    @Test
    fun rpcErrorBodyIsAFailureNotARedReport() = runBlocking {
        var marketCalled = false
        val scanner = TokenScanner(
            rpc = FixtureRpc(fixture("fixtures/rpc_error.json"), "{}", "{}"),
            market = lookup {
                marketCalled = true
                MarketLookup.NotListed
            },
        )
        val outcome = scanner.scan(usdc)
        assertTrue(outcome is ScanOutcome.Failed)
        assertTrue((outcome as ScanOutcome.Failed).message.contains("Invalid param"))
        assertTrue(!marketCalled)
    }

    @Test
    fun unparsedAccountDataIsAFailureNotARedReport() = runBlocking {
        val body = """
            {"jsonrpc":"2.0","result":{"context":{"slot":1},"value":{"data":["","base64"],"executable":false,"lamports":1,"owner":"$LEGACY_TOKEN_PROGRAM","rentEpoch":0,"space":82}},"id":1}
        """.trimIndent()
        val scanner = TokenScanner(
            rpc = FixtureRpc(body, "{}", "{}"),
            market = lookup { MarketLookup.NotListed },
        )
        val outcome = scanner.scan(usdc)
        assertTrue(outcome is ScanOutcome.Failed)
        assertTrue((outcome as ScanOutcome.Failed).message.contains("parsed"))
    }

    @Test
    fun rpcTransportFailureDoesNotInventAVerdict() = runBlocking {
        val scanner = TokenScanner(
            rpc = object : RpcApi {
                override suspend fun accountInfo(mint: String): String = throw IllegalStateException("connection reset")
                override suspend fun tokenSupply(mint: String): String = ""
                override suspend fun largestAccounts(mint: String): String = ""
                override suspend fun multipleAccounts(addresses: List<String>): String = ""
                override suspend fun epochInfo(): String = ""
            },
            market = lookup { MarketLookup.NotListed },
        )
        val outcome = scanner.scan(usdc)
        assertTrue(outcome is ScanOutcome.Failed)
        assertTrue((outcome as ScanOutcome.Failed).message.contains("connection reset"))
    }

    @Test
    fun marketFailureStillReturnsTheOnChainReport() = runBlocking {
        val scanner = TokenScanner(
            rpc = FixtureRpc(
                fixture("fixtures/mint_revoked.json"),
                fixture("fixtures/supply_revoked.json"),
                fixture("fixtures/holders_dispersed.json"),
            ),
            market = lookup { throw IllegalStateException("proxy down") },
        )
        val report = (
            scanner.scan(usdc, today = LocalDate.of(2026, 6, 1), nowEpochMs = 10L) as ScanOutcome.Report
            ).report
        assertEquals(Verdict.Yellow, report.verdict)
        assertEquals("unavailable", report.marketState)
        assertTrue(report.findings.single { it.id == "market_listing" }.detail.contains("proxy down"))
    }

    @Test
    fun retriesAnOverloadedHolderIndexThenCachesIt() = runBlocking {
        var calls = 0
        val sleeps = mutableListOf<Long>()
        var clock = 10_000L
        val scanner = TokenScanner(
            rpc = countingHolders(
                onLargest = {
                    calls += 1
                    if (calls <= 2) {
                        """{"jsonrpc":"2.0","error":{"code":-32005,"message":"account index service overloaded, please try again"},"id":1}"""
                    } else {
                        fixture("fixtures/holders_dispersed.json")
                    }
                },
            ),
            market = lookup { MarketLookup.NotListed },
            sleep = { sleeps += it },
            nowMs = { clock },
        )
        val first = scanner.scan(usdc) as ScanOutcome.Report
        assertEquals(listOf(400L, 1_200L), sleeps)
        assertEquals(3, calls)
        assertFalse(first.report.findings.single { it.id == "holder_concentration" }.detail.contains("could not be loaded"))
        clock += 30_000
        scanner.scan(usdc)
        assertEquals(3, calls)
        clock += 31_000
        scanner.scan(usdc)
        assertEquals(4, calls)
    }

    @Test
    fun retriesHttp502OnHoldersOnceBeforeSucceeding() = runBlocking {
        var calls = 0
        val sleeps = mutableListOf<Long>()
        val scanner = TokenScanner(
            rpc = countingHolders(
                onLargest = {
                    calls += 1
                    if (calls == 1) throw RpcException("The RPC returned HTTP 502.")
                    fixture("fixtures/holders_dispersed.json")
                },
            ),
            market = lookup { MarketLookup.NotListed },
            sleep = { sleeps += it },
        )
        scanner.scan(usdc)
        assertEquals(2, calls)
        assertEquals(listOf(400L), sleeps)
    }

    @Test
    fun aFailedHolderLookupIsNotCached() = runBlocking {
        var calls = 0
        val scanner = TokenScanner(
            rpc = countingHolders(
                onLargest = {
                    calls += 1
                    throw RpcException("The RPC returned HTTP 503.")
                },
            ),
            market = lookup { MarketLookup.NotListed },
            sleep = {},
        )
        scanner.scan(usdc)
        val afterFailure = calls
        scanner.scan(usdc)
        assertTrue(calls > afterFailure)
    }

    @Test
    fun holderCacheIsScopedToTheRpcEndpoint() = runBlocking {
        var calls = 0
        var endpoint = "https://rpc.example/one"
        val scanner = TokenScanner(
            rpc = object : RpcApi by countingHolders(
                onLargest = {
                    calls += 1
                    fixture("fixtures/holders_dispersed.json")
                },
            ) {
                override suspend fun endpointKey(): String = endpoint
            },
            market = lookup { MarketLookup.NotListed },
            sleep = {},
        )
        scanner.scan(usdc)
        scanner.scan(usdc)
        assertEquals(1, calls)
        endpoint = "https://rpc.example/two"
        scanner.scan(usdc)
        assertEquals(2, calls)
    }

    @Test
    fun tooManyAccountsIsReportedAsInfoAndNotRetried() = runBlocking {
        var calls = 0
        val sleeps = mutableListOf<Long>()
        val scanner = TokenScanner(
            rpc = countingHolders(
                onLargest = {
                    calls += 1
                    """{"jsonrpc":"2.0","error":{"code":-32602,"message":"Too many accounts requested"},"id":1}"""
                },
            ),
            market = lookup {
                MarketLookup.Listed(
                    (parseMarketCoin(fixture("fixtures/coingecko_listed.json")) as ParseResult.Ok).value,
                )
            },
            sleep = { sleeps += it },
        )
        val report = (scanner.scan(usdc) as ScanOutcome.Report).report
        assertEquals(1, calls)
        assertTrue(sleeps.isEmpty())
        val finding = report.findings.single { it.id == "holder_concentration" }
        assertEquals(Severity.Info, finding.severity)
        assertEquals("Too many holders to rank with this RPC.", finding.detail)
        assertEquals(Verdict.Green, report.verdict)
    }

    private fun countingHolders(onLargest: suspend () -> String): RpcApi {
        return object : RpcApi {
            override suspend fun accountInfo(mint: String) = fixture("fixtures/mint_revoked.json")
            override suspend fun tokenSupply(mint: String) = fixture("fixtures/supply_revoked.json")
            override suspend fun largestAccounts(mint: String) = onLargest()
            override suspend fun epochInfo() = """{"jsonrpc":"2.0","result":{"epoch":800},"id":1}"""
            override suspend fun multipleAccounts(addresses: List<String>): String {
                val rows = addresses.joinToString(",") {
                    """{"data":{"parsed":{"info":{"owner":"$WALLET"},"type":"account"}}}"""
                }
                return """{"jsonrpc":"2.0","result":{"value":[$rows]},"id":1}"""
            }
        }
    }

    private fun lookup(block: suspend (String) -> MarketLookup): MintLookup {
        return object : MintLookup {
            override suspend fun lookup(mint: String): MarketLookup = block(mint)
        }
    }

    private class FixtureRpc(
        private val account: String,
        private val supply: String,
        private val holders: String,
        private val owners: String? = null,
        private val epoch: String = """{"jsonrpc":"2.0","result":{"epoch":800},"id":1}""",
    ) : RpcApi {
        override suspend fun accountInfo(mint: String) = account
        override suspend fun tokenSupply(mint: String) = supply
        override suspend fun largestAccounts(mint: String) = holders
        override suspend fun epochInfo(): String = epoch
        override suspend fun multipleAccounts(addresses: List<String>): String {
            owners?.let { return it }
            val rows = addresses.joinToString(",") { address ->
                """{"data":{"parsed":{"info":{"owner":"$WALLET"},"type":"account"}}}"""
            }
            return """{"jsonrpc":"2.0","result":{"value":[$rows]},"id":1}"""
        }
    }

    private companion object {
        const val WALLET = "BsQ9kujedHdXDwEhHNsfr8JeqrRxyFfRQsMicocLaUN2"
    }
}
