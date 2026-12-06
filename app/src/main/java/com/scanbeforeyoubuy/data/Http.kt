package com.scanbeforeyoubuy.data

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Response
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal class RpcException(message: String) : Exception(message)

internal class MarketException(message: String) : Exception(message)

internal data class CompletedCall(val code: Int, val body: String)

internal suspend fun Call.awaitBody(maxChars: Int = Int.MAX_VALUE): CompletedCall =
    suspendCancellableCoroutine { continuation ->
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isCancelled) return
                continuation.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                val completed = try {
                    response.use { open ->
                        val text = open.body?.string().orEmpty()
                        CompletedCall(
                            code = open.code,
                            body = if (text.length <= maxChars) text else text.take(maxChars),
                        )
                    }
                } catch (error: Exception) {
                    if (continuation.isActive) continuation.resumeWithException(error)
                    return
                }
                if (continuation.isCancelled) return
                continuation.resume(completed)
            }
        })
        continuation.invokeOnCancellation { cancel() }
    }

internal fun jsonString(value: String): String = buildString {
    append('"')
    value.forEach { char ->
        when (char) {
            '\\' -> append("\\\\")
            '"' -> append("\\\"")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            else -> append(char)
        }
    }
    append('"')
}
