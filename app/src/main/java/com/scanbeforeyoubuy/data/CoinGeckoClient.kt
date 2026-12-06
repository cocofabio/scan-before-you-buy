package com.scanbeforeyoubuy.data

import com.scanbeforeyoubuy.domain.COIN_ID
import com.scanbeforeyoubuy.domain.MarketDirectory
import com.scanbeforeyoubuy.domain.MarketLookup
import com.scanbeforeyoubuy.domain.ParseResult
import com.scanbeforeyoubuy.domain.SearchHit
import com.scanbeforeyoubuy.domain.isSolanaAddress
import com.scanbeforeyoubuy.domain.normalizeHttpsUrl
import com.scanbeforeyoubuy.domain.parseJsonObject
import com.scanbeforeyoubuy.domain.parseMarketCoin
import com.scanbeforeyoubuy.domain.parseSearch
import com.scanbeforeyoubuy.domain.str
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder

internal class CoinGeckoClient(
    private val http: OkHttpClient,
    private val baseUrl: suspend () -> String,
    private val requireHttps: Boolean = true,
) : MarketDirectory {
    override suspend fun lookup(mint: String): MarketLookup {
        if (!isSolanaAddress(mint)) {
            return MarketLookup.Unavailable("The mint address is not valid.")
        }
        val response = get("/v1/solana/$mint")
        return when (response.code) {
            404 -> MarketLookup.NotListed
            in 200..299 -> when (val parsed = parseMarketCoin(response.body)) {
                is ParseResult.Ok -> if (parsed.value.solanaMint == mint) {
                    MarketLookup.Listed(parsed.value)
                } else {
                    MarketLookup.Mismatch(parsed.value.solanaMint)
                }
                is ParseResult.Err -> MarketLookup.Unavailable(parsed.message)
            }
            else -> MarketLookup.Unavailable(proxyMessage(response.code, response.body))
        }
    }

    override suspend fun search(query: String): List<SearchHit> {
        val trimmed = query.trim()
        if (trimmed.length < 2) return emptyList()
        if (trimmed.length > 64 || trimmed.any { it.isISOControl() }) {
            throw MarketException("Keep the search under 64 characters.")
        }
        val encoded = URLEncoder.encode(trimmed, Charsets.UTF_8.name())
        val response = get("/v1/search?query=$encoded")
        if (response.code !in 200..299) {
            throw MarketException(proxyMessage(response.code, response.body))
        }
        return when (val parsed = parseSearch(response.body)) {
            is ParseResult.Ok -> parsed.value
            is ParseResult.Err -> throw MarketException(parsed.message)
        }
    }

    override suspend fun solanaMintForCoin(id: String): String? {
        if (!COIN_ID.matches(id)) throw MarketException("That CoinGecko id is not valid.")
        val response = get("/v1/coins/$id")
        if (response.code == 404) return null
        if (response.code !in 200..299) {
            throw MarketException(proxyMessage(response.code, response.body))
        }
        return when (val parsed = parseMarketCoin(response.body)) {
            is ParseResult.Ok -> parsed.value.solanaMint
            is ParseResult.Err -> throw MarketException(parsed.message)
        }
    }

    private suspend fun get(path: String): HttpResult {
        val rawBase = baseUrl().trim().trimEnd('/')
        val base = if (requireHttps) {
            normalizeHttpsUrl(rawBase).getOrElse { error ->
                throw MarketException(error.message ?: "The proxy URL is invalid.")
            }
        } else {
            rawBase
        }
        val request = Request.Builder()
            .url(base + path)
            .header("Accept", "application/json")
            .header("User-Agent", "ScanBeforeYouBuy/1.0")
            .get()
            .build()
        val response = http.newCall(request).awaitBody(MAX_BODY)
        if (response.truncated) throw MarketException("The response was too large.")
        return HttpResult(response.code, response.body)
    }

    private fun proxyMessage(code: Int, body: String): String {
        val error = runCatching { parseJsonObject(body).str("error") }.getOrNull()
        return when (error) {
            "proxy_misconfigured" -> "The market proxy has no CoinGecko key configured."
            "rate_limited" -> "The market proxy rate limit was hit. Wait a minute and try again."
            "not_found" -> "The market proxy does not serve that path."
            else -> "The market proxy returned HTTP $code."
        }
    }

    private data class HttpResult(val code: Int, val body: String)

    private companion object {
        const val MAX_BODY = 800_000
    }
}
