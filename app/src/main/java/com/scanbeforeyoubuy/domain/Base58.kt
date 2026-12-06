package com.scanbeforeyoubuy.domain

internal object Base58 {
    private const val ALPHABET = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz"
    private val INDEXES = IntArray(128) { -1 }.apply {
        ALPHABET.forEachIndexed { index, char -> this[char.code] = index }
    }

    fun encode(input: ByteArray): String {
        if (input.isEmpty()) return ""
        var zeros = 0
        while (zeros < input.size && input[zeros] == 0.toByte()) zeros++
        val encoded = CharArray(input.size * 2)
        var outputStart = encoded.size
        var inputStart = zeros
        val temp = input.copyOf()
        while (inputStart < temp.size) {
            val mod = divmod(temp, inputStart, 256, 58)
            encoded[--outputStart] = ALPHABET[mod]
            if (temp[inputStart] == 0.toByte()) inputStart++
        }
        val prefix = ALPHABET[0].toString().repeat(zeros)
        return prefix + String(encoded, outputStart, encoded.size - outputStart)
    }

    fun decode(input: String): ByteArray {
        if (input.isEmpty()) return ByteArray(0)
        val input58 = ByteArray(input.length)
        for (i in input.indices) {
            val char = input[i]
            val digit = if (char.code < 128) INDEXES[char.code] else -1
            if (digit < 0) throw IllegalArgumentException("Invalid Base58 character")
            input58[i] = digit.toByte()
        }
        var zeros = 0
        while (zeros < input58.size && input58[zeros] == 0.toByte()) zeros++
        val decoded = ByteArray(input.length)
        var outputStart = decoded.size
        var inputStart = zeros
        while (inputStart < input58.size) {
            val mod = divmod(input58, inputStart, 58, 256)
            decoded[--outputStart] = mod.toByte()
            if (input58[inputStart] == 0.toByte()) inputStart++
        }
        while (outputStart < decoded.size && decoded[outputStart] == 0.toByte()) outputStart++
        val result = ByteArray(zeros + (decoded.size - outputStart))
        System.arraycopy(decoded, outputStart, result, zeros, decoded.size - outputStart)
        return result
    }

    private fun divmod(number: ByteArray, startAt: Int, base: Int, divisor: Int): Int {
        var remainder = 0
        for (i in startAt until number.size) {
            val digit = number[i].toInt() and 0xFF
            val acc = remainder * base + digit
            number[i] = (acc / divisor).toByte()
            remainder = acc % divisor
        }
        return remainder
    }
}

private val Base58Candidate = Regex("[1-9A-HJ-NP-Za-km-z]{32,44}")

internal fun isSolanaAddress(value: String): Boolean {
    if (value.length !in 32..44) return false
    return try {
        Base58.decode(value).size == 32
    } catch (_: IllegalArgumentException) {
        false
    }
}

internal fun extractMint(raw: String): String? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return null
    if (isSolanaAddress(trimmed)) return trimmed
    return Base58Candidate.findAll(trimmed)
        .map { it.value }
        .firstOrNull { isSolanaAddress(it) }
}
