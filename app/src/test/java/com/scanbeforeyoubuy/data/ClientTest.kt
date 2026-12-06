package com.scanbeforeyoubuy.data

import com.scanbeforeyoubuy.domain.MarketLookup
import com.scanbeforeyoubuy.fixture
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClientTest {
    private val usdc = "EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v"

    @Test
    fun marketClientCallsTheProxyPathAndTreats404AsUnlisted() {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(404).setBody("""{"error":"coin not found"}"""))
        server.start()
        try {
            val client = CoinGeckoClient(OkHttpClient(), { server.url("/").toString().trimEnd('/') }, requireHttps = false)
            val lookup = runBlocking { client.lookup(usdc) }
            assertTrue(lookup is MarketLookup.NotListed)
            val request = server.takeRequest()
            assertEquals("/v1/solana/$usdc", request.path)
            assertFalse(request.requestUrl.toString().contains("api.coingecko.com"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun marketClientParsesAListedPayloadFromTheProxy() {
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody(fixture("fixtures/coingecko_listed.json")),
        )
        server.start()
        try {
            val client = CoinGeckoClient(OkHttpClient(), { server.url("/").toString().trimEnd('/') }, requireHttps = false)
            val lookup = runBlocking { client.lookup(usdc) } as MarketLookup.Listed
            assertEquals("USDC", lookup.snapshot.symbol)
            assertEquals(usdc, lookup.snapshot.solanaMint)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun rpcClientSendsParsedAccountAndSupplyCalls() {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody(fixture("fixtures/mint_revoked.json")))
        server.enqueue(MockResponse().setBody(fixture("fixtures/supply_revoked.json")))
        server.start()
        try {
            val client = SolanaRpcClient(OkHttpClient(), { server.url("/").toString().trimEnd('/') }, requireHttps = false)
            val account = runBlocking { client.accountInfo(usdc) }
            val supply = runBlocking { client.tokenSupply(usdc) }
            assertTrue(account.contains("mintAuthority"))
            assertTrue(supply.contains("1000000000000"))
            val first = server.takeRequest()
            val second = server.takeRequest()
            val firstBody = first.body.readUtf8()
            val secondBody = second.body.readUtf8()
            assertTrue(firstBody.contains("\"method\":\"getAccountInfo\""))
            assertTrue(firstBody.contains("jsonParsed"))
            assertTrue(firstBody.contains(usdc))
            assertTrue(secondBody.contains("\"method\":\"getTokenSupply\""))
            assertEquals("ScanBeforeYouBuy/1.0", first.getHeader("User-Agent"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun rpcRetriesOnceWhenTheEndpointReturns429() {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(429).setBody("busy"))
        server.enqueue(MockResponse().setBody(fixture("fixtures/mint_revoked.json")))
        server.start()
        try {
            val client = SolanaRpcClient(OkHttpClient(), { server.url("/").toString().trimEnd('/') }, requireHttps = false)
            val body = kotlinx.coroutines.runBlocking { client.accountInfo(usdc) }
            assertTrue(body.contains("mintAuthority"))
            assertEquals(2, server.requestCount)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun listingForADifferentSolanaMintIsAMismatch() {
        val server = MockWebServer()
        val other = "2b1kV6DkPAnxd5ixfnxCpjxmKwqjjaYmCZfHsFu24GXo"
        val body = fixture("fixtures/coingecko_listed.json").replace(usdc, other)
        server.enqueue(MockResponse().setBody(body))
        server.start()
        try {
            val client = CoinGeckoClient(OkHttpClient(), { server.url("/").toString().trimEnd('/') }, requireHttps = false)
            val lookup = kotlinx.coroutines.runBlocking { client.lookup(usdc) }
            assertTrue(lookup is com.scanbeforeyoubuy.domain.MarketLookup.Mismatch)
            assertEquals(other, (lookup as com.scanbeforeyoubuy.domain.MarketLookup.Mismatch).listedMint)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun readsACoinBodyLargerThanOneOkioSegment() {
        val payload = """{"id":"usd-coin","symbol":"usdc","name":"USDC","platforms":{"solana":"$usdc"},"padding":"${"x".repeat(100_000)}"}"""
        val server = MockWebServer()
        server.enqueue(MockResponse().setHeader("Content-Type", "application/json").setBody(payload))
        server.enqueue(MockResponse().setBody(payload))
        server.start()
        try {
            val http = OkHttpClient()
            val client = CoinGeckoClient(http, { server.url("/").toString().trimEnd('/') }, requireHttps = false)
            val lookup = runBlocking { client.lookup(usdc) }
            assertTrue(lookup is MarketLookup.Listed)
            assertEquals("USDC", (lookup as MarketLookup.Listed).snapshot.symbol)
            val raw = http.newCall(Request.Builder().url(server.url("/raw")).build())
            val capped = runBlocking { raw.awaitBody(4_000) }
            assertTrue(capped.truncated)
            assertEquals(4_000, capped.body.length)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun httpsIsRequiredForTheRealClients() {
        val client = CoinGeckoClient(OkHttpClient(), baseUrl = { "http://proxy.example/api" })
        val failed = runCatching { runBlocking { client.search("usdc") } }
        assertTrue(failed.exceptionOrNull() is MarketException)
        assertTrue(failed.exceptionOrNull()!!.message!!.contains("https"))
    }
}
