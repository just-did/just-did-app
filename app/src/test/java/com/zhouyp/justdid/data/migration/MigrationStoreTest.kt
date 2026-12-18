package com.zhouyp.justdid.data.migration

import java.io.File
import java.io.IOException
import java.security.MessageDigest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MigrationStoreTest {
    @get:Rule val temp = TemporaryFolder()

    private val exportId = "978a16b4-d814-4e5c-8b63-22696306a9b9"
    private val importA = "ecdf8758-6d3f-4ad1-9f2f-601c984a79cb"
    private val importB = "9edbec30-a7d9-4810-a0be-085d68955d2c"

    @Test
    fun manifestRejectsBrokenSizesOrderDigestAndTypes() {
        val bytes = byteArrayOf(1, 2, 3)
        val raw = manifestJson(bytes).toByteArray()
        val m = MigrationManifest.parse(raw, MigrationManifest.sha256(raw))
        assertArrayEquals(raw, m.raw)
        m.raw[0] = 0
        assertArrayEquals(raw, m.raw)
        assertThrows(IllegalArgumentException::class.java) { MigrationManifest.parse(raw, "0".repeat(64)) }
        for (bad in listOf(
            manifestJson(bytes).replace("\"archiveBytes\":3", "\"archiveBytes\":4"),
            manifestJson(bytes).replace("\"index\":0", "\"index\":1"),
            manifestJson(bytes).replace("\"protocolVersion\":1", "\"protocolVersion\":\"1\""),
            manifestJson(bytes).replace("\"protocolVersion\":1", "\"protocolVersion\":1,\"protocolVersion\":1"),
            manifestJson(bytes).replace("\"fileCount\":2", "\"fileCount\":40001"),
            manifestJson(bytes).replace("\"unpackedBytes\":42", "\"unpackedBytes\":2147483649"),
            manifestJson(bytes).replace("\"archiveFormat\":\"zip\"", "\"archiveFormat\":\"tar\""),
        )) {
            val malformed = bad.toByteArray()
            assertThrows(IllegalArgumentException::class.java) {
                MigrationManifest.parse(malformed, MigrationManifest.sha256(malformed))
            }
        }
    }

    @Test
    fun streamsVolumesThenRecoversAcrossStoreInstancesAndRehashes() {
        val root = temp.newFolder("transfer")
        val chunks = arrayOf(ByteArray(MigrationManifest.PART_BYTES.toInt()) { (it % 251).toByte() }, byteArrayOf(1, 2))
        val manifest = parse(manifestJson(*chunks))
        val store = MigrationStore(root)
        store.save(manifest)
        assertEquals(manifest.hash, store.list().single().hash)
        assertFalse(store.hasVerifiedArchive(manifest))
        var seen = 0L
        store.writePart(manifest, manifest.parts[0], chunks[0].inputStream()) { seen = it }
        assertEquals(MigrationManifest.PART_BYTES, seen)
        val restarted = MigrationStore(root)
        assertEquals(setOf(0), restarted.verifiedParts(manifest))
        restarted.writePart(manifest, manifest.parts[1], chunks[1].inputStream())
        assertTrue(restarted.verifyArchive(manifest))
        restarted.markExportReceipt(manifest)
        assertTrue(MigrationStore(root).hasExportReceipt(manifest))
        File(root, "$exportId/part-1.bin").writeBytes(byteArrayOf(3, 4))
        assertEquals(setOf(0), restarted.verifiedParts(manifest))
        assertFalse(restarted.verifyArchive(manifest))
        assertFalse(restarted.hasVerifiedArchive(manifest))
        restarted.writePart(manifest, manifest.parts[1], chunks[1].inputStream())
        assertTrue(restarted.verifyArchive(manifest))
    }

    @Test
    fun badOrInterruptedPartNeverReplacesGoodCopy() {
        val root = temp.newFolder("atomic")
        val bytes = byteArrayOf(4, 5, 6)
        val manifest = parse(manifestJson(bytes))
        val store = MigrationStore(root)
        store.save(manifest)
        val part = manifest.parts.single()
        store.writePart(manifest, part, bytes.inputStream())
        listOf(byteArrayOf(4), byteArrayOf(4, 5, 6, 7), byteArrayOf(7, 8, 9)).forEach { invalid ->
            assertThrows(IOException::class.java) { store.writePart(manifest, part, invalid.inputStream()) }
            assertArrayEquals(bytes, store.openPart(manifest, part).readBytes())
        }
        assertThrows(IllegalStateException::class.java) {
            store.writePart(manifest, part, bytes.inputStream()) { error("Pause requested") }
        }
        assertArrayEquals(bytes, store.openPart(manifest, part).readBytes())
        assertFalse(File(root, "$exportId/part-0.bin.tmp").exists())
    }

    @Test
    fun preservesIdentityRejectsConflictAndDetectsLocalManifestDamage() {
        val root = temp.newFolder("identity")
        val original = parse(manifestJson(byteArrayOf(1)))
        val different = parse(manifestJson(byteArrayOf(2)))
        val store = MigrationStore(root)
        store.save(original)
        store.save(original)
        assertThrows(IllegalArgumentException::class.java) { store.save(different) }
        assertEquals(original.hash, store.list().single().hash)
        File(root, "$exportId/manifest.raw").writeBytes(different.raw)
        assertTrue(store.list().isEmpty())
    }

    @Test
    fun persistsAttemptAndAllowsReceiptFromOlderImportId() {
        val root = temp.newFolder("receipts")
        val manifest = parse(manifestJson(byteArrayOf(1)))
        val store = MigrationStore(root)
        store.save(manifest)
        store.saveImportAttempt(manifest, importA, "VERIFYING")
        store.saveImportAttempt(manifest, importB, "WAIT_RECEIPT")
        assertEquals(importB to "WAIT_RECEIPT", MigrationStore(root).lastImportAttempt(manifest))
        assertNull(store.readImportReceipt(manifest, importA))
        val receipt = """{"state":"COMPLETED","importId":"$importA","exportId":"$exportId","manifestHash":"${manifest.hash}","token":"do-not-store","counts":{"added":1}}"""
        store.saveImportReceipt(manifest, importB, receipt.toByteArray())
        val restored = MigrationStore(root).readImportReceipt(manifest, importB)!!.decodeToString()
        assertTrue(restored.contains(importA))
        assertFalse(restored.contains("do-not-store"))
        assertThrows(IllegalArgumentException::class.java) {
            store.saveImportReceipt(manifest, importB, receipt.replace(manifest.hash, "0".repeat(64)).toByteArray())
        }
        assertEquals(restored, store.readImportReceipt(manifest, importB)!!.decodeToString())
    }

    private fun parse(text: String): MigrationManifest {
        val bytes = text.toByteArray()
        return MigrationManifest.parse(bytes, MigrationManifest.sha256(bytes))
    }

    private fun manifestJson(vararg chunks: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256")
        chunks.forEach(digest::update)
        val whole = MigrationManifest.hex(digest.digest())
        val length = chunks.sumOf { it.size.toLong() }
        val parts = chunks.mapIndexed { i, bytes -> """{"index":$i,"bytes":${bytes.size},"sha256":"${MigrationManifest.sha256(bytes)}"}""" }
            .joinToString()
        return """{"protocolVersion":1,"exportId":"$exportId","snapshotAt":"2026-12-18T10:10:00.000Z","archiveFormat":"zip","archiveBytes":$length,"archiveSha256":"$whole","unpackedBytes":42,"fileCount":2,"parts":[$parts]}"""
    }
}
