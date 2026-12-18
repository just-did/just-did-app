package com.zhouyp.justdid.data.migration

import android.content.Context
import android.system.Os
import android.system.OsConstants
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

/** App-private relay state. No desktop token, QR, network address, or extracted diary is stored here. */
@Singleton
class MigrationStore internal constructor(
    private val root: File,
    private val syncDirectory: (File) -> Unit = {},
) {
    @Inject
    constructor(@ApplicationContext context: Context) : this(
        File(context.noBackupFilesDir, "migration"),
        { directory ->
            val fd = Os.open(directory.absolutePath, OsConstants.O_RDONLY, 0)
            try {
                Os.fsync(fd)
            } finally {
                Os.close(fd)
            }
        },
    )

    @Synchronized
    fun list(): List<MigrationManifest> =
        root.listFiles().orEmpty().asSequence()
            .filter { it.isDirectory && MigrationManifest.isTaskId(it.name) }
            .mapNotNull { safeLoad(it) }
            .sortedByDescending { it.snapshotAt }
            .toList()

    @Synchronized
    fun save(manifest: MigrationManifest) {
        val dir = directory(manifest)
        ensureDirectory(root)
        ensureDirectory(dir)
        val target = File(dir, MANIFEST)
        val digestFile = File(dir, MANIFEST_HASH)
        if (target.exists()) {
            val persisted = readManifest(dir)
            require(persisted.hash == manifest.hash) { "This export ID already has another manifest" }
            syncDirectory(dir)
            return
        }
        // Record the expected hash first; a crash between the writes is recoverable by the same export.
        if (digestFile.exists()) {
            require(hasMarker(digestFile, manifest.hash)) { "This export ID already has another manifest" }
        } else {
            atomicWrite(digestFile, manifest.hash.toByteArray(Charsets.US_ASCII))
        }
        atomicWrite(target, manifest.raw)
    }

    @Synchronized
    fun verifiedParts(manifest: MigrationManifest, checkActive: () -> Unit = {}): Set<Int> {
        requireStored(manifest)
        return manifest.parts.filter { part ->
            checkActive()
            checkPart(partFile(manifest, part), part, checkActive = checkActive)
        }.mapTo(LinkedHashSet()) { it.index }
    }

    @Synchronized
    fun openPart(manifest: MigrationManifest, part: MigrationPart): File {
        requireStored(manifest)
        val file = partFile(manifest, part)
        if (!checkPart(file, part)) throw IOException("Missing or corrupt migration part")
        return file
    }

    @Synchronized
    fun writePart(
        manifest: MigrationManifest,
        part: MigrationPart,
        input: InputStream,
        onBytes: (Long) -> Unit = {},
    ) {
        requireStored(manifest)
        val file = partFile(manifest, part)
        val tmp = File(file.parentFile, "${file.name}.tmp")
        val digest = MigrationManifest.newDigest()
        try {
            FileOutputStream(tmp).use { output ->
                val buffer = ByteArray(BUFFER)
                var remaining = part.bytes
                while (remaining > 0) {
                    val count = input.read(buffer, 0, minOf(remaining, buffer.size.toLong()).toInt())
                    if (count < 0) throw IOException("Truncated migration part")
                    if (count == 0) throw IOException("Empty migration stream read")
                    digest.update(buffer, 0, count)
                    output.write(buffer, 0, count)
                    remaining -= count
                    onBytes(part.bytes - remaining)
                }
                if (input.read() != -1) throw IOException("Migration part exceeds its expected length")
                if (MigrationManifest.hex(digest.digest()) != part.sha256) {
                    throw IOException("Migration part checksum mismatch")
                }
                output.fd.sync()
            }
            replace(tmp, file)
        } finally {
            if (tmp.exists()) tmp.delete()
        }
    }

    @Synchronized
    fun verifyArchive(manifest: MigrationManifest, checkActive: () -> Unit = {}): Boolean {
        requireStored(manifest)
        val digest = MigrationManifest.newDigest()
        val ok = manifest.parts.all { part ->
            checkActive()
            checkPart(partFile(manifest, part), part, digest, checkActive)
        } && MigrationManifest.hex(digest.digest()) == manifest.archiveSha256
        val marker = File(directory(manifest), VERIFIED)
        if (ok) {
            atomicWrite(marker, manifest.hash.toByteArray(Charsets.US_ASCII))
        } else if (marker.exists()) {
            Files.delete(marker.toPath())
            syncDirectory(directory(manifest))
        }
        return ok
    }

    /** A quick UI hint only. Rehash the parts before using the package. */
    @Synchronized
    fun hasVerifiedArchive(manifest: MigrationManifest): Boolean =
        hasMarker(File(directory(manifest), VERIFIED), manifest.hash)

    @Synchronized
    fun markExportReceipt(manifest: MigrationManifest) {
        requireStored(manifest)
        check(hasVerifiedArchive(manifest)) { "Cannot record receipt before archive verification" }
        atomicWrite(File(directory(manifest), EXPORT_ACK), manifest.hash.toByteArray(Charsets.US_ASCII))
    }

    @Synchronized
    fun hasExportReceipt(manifest: MigrationManifest): Boolean =
        hasMarker(File(directory(manifest), EXPORT_ACK), manifest.hash)

    @Synchronized
    fun saveImportReceipt(manifest: MigrationManifest, importId: String, receiptJson: ByteArray) {
        requireStored(manifest)
        require(MigrationManifest.isTaskId(importId)) { "Invalid receipt task ID" }
        require(receiptJson.size in 1..MAX_RECEIPT_BYTES) { "Invalid receipt length" }
        val receipt = JsonParser.parseString(receiptJson.toString(Charsets.UTF_8)).asJsonObject
        require(receipt.get("state")?.asString == "COMPLETED" &&
            receipt.get("importId")?.asString?.let(MigrationManifest::isTaskId) == true &&
            receipt.get("exportId")?.asString == manifest.exportId &&
            receipt.get("manifestHash")?.asString == manifest.hash) { "Receipt does not identify this migration" }
        val sanitized = JsonObject()
        for (key in listOf("state", "exportId", "manifestHash", "importId", "completedAt")) {
            receipt.get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }
                ?.asString?.takeIf { it.length <= 128 }?.let { sanitized.addProperty(key, it) }
        }
        receipt.get("partCount")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }
            ?.asString?.toIntOrNull()?.takeIf { it in 1..MigrationManifest.MAX_PARTS }
            ?.let { sanitized.addProperty("partCount", it) }
        (receipt.get("counts") as? JsonObject)?.let { counts ->
            val safeCounts = JsonObject()
            for (key in listOf("existing", "added", "total", "affectedDays", "overlappingBatches")) {
                counts.get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }
                    ?.asString?.toLongOrNull()?.takeIf { it >= 0 }?.let { safeCounts.addProperty(key, it) }
            }
            sanitized.add("counts", safeCounts)
        }
        atomicWrite(receiptFile(manifest, importId), sanitized.toString().toByteArray(Charsets.UTF_8))
    }

    @Synchronized
    fun readImportReceipt(manifest: MigrationManifest, importId: String): ByteArray? {
        require(MigrationManifest.isTaskId(importId)) { "Invalid receipt task ID" }
        return receiptFile(manifest, importId).takeIf { it.isFile }?.let { readLimited(it, MAX_RECEIPT_BYTES) }
    }

    @Synchronized
    fun saveImportAttempt(manifest: MigrationManifest, importId: String, phase: String) {
        requireStored(manifest)
        require(MigrationManifest.isTaskId(importId) && PHASE.matches(phase)) { "Invalid import task state" }
        atomicWrite(File(directory(manifest), "import-$importId.phase"), phase.toByteArray(Charsets.US_ASCII))
        atomicWrite(File(directory(manifest), "latest-import"), importId.toByteArray(Charsets.US_ASCII))
    }

    @Synchronized
    fun lastImportAttempt(manifest: MigrationManifest): Pair<String, String>? {
        val dir = directory(manifest)
        val latest = File(dir, "latest-import")
        if (!latest.isFile) return null
        val id = readLimited(latest, 36).toString(Charsets.US_ASCII)
        if (!MigrationManifest.isTaskId(id)) return null
        val stateFile = File(dir, "import-$id.phase")
        if (!stateFile.isFile) return null
        val phase = readLimited(stateFile, 64).toString(Charsets.US_ASCII)
        return if (PHASE.matches(phase)) id to phase else null
    }

    @Synchronized
    fun delete(manifest: MigrationManifest) {
        requireStored(manifest)
        val dir = directory(manifest)
        // Only remove this validated UUID child of the app-owned migration directory.
        Files.walk(dir.toPath()).use { paths ->
            paths.sorted(Comparator.reverseOrder()).forEach { Files.delete(it) }
        }
        syncDirectory(root)
    }

    @Synchronized
    fun availableBytes(): Long {
        ensureDirectory(root)
        return root.usableSpace
    }

    private fun checkPart(
        file: File,
        part: MigrationPart,
        archive: MessageDigest? = null,
        checkActive: () -> Unit = {},
    ): Boolean {
        if (!file.isFile || file.length() != part.bytes) return false
        val digest = MigrationManifest.newDigest()
        return try {
            file.inputStream().use { input ->
                val buffer = ByteArray(BUFFER)
                var remaining = part.bytes
                while (remaining > 0) {
                    checkActive()
                    val read = input.read(buffer, 0, minOf(remaining, buffer.size.toLong()).toInt())
                    if (read <= 0) return false
                    digest.update(buffer, 0, read)
                    archive?.update(buffer, 0, read)
                    remaining -= read.toLong()
                }
                input.read() == -1 && MigrationManifest.hex(digest.digest()) == part.sha256
            }
        } catch (_: IOException) {
            false
        }
    }

    private fun safeLoad(dir: File): MigrationManifest? =
        try { readManifest(dir) } catch (_: IOException) { null } catch (_: RuntimeException) { null }

    private fun readManifest(dir: File): MigrationManifest {
        val raw = readLimited(File(dir, MANIFEST), MigrationManifest.MAX_MANIFEST_BYTES)
        val hash = readLimited(File(dir, MANIFEST_HASH), 64).toString(Charsets.US_ASCII)
        return MigrationManifest.parse(raw, hash).also {
            require(it.exportId == dir.name) { "Stored manifest path does not match its ID" }
        }
    }

    private fun requireStored(manifest: MigrationManifest) {
        require(readManifest(directory(manifest)).hash == manifest.hash) { "Migration manifest no longer matches disk" }
    }

    private fun directory(manifest: MigrationManifest): File {
        require(MigrationManifest.isTaskId(manifest.exportId))
        val dir = File(root, manifest.exportId)
        require(dir.canonicalFile == File(root.canonicalFile, manifest.exportId)) { "Invalid migration package path" }
        return dir
    }

    private fun partFile(manifest: MigrationManifest, part: MigrationPart): File {
        require(manifest.parts.getOrNull(part.index) == part) { "Part does not belong to this manifest" }
        return File(directory(manifest), "part-${part.index}.bin")
    }

    private fun receiptFile(manifest: MigrationManifest, importId: String): File =
        File(directory(manifest), "import-$importId.receipt.json")

    private fun hasMarker(marker: File, expected: String): Boolean =
        marker.isFile && runCatching { readLimited(marker, 64).toString(Charsets.US_ASCII) == expected }
            .getOrDefault(false)

    private fun ensureDirectory(dir: File) {
        if (dir.isDirectory) return
        if (!dir.mkdirs() && !dir.isDirectory) throw IOException("Could not create migration storage")
        dir.parentFile?.let(syncDirectory)
    }

    private fun atomicWrite(file: File, data: ByteArray) {
        val tmp = File(file.parentFile, "${file.name}.tmp")
        try {
            FileOutputStream(tmp).use { output ->
                output.write(data)
                output.fd.sync()
            }
            replace(tmp, file)
        } finally {
            if (tmp.exists()) tmp.delete()
        }
    }

    private fun replace(tmp: File, file: File) {
        Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        syncDirectory(requireNotNull(file.parentFile))
    }

    private fun readLimited(file: File, max: Int): ByteArray {
        if (!file.isFile || file.length() !in 1L..max.toLong()) throw IOException("Invalid migration metadata size")
        return file.inputStream().use {
            val result = ByteArray(max + 1)
            var length = 0
            while (length < result.size) {
                val n = it.read(result, length, result.size - length)
                if (n < 0) break
                if (n == 0) throw IOException("Empty migration metadata read")
                length += n
            }
            if (length !in 1..max) throw IOException("Invalid migration metadata size")
            result.copyOf(length)
        }
    }

    companion object {
        private const val MANIFEST = "manifest.raw"
        private const val MANIFEST_HASH = "manifest.sha256"
        private const val VERIFIED = "archive.verified"
        private const val EXPORT_ACK = "export.ack"
        private const val BUFFER = 64 * 1024
        private const val MAX_RECEIPT_BYTES = 16 * 1024
        private val PHASE = Regex("[A-Za-z][A-Za-z_0-9]{0,63}")
    }
}
