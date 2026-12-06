package com.scanbeforeyoubuy.domain

import java.math.BigDecimal
import java.math.BigInteger
import java.math.MathContext
import java.math.RoundingMode
import java.net.URI
import java.util.Locale
import kotlin.math.abs

internal fun formatSupply(raw: BigInteger, decimals: Int): String {
    if (decimals <= 0) return raw.toString()
    val negative = raw.signum() < 0
    val digits = raw.abs().toString().padStart(decimals + 1, '0')
    val whole = digits.dropLast(decimals)
    val fraction = digits.takeLast(decimals).trimEnd('0')
    val body = if (fraction.isEmpty()) whole else "$whole.$fraction"
    return if (negative) "-$body" else body
}

internal fun formatUsd(value: Double): String {
    if (value.isNaN() || value.isInfinite()) return "unavailable"
    val negative = value < 0
    val magnitude = abs(value)
    val body = when {
        magnitude >= 1_000_000_000 -> String.format(Locale.US, "%.2fB", magnitude / 1_000_000_000)
        magnitude >= 1_000_000 -> String.format(Locale.US, "%.2fM", magnitude / 1_000_000)
        magnitude >= 10_000 -> String.format(Locale.US, "%.1fK", magnitude / 1_000)
        magnitude >= 1 -> String.format(Locale.US, "%,.2f", magnitude)
        magnitude >= 0.01 -> String.format(Locale.US, "%.4f", magnitude)
        magnitude == 0.0 -> "0"
        else -> BigDecimal.valueOf(magnitude)
            .round(MathContext(4, RoundingMode.HALF_UP))
            .stripTrailingZeros()
            .toPlainString()
    }
    return (if (negative) "-$" else "$") + body
}

internal fun formatPercentFromBps(bps: Int): String {
    return if (bps % 100 == 0) {
        "${bps / 100}%"
    } else {
        String.format(Locale.US, "%.1f%%", bps / 100.0)
    }
}

internal fun formatFeePercent(basisPoints: Int): String {
    return if (basisPoints % 100 == 0) {
        "${basisPoints / 100}%"
    } else {
        String.format(Locale.US, "%.2f%%", basisPoints / 100.0)
    }
}

internal fun shortenAddress(address: String): String {
    if (address.length <= 12) return address
    return address.take(4) + "…" + address.takeLast(4)
}

internal fun httpsOrNull(raw: String): String? {
    val trimmed = raw.trim()
    if (trimmed.length !in 8..300) return null
    val uri = try {
        URI(trimmed)
    } catch (_: Exception) {
        return null
    }
    if (!uri.scheme.equals("https", ignoreCase = true)) return null
    if (uri.host.isNullOrBlank()) return null
    if (!uri.userInfo.isNullOrBlank()) return null
    return trimmed
}

internal fun defaultRpcUrl(proxyBaseUrl: String, publicRpcUrl: String): String {
    val proxy = normalizeHttpsUrl(proxyBaseUrl).getOrNull() ?: return publicRpcUrl
    if (proxy.contains("://proxy.example.invalid")) return publicRpcUrl
    return "$proxy/v1/rpc"
}

internal fun normalizeHttpsUrl(raw: String): Result<String> {
    val trimmed = raw.trim().trimEnd('/')
    if (trimmed.isEmpty()) {
        return Result.failure(IllegalArgumentException("Enter a URL."))
    }
    if (trimmed.any { it.isISOControl() || it == ' ' }) {
        return Result.failure(IllegalArgumentException("The URL cannot contain spaces."))
    }
    val uri = try {
        URI(trimmed)
    } catch (_: Exception) {
        return Result.failure(IllegalArgumentException("That URL is not valid."))
    }
    if (!uri.scheme.equals("https", ignoreCase = true)) {
        return Result.failure(IllegalArgumentException("Use an https URL. Cleartext is disabled."))
    }
    if (!uri.userInfo.isNullOrBlank()) {
        return Result.failure(IllegalArgumentException("Remove the username and password from the URL."))
    }
    if (uri.host.isNullOrBlank()) {
        return Result.failure(IllegalArgumentException("That URL has no host."))
    }
    return Result.success(trimmed)
}

internal fun normalizeDate(raw: String?): String? {
    if (raw.isNullOrBlank()) return null
    val candidate = raw.trim().take(10)
    return if (DATE.matches(candidate)) candidate else null
}

private val DATE = Regex("\\d{4}-\\d{2}-\\d{2}")
