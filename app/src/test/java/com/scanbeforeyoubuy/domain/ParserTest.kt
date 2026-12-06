package com.scanbeforeyoubuy.domain

import com.scanbeforeyoubuy.fixture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigInteger

class ParserTest {
    @Test
    fun parsesRecordedUsdcMint() {
        val parsed = parseMintAccount(fixture("fixtures/usdc_account_info.json"))
        val mint = (parsed as MintAccountRead.Mint).facts
        assertEquals(TokenProgram.Legacy, mint.program)
        assertEquals(6, mint.decimals)
        assertEquals(BigInteger("8125034590493596"), mint.supplyRaw)
        assertEquals("BJE5MMbqXjVwjAF7oxwPYXnTXDyspzZyt4vwenNw5ruG", mint.mintAuthority)
        assertEquals("7dGbd2QZcCKcTndnHcTL8q7SMVXAkp688NTQYwrRCrar", mint.freezeAuthority)
        assertTrue(mint.extensions.isEmpty())
    }

    @Test
    fun parsesRecordedSupply() {
        val supply = (parseTokenSupply(fixture("fixtures/usdc_supply.json")) as ParseResult.Ok).value
        assertEquals(BigInteger("8125034590493596"), supply.amountRaw)
        assertEquals(6, supply.decimals)
        assertEquals("8125034590.493596", supply.uiAmountString)
    }

    @Test
    fun missingAccountAndWrongOwnerAreErrors() {
        val missing = parseMintAccount(fixture("fixtures/mint_missing.json")) as MintAccountRead.NotAMint
        assertTrue(missing.reason.contains("No account"))
        val system = parseMintAccount(fixture("fixtures/mint_not_token.json")) as MintAccountRead.NotAMint
        assertTrue(system.reason.contains("not an SPL token mint"))
    }

    @Test
    fun rpcErrorIsNotTreatedAsAMint() {
        val error = parseMintAccount(fixture("fixtures/rpc_error.json")) as MintAccountRead.Unreadable
        assertEquals("Invalid param: could not find account", error.reason)
    }

    @Test
    fun parsesToken2022ExtensionsFromRecordedShape() {
        val mint = (parseMintAccount(fixture("fixtures/token2022_hostile.json")) as MintAccountRead.Mint).facts
        assertEquals(TokenProgram.Token2022, mint.program)
        val fee = mint.extensions.filterIsInstance<TokenExtension.TransferFee>().single()
        assertEquals(1500, fee.newerBasisPoints)
        assertEquals(100, fee.olderBasisPoints)
        assertEquals("FeeAuth111111111111111111111111111111111111", fee.configAuthority)
        val delegate = mint.extensions.filterIsInstance<TokenExtension.PermanentDelegate>().single()
        assertEquals("Delegate11111111111111111111111111111111111", delegate.delegate)
        val hook = mint.extensions.filterIsInstance<TokenExtension.TransferHook>().single()
        assertEquals("HookProg111111111111111111111111111111111111", hook.programId)
        val frozen = mint.extensions.filterIsInstance<TokenExtension.DefaultAccountState>().single()
        assertEquals("frozen", frozen.accountState)
        assertTrue(mint.extensions.filterIsInstance<TokenExtension.Other>().any { it.name == "metadataPointer" })
    }

    @Test
    fun parsesLargestAccountsAndIgnoresTheTail() {
        val holders = (parseLargestAccounts(fixture("fixtures/holders_dispersed.json")) as ParseResult.Ok).value
        assertEquals(11, holders.size)
        assertEquals(BigInteger("30000000000"), holders.first().amountRaw)
    }

    @Test
    fun revokedAuthoritiesAreNull() {
        val mint = (parseMintAccount(fixture("fixtures/mint_revoked.json")) as MintAccountRead.Mint).facts
        assertNull(mint.mintAuthority)
        assertNull(mint.freezeAuthority)
    }

    @Test
    fun parsesCoinGeckoCoinAndDropsInsecureLinks() {
        val coin = (parseMarketCoin(fixture("fixtures/coingecko_listed.json")) as ParseResult.Ok).value
        assertEquals("usd-coin", coin.id)
        assertEquals("USDC", coin.symbol)
        assertEquals("USDC", coin.name)
        assertEquals(0.9998, coin.priceUsd!!, 0.0001)
        assertEquals(42_000_000_000.0, coin.marketCapUsd!!, 1.0)
        assertEquals("2018-09-26", coin.genesisDate)
        assertEquals("EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v", coin.solanaMint)
        assertEquals(2, coin.tickerCount)
        assertTrue(coin.links.all { it.startsWith("https://") })
        assertTrue(coin.links.none { it.contains("insecure") })
    }

    @Test
    fun parsesSearchAndSkipsBadIds() {
        val hits = (parseSearch(fixture("fixtures/coingecko_search.json")) as ParseResult.Ok).value
        assertEquals(1, hits.size)
        assertEquals("usd-coin", hits.single().id)
        assertEquals(7, hits.single().marketCapRank)
    }

    @Test
    fun malformedJsonIsAnError() {
        val parsed = parseMarketCoin("not-json")
        assertTrue(parsed is ParseResult.Err)
    }
}
