package pw.komet.app.backend.protocol

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

internal fun JsonElement?.longValue(): Long? = when (this) {
    is JsonPrimitive -> longOrNull ?: contentOrNull?.toLongOrNull()
    else -> null
}

internal fun JsonElement?.intValue(): Int? = when (this) {
    is JsonPrimitive -> intOrNull ?: contentOrNull?.toIntOrNull()
    else -> null
}

internal fun JsonElement?.doubleValue(): Double? = when (this) {
    is JsonPrimitive -> doubleOrNull ?: contentOrNull?.toDoubleOrNull()
    else -> null
}

internal fun JsonElement?.textValue(): String? = when (this) {
    is JsonPrimitive -> contentOrNull
    else -> null
}

internal fun JsonElement?.booleanValue(): Boolean = when (this) {
    is JsonPrimitive -> booleanOrNull ?: content.equals("true", ignoreCase = true) || content == "1"
    else -> false
}

internal fun jsonNumber(value: Number): JsonElement = JsonPrimitive(value)
