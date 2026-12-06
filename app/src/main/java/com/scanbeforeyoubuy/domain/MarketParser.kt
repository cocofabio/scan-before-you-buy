package com.scanbeforeyoubuy.domain

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

internal fun parseMarketCoin(body: String): ParseResult<MarketSnapshot> {
    val root = try {
        parseJsonObject(body)
    } catch (error: Exception) {
        return ParseResult.Err(error.message ?: "Market data was not JSON.")
    }
    if (root.obj("error") != null || root.str("error") != null) {
        return ParseResult.Err("Market data was rejected.")
    }
    val id = root.str("id") ?: return ParseResult.Err("Market data had no coin id.")
    val market = root.obj("market_data")
    val links = root.obj("links")
    val homepage = links?.array("homepage").httpsLinks()
    val sites = links?.array("blockchain_site").httpsLinks()
    val merged = LinkedHashSet<String>()
    merged.addAll(homepage)
    merged.addAll(sites)
    val solana = root.obj("platforms")?.nullableString("solana")
        ?: root.obj("detail_platforms")?.obj("solana")?.nullableString("contract_address")
    val categories = root.array("categories").toStrings()
    val symbol = (root.str("symbol") ?: "").uppercase()
    return ParseResult.Ok(
        MarketSnapshot(
            id = id,
            name = root.str("name") ?: id,
            symbol = symbol,
            priceUsd = market?.obj("current_price")?.double("usd"),
            marketCapUsd = market?.obj("market_cap")?.double("usd"),
            volume24hUsd = market?.obj("total_volume")?.double("usd"),
            genesisDate = normalizeDate(root.str("genesis_date")),
            links = merged.take(6),
            tickerCount = root.array("tickers")?.size ?: 0,
            solanaMint = solana?.takeIf { isSolanaAddress(it) },
            categories = categories,
            stablecoin = isStablecoin(id, symbol, categories),
        ),
    )
}

private val STABLECOIN_IDS = setOf(
    "usd-coin",
    "tether",
    "paypal-usd",
    "dai",
    "first-digital-usd",
    "usds",
    "ethena-usde",
)

internal fun isStablecoin(id: String, symbol: String, categories: List<String>): Boolean {
    if (id in STABLECOIN_IDS) return true
    if (categories.any { it.equals("Stablecoins", ignoreCase = true) }) return true
    return symbol in setOf("USDC", "USDT", "PYUSD", "USDS", "FDUSD", "DAI", "USDE")
}

private fun JsonArray?.toStrings(): List<String> {
    if (this == null) return emptyList()
    return mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.takeIf { value -> value.isNotBlank() } }
}

internal fun parseSearch(body: String): ParseResult<List<SearchHit>> {
    val root = try {
        parseJsonObject(body)
    } catch (error: Exception) {
        return ParseResult.Err(error.message ?: "Search data was not JSON.")
    }
    val coins = root.array("coins") ?: return ParseResult.Ok(emptyList())
    val hits = coins.mapNotNull { element ->
        val obj = element as? kotlinx.serialization.json.JsonObject ?: return@mapNotNull null
        val id = obj.str("id") ?: return@mapNotNull null
        if (!COIN_ID.matches(id)) return@mapNotNull null
        SearchHit(
            id = id,
            name = obj.str("name") ?: id,
            symbol = (obj.str("symbol") ?: "").uppercase(),
            marketCapRank = obj.int("market_cap_rank"),
        )
    }
    return ParseResult.Ok(hits)
}

private fun JsonArray?.httpsLinks(): List<String> {
    if (this == null) return emptyList()
    val out = LinkedHashSet<String>()
    for (element in this) {
        val raw = (element as? JsonPrimitive)?.contentOrNull ?: continue
        val link = httpsOrNull(raw) ?: continue
        out += link
        if (out.size >= 6) break
    }
    return out.toList()
}

internal val COIN_ID = Regex("^[a-z0-9](?:[a-z0-9-]{0,98}[a-z0-9])?$")
