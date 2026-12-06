package com.scanbeforeyoubuy.domain

import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import java.time.LocalDate
import java.time.ZoneOffset

internal class TokenScanner(
    private val rpc: RpcApi,
    private val market: MintLookup,
) {
    suspend fun scan(
        rawInput: String,
        today: LocalDate = LocalDate.now(ZoneOffset.UTC),
        nowEpochMs: Long = System.currentTimeMillis(),
    ): ScanOutcome {
        val mint = extractMint(rawInput) ?: return ScanOutcome.Invalid(
            "That is not a Solana mint address. Paste the mint, a token URL, or scan the token QR code.",
        )
        val accountBody = try {
            rpc.accountInfo(mint)
        } catch (error: Exception) {
            return ScanOutcome.Failed(safeMessage(error, "Could not reach the Solana RPC."))
        }
        when (val parsed = parseMintAccount(accountBody)) {
            is MintAccountRead.Unreadable -> return ScanOutcome.Failed(parsed.reason)
            is MintAccountRead.NotAMint -> return ScanOutcome.Report(blockedReport(mint, parsed.reason, nowEpochMs))
            is MintAccountRead.Mint -> {
                val facts = parsed.facts
                return coroutineScope {
                    val supplyDeferred = async { readSupply(mint) }
                    val holdersDeferred = async { readHolders(mint) }
                    val marketDeferred = async { readMarket(mint) }
                    val holderRead = holdersDeferred.await()
                    val chain = ChainSnapshot(
                        mint = facts,
                        supply = supplyDeferred.await(),
                        holders = holderRead.holders,
                        holdersUnavailable = holderRead.unavailable,
                    )
                    ScanOutcome.Report(
                        score(
                            mintAddress = mint,
                            chain = chain,
                            market = marketDeferred.await(),
                            today = today,
                            scannedAtEpochMs = nowEpochMs,
                        ),
                    )
                }
            }
        }
    }

    private suspend fun readSupply(mint: String): SupplyFacts? {
        return try {
            when (val parsed = parseTokenSupply(rpc.tokenSupply(mint))) {
                is ParseResult.Ok -> parsed.value
                is ParseResult.Err -> null
            }
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun readHolders(mint: String): HolderRead {
        return try {
            when (val parsed = parseLargestAccounts(rpc.largestAccounts(mint))) {
                is ParseResult.Ok -> HolderRead(parsed.value, unavailable = false)
                is ParseResult.Err -> HolderRead(emptyList(), unavailable = true)
            }
        } catch (_: Exception) {
            HolderRead(emptyList(), unavailable = true)
        }
    }

    private suspend fun readMarket(mint: String): MarketLookup {
        return try {
            market.lookup(mint)
        } catch (error: Exception) {
            MarketLookup.Unavailable(safeMessage(error, "CoinGecko could not be reached through the proxy."))
        }
    }
}

private data class HolderRead(val holders: List<HolderAccount>, val unavailable: Boolean)

internal fun safeMessage(error: Exception, fallback: String): String {
    val raw = error.message?.trim().orEmpty()
    if (raw.isEmpty()) return fallback
    return raw.replace(Regex("[\\p{Cntrl}]"), " ").take(180)
}
