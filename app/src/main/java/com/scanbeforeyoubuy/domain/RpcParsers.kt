package com.scanbeforeyoubuy.domain

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import java.math.BigInteger

internal fun parseMintAccount(body: String): MintAccountRead {
    val value = when (val parsed = rpcValue(body)) {
        is ParseResult.Err -> return MintAccountRead.Unreadable(parsed.message)
        is ParseResult.Ok -> parsed.value
    }
    if (value is JsonNull) {
        return MintAccountRead.NotAMint(
            "No account exists at this address. Check the mint, and check that Settings points at the right cluster.",
        )
    }
    val account = value as? JsonObject
        ?: return MintAccountRead.Unreadable("Account data was not an object.")
    val owner = account.str("owner")
    val program = when (owner) {
        LEGACY_TOKEN_PROGRAM -> TokenProgram.Legacy
        TOKEN_2022_PROGRAM -> TokenProgram.Token2022
        else -> return MintAccountRead.NotAMint(
            "This account is not an SPL token mint. Its owner is ${owner ?: "unknown"}.",
        )
    }
    val data = account.obj("data")
        ?: return MintAccountRead.Unreadable("The RPC did not return parsed account data.")
    val parsedAccount = data.obj("parsed")
        ?: return MintAccountRead.Unreadable(
            "The RPC did not return parsed mint data. The endpoint must support jsonParsed.",
        )
    if (parsedAccount.str("type") != "mint") {
        return MintAccountRead.NotAMint("This is a token account, not a mint. Paste the mint address.")
    }
    val info = parsedAccount.obj("info")
        ?: return MintAccountRead.Unreadable("Mint data was missing.")
    if (info.bool("isInitialized") == false) {
        return MintAccountRead.NotAMint("This mint account exists but is not initialized.")
    }
    val decimals = info.int("decimals")
        ?: return MintAccountRead.Unreadable("Mint decimals were missing.")
    val supplyRaw = info.str("supply")?.toBigIntegerOrNull()
        ?: return MintAccountRead.Unreadable("Mint supply was missing.")
    val extensions = if (program == TokenProgram.Token2022) {
        parseExtensions(info.array("extensions"))
    } else {
        emptyList()
    }
    return MintAccountRead.Mint(
        MintFacts(
            program = program,
            decimals = decimals,
            supplyRaw = supplyRaw,
            mintAuthority = info.nullableString("mintAuthority"),
            freezeAuthority = info.nullableString("freezeAuthority"),
            extensions = extensions,
        ),
    )
}

internal fun parseTokenSupply(body: String): ParseResult<SupplyFacts> {
    val value = when (val parsed = rpcValue(body)) {
        is ParseResult.Err -> return parsed
        is ParseResult.Ok -> parsed.value
    }
    val obj = value as? JsonObject ?: return ParseResult.Err("Token supply was not an object.")
    val amount = obj.str("amount")?.toBigIntegerOrNull()
        ?: return ParseResult.Err("Token supply amount was missing.")
    val decimals = obj.int("decimals") ?: return ParseResult.Err("Token supply decimals were missing.")
    val ui = obj.str("uiAmountString")?.takeIf { it != "null" } ?: formatSupply(amount, decimals)
    return ParseResult.Ok(SupplyFacts(amount, decimals, ui))
}

internal fun parseLargestAccounts(body: String): ParseResult<List<HolderAccount>> {
    val value = when (val parsed = rpcValue(body)) {
        is ParseResult.Err -> return parsed
        is ParseResult.Ok -> parsed.value
    }
    val array = value as? JsonArray ?: return ParseResult.Err("Largest accounts were not a list.")
    val holders = array.mapNotNull { element ->
        val obj = element as? JsonObject ?: return@mapNotNull null
        val address = obj.str("address") ?: return@mapNotNull null
        val amount = obj.str("amount")?.toBigIntegerOrNull() ?: return@mapNotNull null
        if (amount.signum() < 0) return@mapNotNull null
        HolderAccount(address, amount)
    }
    return ParseResult.Ok(holders)
}

internal fun parseEpochInfo(body: String): Long? {
    val root = try {
        parseJsonObject(body)
    } catch (_: Exception) {
        return null
    }
    if (root.obj("error") != null) return null
    return root.obj("result")?.long("epoch")
}

internal fun parseTokenOwners(body: String): ParseResult<List<String?>> {
    val value = when (val parsed = rpcValue(body)) {
        is ParseResult.Err -> return parsed
        is ParseResult.Ok -> parsed.value
    }
    val array = value as? JsonArray ?: return ParseResult.Err("Account owners were not a list.")
    val owners = array.map { element ->
        if (element is JsonNull) return@map null
        val account = element as? JsonObject ?: return@map null
        account.obj("data")?.obj("parsed")?.obj("info")?.nullableString("owner")
    }
    return ParseResult.Ok(owners)
}

private fun parseExtensions(array: JsonArray?): List<TokenExtension> {
    if (array == null) return emptyList()
    return array.mapNotNull { element ->
        val obj = element as? JsonObject ?: return@mapNotNull null
        val name = obj.str("extension") ?: return@mapNotNull null
        val state = obj.obj("state")
        when (name) {
            "transferFeeConfig" -> {
                val older = state?.obj("olderTransferFee")
                val newer = state?.obj("newerTransferFee")
                TokenExtension.TransferFee(
                    olderBasisPoints = older?.int("transferFeeBasisPoints") ?: 0,
                    newerBasisPoints = newer?.int("transferFeeBasisPoints") ?: 0,
                    configAuthority = state?.nullableString("transferFeeConfigAuthority"),
                    withdrawAuthority = state?.nullableString("withdrawWithheldAuthority"),
                    olderEpoch = older?.long("epoch") ?: 0,
                    newerEpoch = newer?.long("epoch") ?: 0,
                    olderMaximumFee = older?.bigInteger("maximumFee"),
                    newerMaximumFee = newer?.bigInteger("maximumFee"),
                )
            }
            "permanentDelegate" -> TokenExtension.PermanentDelegate(
                delegate = state?.nullableString("delegate"),
            )
            "transferHook" -> TokenExtension.TransferHook(
                authority = state?.nullableString("authority"),
                programId = state?.nullableString("programId"),
            )
            "defaultAccountState" -> TokenExtension.DefaultAccountState(
                accountState = state?.str("accountState") ?: "unknown",
            )
            "nonTransferable" -> TokenExtension.NonTransferable
            "pausableConfig" -> TokenExtension.Pausable(
                authority = state?.nullableString("authority") ?: state?.nullableString("pauseAuthority"),
            )
            "mintCloseAuthority" -> TokenExtension.MintCloseAuthority(
                closeAuthority = state?.nullableString("closeAuthority"),
            )
            "scaledUiAmount" -> TokenExtension.ScaledUiAmount(
                authority = state?.nullableString("authority"),
                multiplier = state?.str("multiplier"),
            )
            else -> if (name.startsWith("confidentialTransfer")) {
                TokenExtension.Confidential(name)
            } else {
                TokenExtension.Other(name)
            }
        }
    }
}
