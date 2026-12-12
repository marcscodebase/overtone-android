package io.saier.overtone.wear.protocol

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

object WearProtocolJson {
    val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        isLenient = true
    }

    inline fun <reified T> encode(value: T): String = json.encodeToString(value)

    inline fun <reified T> encodeToBytes(value: T): ByteArray =
        encode(value).encodeToByteArray()

    inline fun <reified T> decodeOrNull(raw: String?): T? {
        if (raw.isNullOrBlank()) return null
        return runCatching { json.decodeFromString<T>(raw) }.getOrNull()
    }

    inline fun <reified T> decodeBytesOrNull(bytes: ByteArray?): T? {
        if (bytes == null || bytes.isEmpty()) return null
        return decodeOrNull(bytes.decodeToString())
    }
}
