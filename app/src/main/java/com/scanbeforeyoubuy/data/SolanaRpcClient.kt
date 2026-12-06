package com.scanbeforeyoubuy.data

import com.scanbeforeyoubuy.domain.RpcApi
import com.scanbeforeyoubuy.domain.RpcException
import com.scanbeforeyoubuy.domain.normalizeHttpsUrl
import kotlinx.coroutines.delay
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

internal class SolanaRpcClient(
    private val http: OkHttpClient,
    private val endpoint: suspend () -> String,
    private val requireHttps: Boolean = true,
) : RpcApi {
    override suspend fun accountInfo(mint: String): String {
        val mintJson = jsonString(mint)
        return rpc("getAccountInfo", "[$mintJson,{\"encoding\":\"jsonParsed\"}]")
    }

    override suspend fun tokenSupply(mint: String): String {
        return rpc("getTokenSupply", "[${jsonString(mint)}]")
    }

    override suspend fun largestAccounts(mint: String): String {
        return rpc("getTokenLargestAccounts", "[${jsonString(mint)}]")
    }

    override suspend fun multipleAccounts(addresses: List<String>): String {
        val list = addresses.joinToString(",") { jsonString(it) }
        return rpc("getMultipleAccounts", "[[$list],{\"encoding\":\"jsonParsed\"}]")
    }

    override suspend fun epochInfo(): String = rpc("getEpochInfo", "[]")

    override suspend fun endpointKey(): String = endpoint().trim()

    private suspend fun rpc(method: String, params: String): String {
        try {
            return post(method, params)
        } catch (error: RpcException) {
            if (!error.retryable) throw error
            delay(RETRY_DELAY_MS)
            return post(method, params)
        }
    }

    private suspend fun post(method: String, params: String): String {
        val rawEndpoint = endpoint().trim()
        val url = if (requireHttps) {
            normalizeHttpsUrl(rawEndpoint).getOrElse { error ->
                throw RpcException(error.message ?: "The RPC URL is invalid.")
            }
        } else {
            rawEndpoint.trimEnd('/')
        }
        val payload = """{"jsonrpc":"2.0","id":1,"method":${jsonString(method)},"params":$params}"""
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("User-Agent", USER_AGENT)
            .post(payload.toRequestBody(JSON))
            .build()
        val response = http.newCall(request).awaitBody()
        if (response.truncated) throw RpcException("The response was too large.")
        return when (response.code) {
            429 -> throw RpcException(
                "The RPC refused this request.",
                refused = true,
                retryable = true,
            )
            403 -> throw RpcException("The RPC refused this request.", refused = true)
            in 200..299 -> response.body
            else -> throw RpcException("The RPC returned HTTP ${response.code}.")
        }
    }

    private companion object {
        val JSON = "application/json; charset=utf-8".toMediaType()
        const val USER_AGENT = "ScanBeforeYouBuy/1.0"
        const val RETRY_DELAY_MS = 600L
    }
}
