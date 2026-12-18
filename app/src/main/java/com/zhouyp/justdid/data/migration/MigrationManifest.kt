package com.zhouyp.justdid.data.migration

import com.google.gson.Strictness
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import java.io.StringReader
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest
import java.time.Instant

data class MigrationPart(val index: Int, val bytes: Long, val sha256: String)

/** An opaque ZIP transfer manifest. Its JSON bytes, not a reserialization, are the identity. */
class MigrationManifest private constructor(
    val protocolVersion: Int,
    val exportId: String,
    val snapshotAt: String,
    val archiveFormat: String,
    val archiveBytes: Long,
    val archiveSha256: String,
    val unpackedBytes: Long,
    val fileCount: Int,
    val parts: List<MigrationPart>,
    private val original: ByteArray,
    val hash: String,
) {
    val raw: ByteArray get() = original.copyOf()

    companion object {
        const val MAX_MANIFEST_BYTES = 128 * 1024
        const val PART_BYTES = 8L * 1024L * 1024L
        const val MAX_ARCHIVE_BYTES = 2L * 1024L * 1024L * 1024L
        const val MAX_PARTS = (MAX_ARCHIVE_BYTES / PART_BYTES).toInt()
        private val signedDecimal = Regex("-?(0|[1-9][0-9]*)")
        private val hashPattern = Regex("[0-9a-f]{64}")
        private val uuidPattern = Regex("[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}")

        internal fun isHash(value: String): Boolean = hashPattern.matches(value)
        internal fun isTaskId(value: String): Boolean =
            uuidPattern.matches(value) && value.any { it != '0' && it != '-' }

        internal fun sha256(bytes: ByteArray): String = hex(newDigest().digest(bytes))
        internal fun newDigest(): MessageDigest = MessageDigest.getInstance("SHA-256")
        internal fun hex(bytes: ByteArray): String = buildString(bytes.size * 2) {
            val digits = "0123456789abcdef"
            bytes.forEach { b ->
                val v = b.toInt() and 255
                append(digits[v ushr 4])
                append(digits[v and 15])
            }
        }

        fun parse(raw: ByteArray, hash: String): MigrationManifest {
            require(raw.size in 1..MAX_MANIFEST_BYTES && isHash(hash)) { "Invalid migration manifest header" }
            val original = raw.copyOf()
            require(sha256(original) == hash) { "Migration manifest checksum mismatch" }
            val text = Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(original)).toString()
            val fields = HashSet<String>()
            var version: Long? = null
            var exportId: String? = null
            var snapshotAt: String? = null
            var archiveFormat: String? = null
            var archiveBytes: Long? = null
            var archiveHash: String? = null
            var unpackedBytes: Long? = null
            var fileCount: Long? = null
            var parts: List<MigrationPart>? = null
            JsonReader(StringReader(text)).use { r ->
                r.strictness = Strictness.STRICT
                r.beginObject()
                while (r.hasNext()) {
                    val name = r.nextName()
                    require(fields.add(name)) { "Duplicate manifest field" }
                    when (name) {
                        "protocolVersion" -> version = r.integer()
                        "exportId" -> exportId = r.string()
                        "snapshotAt" -> snapshotAt = r.string()
                        "archiveFormat" -> archiveFormat = r.string()
                        "archiveBytes" -> archiveBytes = r.integer()
                        "archiveSha256" -> archiveHash = r.string()
                        "unpackedBytes" -> unpackedBytes = r.integer()
                        "fileCount" -> fileCount = r.integer()
                        "parts" -> parts = r.parts()
                        else -> r.skipValue()
                    }
                }
                r.endObject()
                require(r.peek() == JsonToken.END_DOCUMENT) { "Trailing manifest content" }
            }

            require(version == 1L) { "Unsupported migration protocol version" }
            val id = requireNotNull(exportId)
            require(isTaskId(id)) { "Invalid export ID" }
            val time = requireNotNull(snapshotAt)
            require(time.length <= 64 && runCatching { Instant.parse(time) }.isSuccess) { "Invalid snapshot time" }
            require(archiveFormat == "zip") { "Unsupported archive format" }
            val length = requireNotNull(archiveBytes)
            val expanded = requireNotNull(unpackedBytes)
            require(length in 1..MAX_ARCHIVE_BYTES && expanded in 0..MAX_ARCHIVE_BYTES) { "Invalid archive size" }
            val digest = requireNotNull(archiveHash)
            require(isHash(digest)) { "Invalid archive checksum" }
            val count = requireNotNull(fileCount)
            require(count in 2L..40_000L) { "Invalid archive file count" }
            val volumes = requireNotNull(parts)
            val expectedCount = (length + PART_BYTES - 1) / PART_BYTES
            require(volumes.size.toLong() == expectedCount) { "Archive part count mismatch" }
            volumes.forEachIndexed { index, part ->
                val expected = if (index == volumes.lastIndex) length - PART_BYTES * index else PART_BYTES
                require(part.index == index && part.bytes == expected) { "Invalid part order or size" }
            }
            return MigrationManifest(1, id, time, "zip", length, digest, expanded, count.toInt(),
                java.util.Collections.unmodifiableList(volumes.toList()), original, hash)
        }

        private fun JsonReader.integer(): Long {
            require(peek() == JsonToken.NUMBER) { "Expected integer" }
            val value = nextString()
            require(signedDecimal.matches(value)) { "Expected canonical integer" }
            return requireNotNull(value.toLongOrNull()) { "Integer out of range" }
        }

        private fun JsonReader.string(): String {
            require(peek() == JsonToken.STRING) { "Expected string" }
            return nextString()
        }

        private fun JsonReader.parts(): List<MigrationPart> {
            val result = ArrayList<MigrationPart>()
            beginArray()
            while (hasNext()) {
                require(result.size < MAX_PARTS) { "Too many archive parts" }
                val fields = HashSet<String>()
                var index: Long? = null
                var bytes: Long? = null
                var sha256: String? = null
                beginObject()
                while (hasNext()) {
                    val name = nextName()
                    require(fields.add(name)) { "Duplicate part field" }
                    when (name) {
                        "index" -> index = integer()
                        "bytes" -> bytes = integer()
                        "sha256" -> sha256 = string()
                        else -> skipValue()
                    }
                }
                endObject()
                val partIndex = requireNotNull(index)
                val length = requireNotNull(bytes)
                val hash = requireNotNull(sha256)
                require(partIndex in 0L until MAX_PARTS.toLong() && length in 1..PART_BYTES && isHash(hash)) {
                    "Invalid part metadata"
                }
                result.add(MigrationPart(partIndex.toInt(), length, hash))
            }
            endArray()
            return result
        }
    }
}
