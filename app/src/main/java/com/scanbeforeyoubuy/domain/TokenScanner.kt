package com.scanbeforeyoubuy.domain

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
            return ScanOutcome.Failed(publicFailureMessage(error.message, RPC_UNREACHABLE))
        }
        when (val parsed = parseMintAccount(accountBody)) {
            is MintAccountRead.Unreadable -> return ScanOutcome.Failed(publicFailureMessage(parsed.reason, RPC_UNREACHABLE))
            is MintAccountRead.NotAMint -> return ScanOutcome.Report(blockedReport(mint, parsed.reason, nowEpochMs))
            is MintAccountRead.Mint -> {
                val facts = parsed.facts
                val supply = readSupply(mint)
                val epoch = readEpoch()
                val holders = resolveOwners(readHolders(mint))
                val market = readMarket(mint)
                val chain = ChainSnapshot(
                    mint = facts,
                    supply = supply,
                    holders = holders.holders,
                    holdersUnavailable = holders.unavailable,
                    holdersRefused = holders.refused,
                    ownersResolved = holders.ownersResolved,
                    currentEpoch = epoch,
                )
                return ScanOutcome.Report(
                    score(
                        mintAddress = mint,
                        chain = chain,
                        market = market,
                        today = today,
                        scannedAtEpochMs = nowEpochMs,
                    ),
                )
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

    private suspend fun readEpoch(): Long? {
        return try {
            parseEpochInfo(rpc.epochInfo())
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun readHolders(mint: String): HolderRead {
        return try {
            when (val parsed = parseLargestAccounts(rpc.largestAccounts(mint))) {
                is ParseResult.Ok -> HolderRead(parsed.value, unavailable = false, refused = false, ownersResolved = false)
                is ParseResult.Err -> HolderRead(
                    holders = emptyList(),
                    unavailable = true,
                    refused = isRpcRefusal(parsed.message),
                    ownersResolved = false,
                )
            }
        } catch (error: Exception) {
            HolderRead(
                holders = emptyList(),
                unavailable = true,
                refused = error is RpcException && error.refused || isRpcRefusal(error.message),
                ownersResolved = false,
            )
        }
    }

    private suspend fun resolveOwners(read: HolderRead): HolderRead {
        if (read.unavailable || read.holders.isEmpty()) return read
        val top = read.holders.sortedByDescending { it.amountRaw }.take(10)
        val body = try {
            rpc.multipleAccounts(top.map { it.address })
        } catch (_: Exception) {
            return read.copy(ownersResolved = false)
        }
        val owners = when (val parsed = parseTokenOwners(body)) {
            is ParseResult.Ok -> parsed.value
            is ParseResult.Err -> return read.copy(ownersResolved = false)
        }
        if (owners.size != top.size || owners.any { it == null }) {
            return read.copy(ownersResolved = false)
        }
        val enriched = top.mapIndexed { index, holder ->
            val owner = owners[index]
            val excluded = owner != null && holderExcludeReason(owner) != null
            holder.copy(tokenOwner = owner, excluded = excluded)
        }
        val rest = read.holders.sortedByDescending { it.amountRaw }.drop(10)
        return HolderRead(
            holders = enriched + rest,
            unavailable = false,
            refused = false,
            ownersResolved = true,
        )
    }

    private suspend fun readMarket(mint: String): MarketLookup {
        return try {
            market.lookup(mint)
        } catch (error: Exception) {
            MarketLookup.Unavailable(publicFailureMessage(error.message, MARKET_PROXY_UNREACHABLE))
        }
    }
}

private fun isRpcRefusal(message: String?): Boolean {
    val text = message?.lowercase().orEmpty()
    return "refused" in text || "429" in text || "403" in text || "rate limit" in text || "forbidden" in text
}

private data class HolderRead(
    val holders: List<HolderAccount>,
    val unavailable: Boolean,
    val refused: Boolean,
    val ownersResolved: Boolean,
)

internal fun safeMessage(error: Exception, fallback: String): String {
    val raw = error.message?.trim().orEmpty()
    if (raw.isEmpty()) return fallback
    return raw.replace(Regex("[\\p{Cntrl}]"), " ").take(180)
}
