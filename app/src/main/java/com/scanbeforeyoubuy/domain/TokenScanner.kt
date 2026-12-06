package com.scanbeforeyoubuy.domain

import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.ZoneOffset

internal class TokenScanner(
    private val rpc: RpcApi,
    private val market: MintLookup,
    private val sleep: suspend (Long) -> Unit = { delay(it) },
    private val nowMs: () -> Long = { System.currentTimeMillis() },
) {
    private val holderCache = mutableMapOf<String, Pair<HolderRead, Long>>()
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
                    holdersTooMany = holders.tooMany,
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
        val key = "${rpc.endpointKey()}|$mint"
        val now = nowMs()
        holderCache[key]?.let { (cached, at) ->
            if (now - at < HOLDER_CACHE_MS) return cached
        }
        var last = emptyHolders(retryable = true)
        for (attempt in 0..HOLDER_RETRIES) {
            if (attempt > 0) sleep(HOLDER_BACKOFF_MS[attempt - 1])
            last = fetchHoldersOnce(mint)
            if (!last.retryable) break
        }
        if (last.cacheable) holderCache[key] = last to nowMs()
        return last
    }

    private suspend fun fetchHoldersOnce(mint: String): HolderRead {
        return try {
            when (val parsed = parseLargestAccounts(rpc.largestAccounts(mint))) {
                is ParseResult.Ok -> HolderRead(
                    holders = parsed.value,
                    unavailable = false,
                    refused = false,
                    ownersResolved = false,
                    tooMany = false,
                    retryable = false,
                    cacheable = true,
                )
                is ParseResult.Err -> holderFailure(parsed.message)
            }
        } catch (error: Exception) {
            holderFailure(error.message.orEmpty(), refusedOverride = error is RpcException && error.refused)
        }
    }

    private fun holderFailure(message: String, refusedOverride: Boolean = false): HolderRead {
        val text = message.lowercase()
        val tooMany = "too many accounts" in text
        val retryable = !tooMany && (
            "overloaded" in text || "please try again" in text || "502" in text || "bad gateway" in text
            )
        val refused = !tooMany && !retryable && (refusedOverride || isRpcRefusal(message))
        return HolderRead(
            holders = emptyList(),
            unavailable = !tooMany,
            refused = refused,
            ownersResolved = false,
            tooMany = tooMany,
            retryable = retryable,
        )
    }

    private suspend fun resolveOwners(read: HolderRead): HolderRead {
        if (read.unavailable || read.tooMany || read.holders.isEmpty()) return read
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
    val tooMany: Boolean = false,
    val retryable: Boolean = false,
    val cacheable: Boolean = false,
)

private fun emptyHolders(retryable: Boolean) = HolderRead(
    holders = emptyList(),
    unavailable = true,
    refused = false,
    ownersResolved = false,
    retryable = retryable,
)

private const val HOLDER_CACHE_MS = 60_000L
private const val HOLDER_RETRIES = 2
private val HOLDER_BACKOFF_MS = longArrayOf(400L, 1_200L)

internal fun safeMessage(error: Exception, fallback: String): String {
    val raw = error.message?.trim().orEmpty()
    if (raw.isEmpty()) return fallback
    return raw.replace(Regex("[\\p{Cntrl}]"), " ").take(180)
}
