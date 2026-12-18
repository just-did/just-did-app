package com.zhouyp.justdid.data.migration

import com.google.gson.GsonBuilder
import com.google.gson.JsonObject
import com.google.gson.Strictness
import java.time.Instant
import java.util.UUID
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

enum class MigrationRole(val code: String) {
    EXPORT("export"), IMPORT("import"), RECEIPT("receipt")
}

/** Short-lived, scoped credential. Deliberately not a data class: no token in toString(). */
class MigrationPairing private constructor(
    val taskId: String,
    val role: MigrationRole,
    internal val baseUrl: HttpUrl,
    internal val tlsFingerprintSha256: String,
    internal val token: String,
    val expiresAt: Instant,
) {
    companion object {
        private val ipv4Origin = Regex(
            """https://((?:0|[1-9][0-9]{0,2})\.(?:0|[1-9][0-9]{0,2})\.(?:0|[1-9][0-9]{0,2})\.(?:0|[1-9][0-9]{0,2})):([1-9][0-9]{0,4})/?"""
        )

        fun parse(raw: String, expected: MigrationRole): MigrationPairing {
            if (raw.length > 4096) throw IllegalArgumentException("迁移二维码格式无效")
            try {
                val obj = migrationJson(raw)
                require(obj.migrationInteger("protocolVersion") == 1)
                val taskId = migrationUuid(obj.migrationString("taskId"))
                require(obj.migrationString("role") == expected.code)
                val origin = ipv4Origin.matchEntire(obj.migrationString("baseUrl"))
                    ?: throw IllegalArgumentException()
                val host = origin.groupValues[1]
                val port = origin.groupValues[2].toInt()
                val ip = host.split('.').map(String::toInt)
                require(ip.all { it in 0..255 } && port in 1..65535)
                require(ip[0] == 10 || ip[0] == 172 && ip[1] in 16..31 ||
                    ip[0] == 192 && ip[1] == 168)
                val fingerprint = obj.migrationString("tlsFingerprintSha256")
                val token = obj.migrationString("token")
                require(migrationIsHash(fingerprint) && migrationIsHash(token))
                val expiresAt = Instant.parse(obj.migrationString("expiresAt"))
                // Expiry is authoritative at the desktop; phone clock may be skewed.
                return MigrationPairing(taskId, expected, "https://$host:$port/".toHttpUrl(), fingerprint, token, expiresAt)
            } catch (_: RuntimeException) {
                // Never pass a parser exception containing the QR/bearer token to the UI.
                throw IllegalArgumentException("迁移二维码无效，或与当前操作不匹配")
            }
        }
    }
}

private val migrationGson = GsonBuilder().setStrictness(Strictness.STRICT).create()
private val migrationHashPattern = Regex("[0-9a-f]{64}")
private val migrationUuidPattern = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
private val migrationIntPattern = Regex("0|[1-9][0-9]*")

internal fun migrationJson(raw: String): JsonObject =
    requireNotNull(migrationGson.fromJson(raw, JsonObject::class.java))

internal fun migrationUuid(raw: String): String {
    require(migrationUuidPattern.matches(raw) && UUID.fromString(raw).toString() == raw)
    return raw
}

internal fun migrationIsHash(raw: String): Boolean = migrationHashPattern.matches(raw)

internal fun JsonObject.migrationString(key: String): String =
    requireNotNull(migrationOptionalString(key))

internal fun JsonObject.migrationOptionalString(key: String): String? {
    val value = get(key) ?: return null
    if (value.isJsonNull) return null
    require(value.isJsonPrimitive && value.asJsonPrimitive.isString)
    return value.asString
}

internal fun JsonObject.migrationInteger(key: String): Int {
    val value = requireNotNull(get(key))
    require(value.isJsonPrimitive && value.asJsonPrimitive.isNumber)
    val text = value.asString
    require(migrationIntPattern.matches(text))
    return text.toInt()
}
