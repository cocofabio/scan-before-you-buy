package com.scanbeforeyoubuy.data

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Response
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal class MarketException(message: String) : Exception(message)

internal data class CompletedCall(
    val code: Int,
    val body: String,
    val truncated: Boolean = false,
)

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
                        val source = open.body?.source()
                        if (source == null || maxChars <= 0) {
                            CompletedCall(code = open.code, body = "")
                        } else {
                            val limited = okio.Buffer()
                            var remaining = maxChars.toLong()
                            while (remaining > 0) {
                                val read = source.read(limited, remaining)
                                if (read == -1L) break
                                remaining -= read
                            }
                            val truncated = remaining == 0L && !source.exhausted()
                            CompletedCall(code = open.code, body = limited.readUtf8(), truncated = truncated)
                        }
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
