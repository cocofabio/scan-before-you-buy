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
    return ParseResult.Ok(
        MarketSnapshot(
            id = id,
            name = root.str("name") ?: id,
            symbol = (root.str("symbol") ?: "").uppercase(),
            priceUsd = market?.obj("current_price")?.double("usd"),
            marketCapUsd = market?.obj("market_cap")?.double("usd"),
            volume24hUsd = market?.obj("total_volume")?.double("usd"),
            genesisDate = normalizeDate(root.str("genesis_date")),
            links = merged.take(6),
            tickerCount = root.array("tickers")?.size ?: 0,
            solanaMint = solana?.takeIf { isSolanaAddress(it) },
        ),
    )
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
