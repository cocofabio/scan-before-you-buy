package com.scanbeforeyoubuy.domain

import java.math.BigInteger

internal object Ed25519 {
    private val P: BigInteger = BigInteger.TWO.pow(255).subtract(BigInteger.valueOf(19))
    private val D: BigInteger = BigInteger.valueOf(-121665)
        .multiply(BigInteger.valueOf(121666).modInverse(P))
        .mod(P)
    private val TWO = BigInteger.valueOf(2)

    fun isOnCurve(publicKey: ByteArray): Boolean {
        if (publicKey.size != 32) return false
        val sign = (publicKey[31].toInt() ushr 7) and 1
        val encoded = publicKey.copyOf()
        encoded[31] = (encoded[31].toInt() and 0x7f).toByte()
        val y = BigInteger(1, encoded.reversedArray())
        if (y >= P) return false
        val y2 = y.modPow(TWO, P)
        val u = y2.subtract(BigInteger.ONE).mod(P)
        val v = D.multiply(y2).add(BigInteger.ONE).mod(P)
        if (v.signum() == 0) return false
        val x2 = u.multiply(v.modInverse(P)).mod(P)
        val x = sqrtMod(x2) ?: return false
        val even = x.and(BigInteger.ONE).signum() == 0
        val lowBit = if (even) 0 else 1
        val canonical = if (lowBit == sign) x else P.subtract(x).mod(P)
        return canonical.modPow(TWO, P) == x2
    }

    private fun sqrtMod(value: BigInteger): BigInteger? {
        val a = value.mod(P)
        if (a.signum() == 0) return BigInteger.ZERO
        val exp = P.add(BigInteger.valueOf(3)).shiftRight(3)
        val root = a.modPow(exp, P)
        if (root.modPow(TWO, P) == a) return root
        val twist = TWO.modPow(P.subtract(BigInteger.ONE).shiftRight(2), P)
        val twisted = root.multiply(twist).mod(P)
        if (twisted.modPow(TWO, P) == a) return twisted
        return null
    }
}

internal const val INCINERATOR = "1nc1nerator11111111111111111111111111111111"

internal val AMM_PROGRAMS = setOf(
    "675kPX9MHTjS2zt1qfr1NYHuzeLXfQM9H24wFSUt1Mp8",
    "CAMMCzo5YL8w4VFF8KVHrK22GGUsp5VTaW7grrKgrWqK",
    "CPMMoo8L3F4NbTegBCKVNunggL7H1ZpdTHKxQB5qKP1C",
    "whirLbMiicVdio4qvUfM5KAg6Ct8VwpYzGff3uctyCc",
    "LBUZKhRxPF3XUpBCjp4YzTKgLccjZhTSDM9YuVaPwxo",
    "Eo7WjKq67rjJQSZxS6z3YkapzY3eMj6Xy8X5EQVn5UaB",
    "6EF8rrecthR5Dkzon8Nwu78hRvfCKubJ14M5uBEwF6P",
)

internal fun holderExcludeReason(owner: String): String? {
    if (owner == INCINERATOR) return "burn address"
    if (owner in AMM_PROGRAMS) return "AMM program"
    val bytes = try {
        Base58.decode(owner)
    } catch (_: IllegalArgumentException) {
        return "unreadable owner"
    }
    if (bytes.size != 32 || !Ed25519.isOnCurve(bytes)) return "off-curve owner"
    return null
}
