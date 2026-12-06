package com.scanbeforeyoubuy.domain

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import java.math.BigInteger

internal val LenientJson = Json {
    ignoreUnknownKeys = true
    isLenient = false
}

internal fun parseJsonObject(body: String): JsonObject {
    val element = try {
        LenientJson.parseToJsonElement(body)
    } catch (_: Exception) {
        throw IllegalArgumentException("Response was not JSON.")
    }
    return element as? JsonObject ?: throw IllegalArgumentException("Response was not a JSON object.")
}

internal fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject

internal fun JsonObject.array(key: String): JsonArray? = this[key] as? JsonArray

internal fun JsonObject.str(key: String): String? {
    val element = this[key] ?: return null
    if (element is JsonNull) return null
    val primitive = element as? JsonPrimitive ?: return null
    return primitive.content.takeIf { it.isNotEmpty() }
}

internal fun JsonObject.nullableString(key: String): String? = str(key)?.takeIf { it.isNotBlank() }

internal fun JsonObject.long(key: String): Long? {
    val element = this[key] ?: return null
    if (element is JsonNull) return null
    val primitive = element as? JsonPrimitive ?: return null
    return primitive.longOrNull ?: primitive.content.toLongOrNull()
}

internal fun JsonObject.bigInteger(key: String): BigInteger? {
    val element = this[key] ?: return null
    if (element is JsonNull) return null
    val primitive = element as? JsonPrimitive ?: return null
    return primitive.content.substringBefore('.').toBigIntegerOrNull()
}

internal fun JsonObject.int(key: String): Int? {
    val element = this[key] ?: return null
    if (element is JsonNull) return null
    val primitive = element as? JsonPrimitive ?: return null
    primitive.intOrNull?.let { return it }
    primitive.longOrNull?.takeIf { it in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong() }?.toInt()?.let { return it }
    return primitive.content.toDoubleOrNull()?.toInt()
}

internal fun JsonObject.double(key: String): Double? {
    val element = this[key] ?: return null
    if (element is JsonNull) return null
    val primitive = element as? JsonPrimitive ?: return null
    val number = primitive.doubleOrNull ?: primitive.content.toDoubleOrNull() ?: return null
    if (number.isNaN() || number.isInfinite()) return null
    return number
}

internal fun JsonObject.bool(key: String): Boolean? {
    val element = this[key] ?: return null
    if (element is JsonNull) return null
    val primitive = element as? JsonPrimitive ?: return null
    return primitive.booleanOrNull
}

internal fun rpcValue(body: String): ParseResult<JsonElement> {
    val root = try {
        parseJsonObject(body)
    } catch (error: Exception) {
        return ParseResult.Err(error.message ?: "Response was not JSON.")
    }
    val error = root.obj("error")
    if (error != null) {
        return ParseResult.Err(error.str("message") ?: "The RPC returned an error.")
    }
    val result = root.obj("result") ?: return ParseResult.Err("The RPC response had no result.")
    if (!result.containsKey("value")) return ParseResult.Err("The RPC response had no value.")
    return ParseResult.Ok(result.getValue("value"))
}
