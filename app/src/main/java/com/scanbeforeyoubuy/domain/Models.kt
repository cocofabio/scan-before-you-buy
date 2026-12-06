package com.scanbeforeyoubuy.domain

import kotlinx.serialization.Serializable
import java.math.BigInteger

internal const val NOT_FINANCIAL_ADVICE =
    "Not financial advice. This is a read-only snapshot of public data. It does not cover liquidity locks, fake metadata, off-chain promises, or whether you should buy."

internal const val LEGACY_TOKEN_PROGRAM = "TokenkegQfeZyiNwAJbNbGKPFXCWuBvf9Ss623VQ5DA"
internal const val TOKEN_2022_PROGRAM = "TokenzQdBNbLqP5VEhdkAS6EPFLC1PHnBqCXEpPxuEb"
internal const val SYSTEM_PROGRAM = "11111111111111111111111111111111"

internal enum class TokenProgram {
    Legacy,
    Token2022,
}

internal sealed class TokenExtension {
    data class TransferFee(
        val olderBasisPoints: Int,
        val newerBasisPoints: Int,
        val configAuthority: String?,
        val withdrawAuthority: String?,
    ) : TokenExtension()

    data class PermanentDelegate(val delegate: String?) : TokenExtension()

    data class TransferHook(val authority: String?, val programId: String?) : TokenExtension()

    data class DefaultAccountState(val accountState: String) : TokenExtension()

    data class Other(val name: String) : TokenExtension()
}

internal data class MintFacts(
    val program: TokenProgram,
    val decimals: Int,
    val supplyRaw: BigInteger,
    val mintAuthority: String?,
    val freezeAuthority: String?,
    val extensions: List<TokenExtension>,
)

internal data class SupplyFacts(
    val amountRaw: BigInteger,
    val decimals: Int,
    val uiAmountString: String,
)

internal data class HolderAccount(
    val address: String,
    val amountRaw: BigInteger,
)

internal data class ChainSnapshot(
    val mint: MintFacts,
    val supply: SupplyFacts?,
    val holders: List<HolderAccount>,
    val holdersUnavailable: Boolean,
)

@Serializable
internal enum class Severity {
    Info,
    Ok,
    Caution,
    Danger,
}

@Serializable
internal data class Finding(
    val id: String,
    val title: String,
    val severity: Severity,
    val detail: String,
)

@Serializable
internal enum class Verdict {
    Green,
    Yellow,
    Red,
}

@Serializable
internal data class MarketSnapshot(
    val id: String,
    val name: String,
    val symbol: String,
    val priceUsd: Double? = null,
    val marketCapUsd: Double? = null,
    val volume24hUsd: Double? = null,
    val genesisDate: String? = null,
    val links: List<String> = emptyList(),
    val tickerCount: Int = 0,
    val solanaMint: String? = null,
)

internal sealed class MarketLookup {
    data class Listed(val snapshot: MarketSnapshot) : MarketLookup()
    data object NotListed : MarketLookup()
    data class Unavailable(val reason: String) : MarketLookup()
}

@Serializable
internal data class RiskReport(
    val mintAddress: String,
    val verdict: Verdict,
    val headline: String,
    val summary: String,
    val findings: List<Finding>,
    val decimals: Int,
    val supplyRaw: String,
    val supplyUi: String,
    val top10ShareBps: Int? = null,
    val market: MarketSnapshot? = null,
    val marketState: String,
    val scannedAtEpochMs: Long,
    val advice: String = NOT_FINANCIAL_ADVICE,
)

internal data class SearchHit(
    val id: String,
    val name: String,
    val symbol: String,
    val marketCapRank: Int?,
)

internal sealed class ParseResult<out T> {
    data class Ok<T>(val value: T) : ParseResult<T>()
    data class Err(val message: String) : ParseResult<Nothing>()
}

internal sealed class MintAccountRead {
    data class Mint(val facts: MintFacts) : MintAccountRead()
    data class NotAMint(val reason: String) : MintAccountRead()
    data class Unreadable(val reason: String) : MintAccountRead()
}

internal sealed class ScanOutcome {
    data class Report(val report: RiskReport) : ScanOutcome()
    data class Invalid(val message: String) : ScanOutcome()
    data class Failed(val message: String) : ScanOutcome()
}

internal interface RpcApi {
    suspend fun accountInfo(mint: String): String
    suspend fun tokenSupply(mint: String): String
    suspend fun largestAccounts(mint: String): String
}

internal interface MintLookup {
    suspend fun lookup(mint: String): MarketLookup
}

internal interface MarketDirectory : MintLookup {
    suspend fun search(query: String): List<SearchHit>
    suspend fun solanaMintForCoin(id: String): String?
}
